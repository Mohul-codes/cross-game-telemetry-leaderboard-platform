package com.telemetry.achievement.achievement;

import java.time.Instant;

public record UnlockedAchievementDto(
        String code,
        String name,
        String description,
        Instant unlockedAt
) {
}
