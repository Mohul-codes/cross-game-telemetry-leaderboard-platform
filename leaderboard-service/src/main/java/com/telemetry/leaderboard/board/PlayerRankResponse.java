package com.telemetry.leaderboard.board;

import java.util.List;

public record PlayerRankResponse(
        String gameId,
        String boardType,
        String scopeKey,
        String playerId,
        long rank,
        long points,
        long totalPlayers,
        List<LeaderboardEntryDto> neighbours
) {
    public PlayerRankResponse {
        neighbours = neighbours == null ? List.of() : List.copyOf(neighbours);
    }
}
