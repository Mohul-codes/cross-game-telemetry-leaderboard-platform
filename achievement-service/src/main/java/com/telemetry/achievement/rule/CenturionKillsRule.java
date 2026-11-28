package com.telemetry.achievement.rule;

import org.springframework.stereotype.Component;

@Component
public class CenturionKillsRule implements AchievementRule {
    @Override
    public String code() {
        return "CENTURION_100_KILLS";
    }

    @Override
    public boolean isSatisfied(AchievementEvaluationContext context) {
        return context.totalKills() >= 100L;
    }
}
