package com.telemetry.achievement;

import com.telemetry.achievement.achievement.AchievementProcessor;
import com.telemetry.achievement.achievement.PlayerAchievementsResponse;
import com.telemetry.achievement.achievement.UnlockedAchievementDto;
import com.telemetry.events.EventIdGenerator;
import com.telemetry.events.MatchCompletedEvent;
import com.telemetry.events.PlayerMatchResult;
import com.telemetry.events.TelemetryConstants;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real PostgreSQL 17 + Apache Kafka 4 Testcontainers integration test verifying:
 * - All 6 seeded achievements unlock via Kafka events.
 * - Duplicate event delivery does not double-count kills/assists or duplicate unlocks.
 * - Out-of-order late events do not corrupt the event-time win streak.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestPropertySource(properties = {
        "management.tracing.enabled=false"
})
class AchievementServiceIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17.12-alpine")
            .withDatabaseName("achievement_db")
            .withUsername("achievement_user")
            .withPassword("test_ach_pass");

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:4.4.0");

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AchievementProcessor processor;

    @Test
    void unlocksAllSixAchievementsDeduplicatesAndHonorsEventTimeOrdering() {
        UUID player = UUID.randomUUID();
        Instant base = Instant.parse("2026-08-01T10:00:00Z");

        // 5 consecutive chronological wins across 3 games, reaching >=100 kills, >=50 assists, and a flawless victory
        sendMatch(player, "valorant", base.plusSeconds(60), 25, 0, 12, true, true); // duplicate send tested here!
        sendMatch(player, "apex", base.plusSeconds(120), 25, 2, 12, true, false);
        // Late-arriving older loss (before base+60s) must NOT break the win streak
        sendMatch(player, "valorant", base.minusSeconds(300), 1, 5, 0, false, false);
        sendMatch(player, "fifa", base.plusSeconds(180), 20, 1, 10, true, false);
        sendMatch(player, "valorant", base.plusSeconds(240), 20, 2, 10, true, false);
        sendMatch(player, "apex", base.plusSeconds(300), 15, 1, 10, true, false);

        Awaitility.await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            PlayerAchievementsResponse resp = processor.getPlayerAchievements(player);
            assertThat(resp.totalKills()).isEqualTo(106L); // duplicate first match NOT double-counted
            assertThat(resp.totalAssists()).isEqualTo(54L);
            assertThat(resp.currentWinStreak()).isEqualTo(5);
            assertThat(resp.distinctGamesPlayed()).isEqualTo(3);
            assertThat(resp.unlocked()).extracting(UnlockedAchievementDto::code)
                    .containsExactlyInAnyOrder(
                            "FIRST_BLOOD",
                            "CENTURION_100_KILLS",
                            "WIN_STREAK_5",
                            "CROSS_GAME_VETERAN",
                            "FLAWLESS_VICTORY",
                            "ASSIST_MASTER_50"
                    );
        });
    }

    private void sendMatch(UUID player, String gameId, Instant completedAt,
                           int kills, int deaths, int assists, boolean won, boolean sendTwice) {
        UUID matchId = UUID.randomUUID();
        MatchCompletedEvent event = new MatchCompletedEvent(
                EventIdGenerator.forMatchCompleted(matchId),
                matchId,
                "ext-ach-" + matchId,
                gameId,
                "NA",
                "2026-S1",
                completedAt,
                "1",
                List.of(new PlayerMatchResult(player, kills, deaths, assists, 100L, won))
        );
        String json = objectMapper.writeValueAsString(event);
        kafkaTemplate.send(TelemetryConstants.TOPIC_MATCH_COMPLETED_V1, matchId.toString(), json);
        if (sendTwice) {
            kafkaTemplate.send(TelemetryConstants.TOPIC_MATCH_COMPLETED_V1, matchId.toString(), json);
        }
    }
}
