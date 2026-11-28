package com.telemetry.achievement.rule;

import org.springframework.stereotype.Component;

@Component
public class AssistMasterRule implements AchievementRule {
    @Override
    public String code() {
        return "ASSIST_MASTER_50";
    }

    @Override
    public boolean isSatisfied(AchievementEvaluationContext context) {
        return context.totalAssists() >= 50L;
    }
}
