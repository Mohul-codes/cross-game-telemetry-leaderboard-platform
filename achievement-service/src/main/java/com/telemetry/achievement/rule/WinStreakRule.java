package com.telemetry.achievement.rule;

import org.springframework.stereotype.Component;

@Component
public class WinStreakRule implements AchievementRule {
    @Override
    public String code() {
        return "WIN_STREAK_5";
    }

    @Override
    public boolean isSatisfied(AchievementEvaluationContext context) {
        return context.currentWinStreak() >= 5;
    }
}
