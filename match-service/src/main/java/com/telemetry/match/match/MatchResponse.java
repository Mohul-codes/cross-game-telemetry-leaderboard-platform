package com.telemetry.match.match;

import java.time.Instant;
import java.util.UUID;

public record MatchResponse(
        UUID matchId,
        String externalMatchId,
        String gameId,
        String region,
        String seasonId,
        Instant completedAt,
        int participantCount,
        boolean duplicate
) {
}
