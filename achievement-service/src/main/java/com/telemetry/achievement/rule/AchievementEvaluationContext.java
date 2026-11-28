package com.telemetry.achievement.rule;

import com.telemetry.events.PlayerMatchResult;

/**
 * Snapshot passed to each {@link AchievementRule} after transactional progress updates.
 */
public record AchievementEvaluationContext(
        PlayerMatchResult matchResult,
        long totalKills,
        long totalAssists,
        int currentWinStreak,
        int distinctGamesPlayed
) {
}
