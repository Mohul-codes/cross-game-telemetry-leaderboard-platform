package com.telemetry.match.outbox;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Polls unpublished {@code match_outbox} rows using {@code FOR UPDATE SKIP LOCKED},
 * publishes synchronously to Kafka with {@code acks=all} and idempotent producer settings,
 * restores W3C {@code traceparent} and contract headers, and marks {@code published_at}
 * strictly after broker acknowledgement.
 */
@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private static final TypeReference<Map<String, String>> STRING_MAP_TYPE = new TypeReference<>() { };

    private final OutboxRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final int batchSize;
    private final long kafkaSendTimeoutMs;
    private volatile OutboxPublishHook publishHook = OutboxPublishHook.NO_OP;

    @Autowired
    public OutboxPublisher(
            OutboxRepository outboxRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper objectMapper,
            @Value("${telemetry.outbox.batch-size:100}") int batchSize,
            @Value("${telemetry.outbox.kafka-send-timeout-ms:5000}") long kafkaSendTimeoutMs) {
        this.outboxRepository = outboxRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.batchSize = batchSize;
        this.kafkaSendTimeoutMs = kafkaSendTimeoutMs;
    }

    /** Package/test hook for deterministic crash simulation in failure-recovery integration tests. */
    public void setPublishHook(OutboxPublishHook publishHook) {
        this.publishHook = publishHook == null ? OutboxPublishHook.NO_OP : publishHook;
    }

    @Scheduled(fixedDelayString = "${telemetry.outbox.poll-interval-ms:200}")
    @Transactional
    public int publishPendingBatch() {
        List<OutboxEntity> rows = outboxRepository.lockNextUnpublishedBatch(batchSize);
        if (rows.isEmpty()) {
            return 0;
        }

        int publishedCount = 0;
        for (OutboxEntity row : rows) {
            ProducerRecord<String, String> record = toProducerRecord(row);
            try {
                kafkaTemplate.send(record).get(kafkaSendTimeoutMs, TimeUnit.MILLISECONDS);
            } catch (Exception ex) {
                log.error("Kafka publish failed for outboxId={} aggregateId={} topic={}; aborting batch for retry",
                        row.getId(), row.getAggregateId(), row.getTopic(), ex);
                throw new IllegalStateException("Failed to publish outbox row " + row.getId(), ex);
            }

            // Fault-injection hook strictly after Kafka broker ack and before published_at update
            publishHook.afterKafkaAckBeforeMarkPublished(row);

            row.markPublished(Instant.now());
            outboxRepository.save(row);
            publishedCount++;
            log.debug("Published outboxId={} aggregateId={} topic={}", row.getId(), row.getAggregateId(), row.getTopic());
        }
        return publishedCount;
    }

    ProducerRecord<String, String> toProducerRecord(OutboxEntity row) {
        ProducerRecord<String, String> record = new ProducerRecord<>(row.getTopic(), row.getMsgKey(), row.getPayload());
        if (row.getHeaders() != null && !row.getHeaders().isBlank()) {
            Map<String, String> headerMap = objectMapper.readValue(row.getHeaders(), STRING_MAP_TYPE);
            headerMap.forEach((k, v) -> {
                if (k != null && v != null) {
                    record.headers().add(new RecordHeader(k, v.getBytes(StandardCharsets.UTF_8)));
                }
            });
        }
        return record;
    }
}
