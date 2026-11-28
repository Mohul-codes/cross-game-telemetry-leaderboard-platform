package com.telemetry.leaderboard.score;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompositeScoreEncoderTest {

    @Test
    void higherPointsAlwaysRankHigherRegardlessOfTimestamp() {
        Instant early = Instant.parse("2026-01-02T00:00:00Z");
        Instant late = Instant.parse("2029-12-31T23:59:59Z");

        double score100Late = CompositeScoreEncoder.encode(100, late);
        double score99Early = CompositeScoreEncoder.encode(99, early);

        assertThat(score100Late).isGreaterThan(score99Early);
        assertThat(CompositeScoreEncoder.decodePoints(score100Late)).isEqualTo(100L);
        assertThat(CompositeScoreEncoder.decodePoints(score99Early)).isEqualTo(99L);
    }

    @Test
    void equalPointsBreakTiesInFavorOfEarlierAchievementTime() {
        Instant t1 = Instant.parse("2026-06-01T12:00:00Z");
        Instant t2 = Instant.parse("2026-06-01T12:00:01Z");

        double earlier = CompositeScoreEncoder.encode(50_000, t1);
        double later = CompositeScoreEncoder.encode(50_000, t2);

        assertThat(earlier).isGreaterThan(later);
        assertThat(CompositeScoreEncoder.decodePoints(earlier)).isEqualTo(50_000L);
        assertThat(CompositeScoreEncoder.decodePoints(later)).isEqualTo(50_000L);
        assertThat(CompositeScoreEncoder.decodeAchievedAt(earlier)).isEqualTo(t1);
        assertThat(CompositeScoreEncoder.decodeAchievedAt(later)).isEqualTo(t2);
    }

    @Test
    void preservesExactOneSecondTieBreakingAbove100000Points() {
        Instant t1 = Instant.parse("2027-03-15T08:30:00Z");
        Instant t2 = Instant.parse("2027-03-15T08:30:01Z");

        long highPoints = 250_000L;
        double s1 = CompositeScoreEncoder.encode(highPoints, t1);
        double s2 = CompositeScoreEncoder.encode(highPoints, t2);

        assertThat(s1).isGreaterThan(s2);
        assertThat(CompositeScoreEncoder.decodePoints(s1)).isEqualTo(highPoints);
        assertThat(CompositeScoreEncoder.decodePoints(s2)).isEqualTo(highPoints);
        assertThat(CompositeScoreEncoder.decodeAchievedAt(s1)).isEqualTo(t1);
        assertThat(CompositeScoreEncoder.decodeAchievedAt(s2)).isEqualTo(t2);
    }

    @Test
    void rejectsOverflowPointsAndOutOfEpochTimestamps() {
        Instant validTime = Instant.parse("2026-05-01T00:00:00Z");
        assertThatThrownBy(() -> CompositeScoreEncoder.encode(CompositeScoreEncoder.MAX_POINTS + 1, validTime))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CompositeScoreEncoder.encode(-1, validTime))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CompositeScoreEncoder.encode(10, Instant.parse("2025-12-31T23:59:59Z")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
