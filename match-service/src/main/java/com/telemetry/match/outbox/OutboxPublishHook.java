package com.telemetry.match.outbox;

/**
 * Extension hook invoked strictly between Kafka broker acknowledgement and marking
 * {@code published_at}. Production default is a no-op; integration tests can override
 * it to deterministically simulate an outbox publisher crash (Scenario C).
 */
@FunctionalInterface
public interface OutboxPublishHook {

    OutboxPublishHook NO_OP = row -> { };

    void afterKafkaAckBeforeMarkPublished(OutboxEntity row);
}
