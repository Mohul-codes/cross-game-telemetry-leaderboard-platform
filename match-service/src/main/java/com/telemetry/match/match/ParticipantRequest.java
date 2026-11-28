package com.telemetry.match.match;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record ParticipantRequest(
        @NotNull UUID playerId,
        @Min(0) int kills,
        @Min(0) int deaths,
        @Min(0) int assists,
        @Min(-1_000_000) @Max(1_000_000) long scoreDelta,
        boolean won
) {
}
