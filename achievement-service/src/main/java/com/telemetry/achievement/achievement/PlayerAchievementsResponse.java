package com.telemetry.achievement.achievement;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PlayerAchievementsResponse(
        UUID playerId,
        long totalKills,
        long totalAssists,
        int currentWinStreak,
        int distinctGamesPlayed,
        Instant lastEventAt,
        List<UnlockedAchievementDto> unlocked
) {
    public PlayerAchievementsResponse {
        unlocked = unlocked == null ? List.of() : List.copyOf(unlocked);
    }
}
