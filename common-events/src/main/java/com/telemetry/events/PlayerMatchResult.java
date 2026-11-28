package com.telemetry.events;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * Per-player result included inside {@link MatchCompletedEvent}.
 */
public record PlayerMatchResult(
        @NotNull UUID playerId,
        @Min(0) int kills,
        @Min(0) int deaths,
        @Min(0) int assists,
        long scoreDelta,
        boolean won
) {
}
