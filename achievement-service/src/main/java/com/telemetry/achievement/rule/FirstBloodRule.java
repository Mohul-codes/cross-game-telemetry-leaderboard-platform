package com.telemetry.achievement.rule;

import org.springframework.stereotype.Component;

@Component
public class FirstBloodRule implements AchievementRule {
    @Override
    public String code() {
        return "FIRST_BLOOD";
    }

    @Override
    public boolean isSatisfied(AchievementEvaluationContext context) {
        return context.totalKills() >= 1L;
    }
}
