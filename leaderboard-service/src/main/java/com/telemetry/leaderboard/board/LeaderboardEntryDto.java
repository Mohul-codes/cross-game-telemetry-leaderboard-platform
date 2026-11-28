package com.telemetry.leaderboard.board;

import java.util.List;

public record LeaderboardEntryDto(
        long rank,
        String playerId,
        long points
) {
}
