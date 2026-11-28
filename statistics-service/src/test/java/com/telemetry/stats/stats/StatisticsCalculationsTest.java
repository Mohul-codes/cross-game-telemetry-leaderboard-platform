package com.telemetry.stats.stats;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class StatisticsCalculationsTest {

    @Test
    void computesKdRatioUsingMaxDeathsOfOne() {
        assertThat(PlayerGameStatsResponse.computeKdRatio(15, 0)).isCloseTo(15.0, within(0.0001));
        assertThat(PlayerGameStatsResponse.computeKdRatio(15, 3)).isCloseTo(5.0, within(0.0001));
        assertThat(PlayerGameStatsResponse.computeKdRatio(0, 5)).isCloseTo(0.0, within(0.0001));
    }

    @Test
    void computesWinRateSafely() {
        assertThat(PlayerGameStatsResponse.computeWinRate(0, 0)).isCloseTo(0.0, within(0.0001));
        assertThat(PlayerGameStatsResponse.computeWinRate(3, 4)).isCloseTo(0.75, within(0.0001));
    }
}
