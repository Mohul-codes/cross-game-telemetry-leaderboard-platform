package com.telemetry.match;

import com.telemetry.events.EventIdGenerator;
import com.telemetry.events.MatchCompletedEvent;
import com.telemetry.events.TelemetryConstants;
import com.telemetry.match.match.CompleteMatchRequest;
import com.telemetry.match.match.MatchEntity;
import com.telemetry.match.match.MatchPersistenceService;
import com.telemetry.match.match.ParticipantRequest;
import com.telemetry.match.outbox.OutboxEntity;
import com.telemetry.match.outbox.OutboxPublishHook;
import com.telemetry.match.outbox.OutboxPublisher;
import com.telemetry.match.outbox.OutboxRepository;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Scenario C — Outbox Publisher Crash Recovery Integration Test.
 * Uses real PostgreSQL 17 and Apache Kafka 4 Testcontainers.
 * Proves that a crash between Kafka ack and setting {@code published_at} results in
 * at-least-once redelivery with the exact same deterministic {@code eventId} (allowing
 * downstream consumers to deduplicate reliably).
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestPropertySource(properties = {
        "telemetry.outbox.poll-interval-ms=3600000",
        "management.tracing.enabled=false"
})
class MatchOutboxRecoveryIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17.12-alpine")
            .withDatabaseName("match_db")
            .withUsername("match_user")
            .withPassword("test_match_pass");

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:4.4.0");

    @Autowired
    private MatchPersistenceService persistenceService;

    @Autowired
    private OutboxPublisher outboxPublisher;

    @Autowired
    private OutboxRepository outboxRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void outboxPublisherCrashRepublishesSameDeterministicEventId() {
        UUID playerId = UUID.randomUUID();
        CompleteMatchRequest req = new CompleteMatchRequest(
                "valorant", "NA", "2026-S1", "ext-scenario-c-" + UUID.randomUUID(),
                Instant.now(), List.of(new ParticipantRequest(playerId, 15, 4, 7, 320, true))
        );

        String traceparent = "00-11111111111111111111111111111111-2222222222222222-01";
        MatchEntity match = persistenceService.persistMatchAndOutbox(req, traceparent);
        UUID expectedEventId = EventIdGenerator.forMatchCompleted(match.getId());

        // 1. Simulate crash strictly after Kafka ack and before marking published_at
        outboxPublisher.setPublishHook(row -> {
            throw new IllegalStateException("Simulated crash before updating published_at");
        });
        assertThatThrownBy(() -> outboxPublisher.publishPendingBatch())
                .hasMessageContaining("Simulated crash");

        // Verify outbox row remains unpublished due to transaction rollback
        List<OutboxEntity> remaining = outboxRepository.findAll();
        assertThat(remaining).anyMatch(r -> r.getAggregateId().equals(match.getId()) && r.getPublishedAt() == null);

        // 2. Restart publisher (restore NO_OP hook) and republish
        outboxPublisher.setPublishHook(OutboxPublishHook.NO_OP);
        int published = outboxPublisher.publishPendingBatch();
        assertThat(published).isGreaterThanOrEqualTo(1);

        // 3. Consume from Kafka and verify both at-least-once deliveries carry identical deterministic eventId
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "scenario-c-verifier-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class
        ))) {
            consumer.subscribe(List.of(TelemetryConstants.TOPIC_MATCH_COMPLETED_V1));
            List<MatchCompletedEvent> received = new ArrayList<>();
            long deadline = System.currentTimeMillis() + 10_000;
            while (received.size() < 2 && System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                for (ConsumerRecord<String, String> rec : records) {
                    MatchCompletedEvent ev = objectMapper.readValue(rec.value(), MatchCompletedEvent.class);
                    if (ev.matchId().equals(match.getId())) {
                        received.add(ev);
                    }
                }
            }
            assertThat(received).hasSizeGreaterThanOrEqualTo(2);
            assertThat(received).allSatisfy(ev -> assertThat(ev.eventId()).isEqualTo(expectedEventId));
        }
    }
}
