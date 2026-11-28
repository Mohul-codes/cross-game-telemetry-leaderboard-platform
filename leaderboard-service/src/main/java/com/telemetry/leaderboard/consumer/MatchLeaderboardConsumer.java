package com.telemetry.leaderboard.consumer;

import com.telemetry.events.MatchCompletedEvent;
import com.telemetry.events.TelemetryConstants;
import com.telemetry.leaderboard.board.LeaderboardService;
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
public class MatchLeaderboardConsumer {

    private static final Logger log = LoggerFactory.getLogger(MatchLeaderboardConsumer.class);

    private final ObjectMapper objectMapper;
    private final Validator validator;
    private final LeaderboardService leaderboardService;
    private final MeterRegistry meterRegistry;

    public MatchLeaderboardConsumer(
            ObjectMapper objectMapper,
            Validator validator,
            LeaderboardService leaderboardService,
            MeterRegistry meterRegistry) {
        this.objectMapper = objectMapper;
        this.validator = validator;
        this.leaderboardService = leaderboardService;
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
            groupId = "leaderboard-group"
    )
    public void onMatchCompleted(ConsumerRecord<String, String> record) {
        MatchCompletedEvent event = parseAndValidate(record.value());
        leaderboardService.applyMatchCompleted(event);
    }

    @DltHandler
    public void onDeadLetter(ConsumerRecord<String, String> record) {
        meterRegistry.counter("telemetry.kafka.dlt.messages", "service", "leaderboard-service").increment();
        log.error("Leaderboard DLT record topic={} partition={} offset={} key={}",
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
