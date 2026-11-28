package com.telemetry.stats.consumer;

import com.telemetry.events.MatchCompletedEvent;
import com.telemetry.events.TelemetryConstants;
import com.telemetry.stats.stats.StatisticsProcessor;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.BackOff;
import org.springframework.kafka.annotation.DltHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.messaging.converter.MessageConversionException;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.Set;

/**
 * Consumes {@code match.completed.v1} in consumer group {@code statistics-group}.
 * Configured with 1 initial attempt + 3 retries (1s, 2s, 4s exponential backoff),
 * DLT suffix {@code .dlt} ({@code match.completed.v1.dlt}), and immediate DLT routing
 * for non-retryable deserialization/validation poison messages.
 */
@Component
public class MatchStatisticsConsumer {

    private static final Logger log = LoggerFactory.getLogger(MatchStatisticsConsumer.class);

    private final ObjectMapper objectMapper;
    private final Validator validator;
    private final StatisticsProcessor processor;
    private final MeterRegistry meterRegistry;
    private volatile Runnable afterCommitBeforeAckHook = () -> { };

    public MatchStatisticsConsumer(
            ObjectMapper objectMapper,
            Validator validator,
            StatisticsProcessor processor,
            MeterRegistry meterRegistry) {
        this.objectMapper = objectMapper;
        this.validator = validator;
        this.processor = processor;
        this.meterRegistry = meterRegistry;
    }

    /** Test-only hook invoked strictly after DB commit and before Kafka offset ack (Scenario B). */
    public void setAfterCommitBeforeAckHook(Runnable hook) {
        this.afterCommitBeforeAckHook = hook == null ? () -> { } : hook;
    }

    @RetryableTopic(
            attempts = "4",
            backOff = @BackOff(delay = 1000L, multiplier = 2.0),
            dltTopicSuffix = TelemetryConstants.DLT_SUFFIX,
            exclude = {
                    DeserializationException.class,
                    MessageConversionException.class,
                    InvalidEventException.class
            }
    )
    @KafkaListener(
            topics = TelemetryConstants.TOPIC_MATCH_COMPLETED_V1,
            groupId = "statistics-group"
    )
    public void onMatchCompleted(ConsumerRecord<String, String> record) {
        MatchCompletedEvent event = parseAndValidate(record.value());
        processor.processMatchCompleted(event);
        afterCommitBeforeAckHook.run();
    }

    @DltHandler
    public void onDeadLetter(ConsumerRecord<String, String> record) {
        meterRegistry.counter("telemetry.kafka.dlt.messages", "service", "statistics-service").increment();
        log.error("Routed poison/failed record to DLT topic={} partition={} offset={} key={}",
                record.topic(), record.partition(), record.offset(), record.key());
    }

    private MatchCompletedEvent parseAndValidate(String payload) {
        if (payload == null || payload.isBlank()) {
            throw new InvalidEventException("Empty match.completed.v1 payload");
        }
        MatchCompletedEvent event;
        try {
            event = objectMapper.readValue(payload, MatchCompletedEvent.class);
        } catch (JacksonException ex) {
            throw new InvalidEventException("Malformed JSON in match.completed.v1 payload", ex);
        }
        Set<ConstraintViolation<MatchCompletedEvent>> violations = validator.validate(event);
        if (!violations.isEmpty()) {
            throw new InvalidEventException("Validation failed for match.completed.v1 event: " + violations.size() + " errors");
        }
        return event;
    }
}
