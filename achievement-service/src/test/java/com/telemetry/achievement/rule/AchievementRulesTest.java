package com.telemetry.achievement.rule;

import com.telemetry.achievement.achievement.AchievementProcessor;
import com.telemetry.events.PlayerMatchResult;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AchievementRulesTest {

    private static final UUID PLAYER = UUID.randomUUID();

    @Test
    void firstBloodRuleRequiresAtLeastOneKill() {
        FirstBloodRule rule = new FirstBloodRule();
        assertThat(rule.code()).isEqualTo("FIRST_BLOOD");
        assertThat(rule.isSatisfied(ctx(0, 0, 0, false, 0, 0, 0, 1))).isFalse();
        assertThat(rule.isSatisfied(ctx(1, 2, 0, false, 1, 0, 0, 1))).isTrue();
    }

    @Test
    void centurionKillsRuleRequires100CumulativeKills() {
        CenturionKillsRule rule = new CenturionKillsRule();
        assertThat(rule.code()).isEqualTo("CENTURION_100_KILLS");
        assertThat(rule.isSatisfied(ctx(5, 1, 0, true, 99, 0, 1, 1))).isFalse();
        assertThat(rule.isSatisfied(ctx(5, 1, 0, true, 100, 0, 1, 1))).isTrue();
    }

    @Test
    void winStreakRuleRequires5ConsecutiveWins() {
        WinStreakRule rule = new WinStreakRule();
        assertThat(rule.code()).isEqualTo("WIN_STREAK_5");
        assertThat(rule.isSatisfied(ctx(2, 1, 0, true, 10, 0, 4, 1))).isFalse();
        assertThat(rule.isSatisfied(ctx(2, 1, 0, true, 12, 0, 5, 1))).isTrue();
    }

    @Test
    void crossGameVeteranRuleRequires3DistinctGames() {
        CrossGameVeteranRule rule = new CrossGameVeteranRule();
        assertThat(rule.code()).isEqualTo("CROSS_GAME_VETERAN");
        assertThat(rule.isSatisfied(ctx(1, 1, 1, true, 5, 5, 1, 2))).isFalse();
        assertThat(rule.isSatisfied(ctx(1, 1, 1, true, 6, 6, 2, 3))).isTrue();
    }

    @Test
    void flawlessVictoryRequiresWinZeroDeathsAndAtLeastOneKill() {
        FlawlessVictoryRule rule = new FlawlessVictoryRule();
        assertThat(rule.code()).isEqualTo("FLAWLESS_VICTORY");
        assertThat(rule.isSatisfied(ctx(5, 0, 2, true, 5, 2, 1, 1))).isTrue();
        assertThat(rule.isSatisfied(ctx(5, 1, 2, true, 5, 2, 1, 1))).isFalse();
        assertThat(rule.isSatisfied(ctx(5, 0, 2, false, 5, 2, 0, 1))).isFalse();
        assertThat(rule.isSatisfied(ctx(0, 0, 5, true, 0, 5, 1, 1))).isFalse();
    }

    @Test
    void assistMasterRuleRequires50CumulativeAssists() {
        AssistMasterRule rule = new AssistMasterRule();
        assertThat(rule.code()).isEqualTo("ASSIST_MASTER_50");
        assertThat(rule.isSatisfied(ctx(1, 1, 4, true, 10, 49, 1, 1))).isFalse();
        assertThat(rule.isSatisfied(ctx(1, 1, 4, true, 10, 50, 1, 1))).isTrue();
    }

    @Test
    void staleOutOfOrderEventDoesNotAlterWinStreak() {
        Instant t2 = Instant.parse("2026-06-10T12:00:00Z");
        Instant t1Older = Instant.parse("2026-06-10T11:55:00Z");
        Instant t3Newer = Instant.parse("2026-06-10T12:05:00Z");

        // Stale loss arriving late must NOT reset an active win streak
        assertThat(AchievementProcessor.computeNextWinStreak(4, t2, t1Older, false)).isEqualTo(4);
        // Stale win arriving late must NOT artificially increment an active win streak
        assertThat(AchievementProcessor.computeNextWinStreak(4, t2, t1Older, true)).isEqualTo(4);
        // Newer win advances streak to 5
        assertThat(AchievementProcessor.computeNextWinStreak(4, t2, t3Newer, true)).isEqualTo(5);
        // Newer loss resets streak to 0
        assertThat(AchievementProcessor.computeNextWinStreak(5, t2, t3Newer, false)).isEqualTo(0);
    }

    private static AchievementEvaluationContext ctx(int kills, int deaths, int assists, boolean won,
                                                    long totalKills, long totalAssists, int streak, int games) {
        return new AchievementEvaluationContext(
                new PlayerMatchResult(PLAYER, kills, deaths, assists, 100L, won),
                totalKills, totalAssists, streak, games
        );
    }
}
