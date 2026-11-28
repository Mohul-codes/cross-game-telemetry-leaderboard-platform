package com.telemetry.stats.stats;

import java.time.Instant;
import java.util.UUID;

/**
 * REST response with read-time derived {@code kdRatio} and {@code winRate}.
 */
public record PlayerGameStatsResponse(
        UUID playerId,
        String gameId,
        long kills,
        long deaths,
        long assists,
        long matchesPlayed,
        long wins,
        double kdRatio,
        double winRate,
        Instant updatedAt
) {
    public static double computeKdRatio(long kills, long deaths) {
        return kills / (double) Math.max(deaths, 1L);
    }

    public static double computeWinRate(long wins, long matchesPlayed) {
        return matchesPlayed <= 0L ? 0.0 : wins / (double) matchesPlayed;
    }

    public static PlayerGameStatsResponse from(PlayerGameStatsEntity entity) {
        return new PlayerGameStatsResponse(
                entity.getId().getPlayerId(),
                entity.getId().getGameId(),
                entity.getKills(),
                entity.getDeaths(),
                entity.getAssists(),
                entity.getMatchesPlayed(),
                entity.getWins(),
                computeKdRatio(entity.getKills(), entity.getDeaths()),
                computeWinRate(entity.getWins(), entity.getMatchesPlayed()),
                entity.getUpdatedAt()
        );
    }
}
