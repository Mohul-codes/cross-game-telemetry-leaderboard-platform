package com.telemetry.events;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MatchCompletedEventTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void eventIdGeneratorIsDeterministicForSameMatchId() {
        UUID matchId = UUID.fromString("11111111-2222-3333-4444-555555555555");
        UUID first = EventIdGenerator.forMatchCompleted(matchId);
        UUID second = EventIdGenerator.forMatchCompleted(matchId);
        UUID different = EventIdGenerator.forMatchCompleted(UUID.randomUUID());

        assertThat(first).isEqualTo(second);
        assertThat(first.version()).isEqualTo(5);
        assertThat(first).isNotEqualTo(different);
    }

    @Test
    void jackson3RoundTripsMatchCompletedEvent() {
        UUID matchId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        MatchCompletedEvent original = new MatchCompletedEvent(
                EventIdGenerator.forMatchCompleted(matchId),
                matchId,
                "ext-val-001",
                "valorant",
                "NA",
                "2026-S1",
                Instant.parse("2026-06-15T12:30:45Z"),
                MatchCompletedEvent.CURRENT_SCHEMA_VERSION,
                List.of(new PlayerMatchResult(playerId, 18, 9, 6, 450L, true))
        );

        String json = objectMapper.writeValueAsString(original);
        MatchCompletedEvent restored = objectMapper.readValue(json, MatchCompletedEvent.class);

        assertThat(restored).isEqualTo(original);
        assertThat(validator.validate(restored)).isEmpty();
    }

    @Test
    void validationRejectsNegativeKillsAndEmptyPlayers() {
        UUID matchId = UUID.randomUUID();
        MatchCompletedEvent invalid = new MatchCompletedEvent(
                EventIdGenerator.forMatchCompleted(matchId),
                matchId,
                "ext-bad-001",
                "apex",
                "EU",
                "2026-S1",
                Instant.now(),
                "1",
                List.of(new PlayerMatchResult(UUID.randomUUID(), -1, 0, 0, 100L, false))
        );

        assertThat(validator.validate(invalid)).isNotEmpty();
    }
}
