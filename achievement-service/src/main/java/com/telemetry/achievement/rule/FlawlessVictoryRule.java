package com.telemetry.achievement.rule;

import org.springframework.stereotype.Component;

@Component
public class FlawlessVictoryRule implements AchievementRule {
    @Override
    public String code() {
        return "FLAWLESS_VICTORY";
    }

    @Override
    public boolean isSatisfied(AchievementEvaluationContext context) {
        return context.matchResult().won()
                && context.matchResult().deaths() == 0
                && context.matchResult().kills() >= 1;
    }
}
