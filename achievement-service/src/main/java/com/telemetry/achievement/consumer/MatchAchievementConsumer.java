package com.telemetry.achievement.consumer;

import com.telemetry.achievement.achievement.AchievementProcessor;
import com.telemetry.events.MatchCompletedEvent;
import com.telemetry.events.TelemetryConstants;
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

@Component
public class MatchAchievementConsumer {

    private static final Logger log = LoggerFactory.getLogger(MatchAchievementConsumer.class);

    private final ObjectMapper objectMapper;
    private final Validator validator;
    private final AchievementProcessor processor;
    private final MeterRegistry meterRegistry;

    public MatchAchievementConsumer(
            ObjectMapper objectMapper,
            Validator validator,
            AchievementProcessor processor,
            MeterRegistry meterRegistry) {
        this.objectMapper = objectMapper;
        this.validator = validator;
        this.processor = processor;
        this.meterRegistry = meterRegistry;
    }

    @RetryableTopic(
            attempts = "4",
            backOff = @BackOff(delay = 1000L, multiplier = 2.0),
            dltTopicSuffix = TelemetryConstants.DLT_SUFFIX,
            exclude = {
                    DeserializationException.class,
                    MessageConversionException.class,
                    IllegalArgumentException.class
            }
    )
    @KafkaListener(
            topics = TelemetryConstants.TOPIC_MATCH_COMPLETED_V1,
            groupId = "achievement-group"
    )
    public void onMatchCompleted(ConsumerRecord<String, String> record) {
        MatchCompletedEvent event = parseAndValidate(record.value());
        processor.processMatchCompleted(event);
    }

    @DltHandler
    public void onDeadLetter(ConsumerRecord<String, String> record) {
        meterRegistry.counter("telemetry.kafka.dlt.messages", "service", "achievement-service").increment();
        log.error("Achievement DLT record topic={} partition={} offset={} key={}",
                record.topic(), record.partition(), record.offset(), record.key());
    }

    private MatchCompletedEvent parseAndValidate(String payload) {
        if (payload == null || payload.isBlank()) {
            throw new IllegalArgumentException("Empty payload");
        }
        MatchCompletedEvent event;
        try {
            event = objectMapper.readValue(payload, MatchCompletedEvent.class);
        } catch (JacksonException ex) {
            throw new IllegalArgumentException("Malformed JSON payload", ex);
        }
        Set<ConstraintViolation<MatchCompletedEvent>> violations = validator.validate(event);
        if (!violations.isEmpty()) {
            throw new IllegalArgumentException("Validation failed for MatchCompletedEvent");
        }
        return event;
    }
}
