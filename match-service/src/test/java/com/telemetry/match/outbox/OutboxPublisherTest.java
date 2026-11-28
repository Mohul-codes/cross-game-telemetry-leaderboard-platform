package com.telemetry.match.outbox;

import com.telemetry.events.TelemetryConstants;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxPublisherTest {

    @Mock
    private OutboxRepository outboxRepository;
    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    @Test
    @SuppressWarnings("unchecked")
    void restoresTraceparentAndMarksPublishedOnlyAfterKafkaAck() {
        UUID matchId = UUID.randomUUID();
        String traceparent = "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";
        String headersJson = """
                {"event-id":"%s","schema-version":"1","traceparent":"%s"}
                """.formatted(UUID.randomUUID(), traceparent);
        OutboxEntity row = new OutboxEntity(matchId, TelemetryConstants.TOPIC_MATCH_COMPLETED_V1,
                matchId.toString(), "{\"matchId\":\"" + matchId + "\"}", headersJson, Instant.now());

        when(outboxRepository.lockNextUnpublishedBatch(100)).thenReturn(List.of(row));
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        OutboxPublisher publisher = new OutboxPublisher(outboxRepository, kafkaTemplate, objectMapper, 100, 5000);
        int published = publisher.publishPendingBatch();

        assertThat(published).isEqualTo(1);
        assertThat(row.getPublishedAt()).isNotNull();

        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafkaTemplate).send(captor.capture());
        ProducerRecord<String, String> sent = captor.getValue();
        assertThat(sent.key()).isEqualTo(matchId.toString());
        assertThat(new String(sent.headers().lastHeader(TelemetryConstants.HEADER_TRACEPARENT).value(), StandardCharsets.UTF_8))
                .isEqualTo(traceparent);
    }

    @Test
    @SuppressWarnings("unchecked")
    void leavesRowUnpublishedWhenCrashOccursAfterKafkaAck() {
        UUID matchId = UUID.randomUUID();
        OutboxEntity row = new OutboxEntity(matchId, TelemetryConstants.TOPIC_MATCH_COMPLETED_V1,
                matchId.toString(), "{}", "{\"event-id\":\"evt-1\",\"schema-version\":\"1\"}", Instant.now());

        when(outboxRepository.lockNextUnpublishedBatch(100)).thenReturn(List.of(row));
        when(kafkaTemplate.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        OutboxPublisher publisher = new OutboxPublisher(outboxRepository, kafkaTemplate, objectMapper, 100, 5000);
        publisher.setPublishHook(r -> {
            throw new RuntimeException("Simulated publisher crash before marking published_at");
        });

        assertThatThrownBy(publisher::publishPendingBatch)
                .hasMessageContaining("Simulated publisher crash");
        assertThat(row.getPublishedAt()).isNull();
        verify(outboxRepository, never()).save(any());
    }
}
