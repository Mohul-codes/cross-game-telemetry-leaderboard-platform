package com.telemetry.achievement.rule;

/**
 * Strategy-pattern interface implemented independently for each achievement definition.
 */
public interface AchievementRule {

    String code();

    boolean isSatisfied(AchievementEvaluationContext context);
}
