package com.telemetry.achievement.rule;

import org.springframework.stereotype.Component;

@Component
public class CrossGameVeteranRule implements AchievementRule {
    @Override
    public String code() {
        return "CROSS_GAME_VETERAN";
    }

    @Override
    public boolean isSatisfied(AchievementEvaluationContext context) {
        return context.distinctGamesPlayed() >= 3;
    }
}
