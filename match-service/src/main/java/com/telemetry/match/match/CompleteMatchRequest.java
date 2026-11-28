package com.telemetry.match.match;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;

public record CompleteMatchRequest(
        @NotBlank @Size(max = 64)
        @Pattern(regexp = "^[a-z0-9_-]+$", message = "gameId must be lowercase alphanumeric with _ or -")
        String gameId,
        @NotBlank @Pattern(regexp = "^(APAC|EU|NA)$", message = "region must be APAC, EU, or NA")
        String region,
        @NotBlank @Size(max = 64)
        String seasonId,
        @NotBlank @Size(max = 128)
        String externalMatchId,
        @NotNull
        Instant completedAt,
        @NotEmpty @Size(min = 1, max = 100)
        List<@Valid ParticipantRequest> participants
) {
    public CompleteMatchRequest {
        participants = participants == null ? List.of() : List.copyOf(participants);
    }
}
