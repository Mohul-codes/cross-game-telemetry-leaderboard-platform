package com.telemetry.events;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Frozen Kafka payload published on {@code match.completed.v1}.
 * Schema versioning is handled via topic suffix ({@code .v1}) and {@link #schemaVersion()}.
 */
public record MatchCompletedEvent(
        @NotNull UUID eventId,
        @NotNull UUID matchId,
        @NotBlank String externalMatchId,
        @NotBlank String gameId,
        @NotBlank String region,
        @NotBlank String seasonId,
        @NotNull Instant completedAt,
        @NotBlank String schemaVersion,
        @NotEmpty @Size(min = 1, max = 100) List<@Valid PlayerMatchResult> players
) {
    public static final String CURRENT_SCHEMA_VERSION = "1";

    public MatchCompletedEvent {
        players = players == null ? List.of() : List.copyOf(players);
    }
}
