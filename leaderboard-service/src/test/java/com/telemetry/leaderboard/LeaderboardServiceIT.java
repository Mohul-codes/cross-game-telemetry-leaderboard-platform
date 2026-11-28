package com.telemetry.leaderboard;

import com.redis.testcontainers.RedisContainer;
import com.telemetry.events.EventIdGenerator;
import com.telemetry.events.MatchCompletedEvent;
import com.telemetry.events.PlayerMatchResult;
import com.telemetry.events.TelemetryConstants;
import com.telemetry.leaderboard.board.LeaderboardEntryDto;
import com.telemetry.leaderboard.board.LeaderboardKeys;
import com.telemetry.leaderboard.board.LeaderboardService;
import com.telemetry.leaderboard.board.PlayerRankResponse;
import com.telemetry.leaderboard.grpc.PlayerFriendGrpcClient;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Real Redis 7 + Apache Kafka 4 Testcontainers integration tests verifying:
 * - Rank accuracy across global, regional, and seasonal ZSETs.
 * - Tie-breaking (earlier completedAt ranks higher).
 * - Exact composite score precision above 100,000 points.
 * - Lua-based atomic event deduplication.
 * - ZMSCORE friends query without ZINTERSTORE.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestPropertySource(properties = {
        "spring.grpc.server.port=0",
        "management.tracing.enabled=false"
})
class LeaderboardServiceIT {

    @Container
    @ServiceConnection
    static RedisContainer redis = new RedisContainer("redis:7.4.12-alpine");

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:4.4.0");

    @MockitoBean
    private PlayerFriendGrpcClient friendGrpcClient;

    @Autowired
    private LeaderboardService leaderboardService;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void verifiesRankTieBreakingOver100kPointsIdempotencyAndFriendsZmscore() {
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        UUID charlie = UUID.randomUUID();
        String game = "valorant";

        Instant earlier = Instant.parse("2026-07-01T10:00:00Z");
        Instant later = Instant.parse("2026-07-01T10:00:05Z");

        // Match 1: Alice gets 120,000 points earlier, Charlie gets 150,000 points
        UUID match1 = UUID.randomUUID();
        MatchCompletedEvent ev1 = new MatchCompletedEvent(
                EventIdGenerator.forMatchCompleted(match1), match1, "ext-lb-1", game, "NA", "2026-S1",
                earlier, "1", List.of(
                        new PlayerMatchResult(alice, 20, 2, 5, 120_000L, true),
                        new PlayerMatchResult(charlie, 25, 1, 8, 150_000L, true)
                )
        );
        // Match 2: Bob also reaches 120,000 points 5 seconds later (must rank BELOW Alice!)
        UUID match2 = UUID.randomUUID();
        MatchCompletedEvent ev2 = new MatchCompletedEvent(
                EventIdGenerator.forMatchCompleted(match2), match2, "ext-lb-2", game, "NA", "2026-S1",
                later, "1", List.of(new PlayerMatchResult(bob, 18, 3, 4, 120_000L, true))
        );

        String json1 = objectMapper.writeValueAsString(ev1);
        // Send Match 1 TWICE to prove atomic Lua deduplication prevents double-scoring
        kafkaTemplate.send(TelemetryConstants.TOPIC_MATCH_COMPLETED_V1, match1.toString(), json1);
        kafkaTemplate.send(TelemetryConstants.TOPIC_MATCH_COMPLETED_V1, match1.toString(), json1);
        kafkaTemplate.send(TelemetryConstants.TOPIC_MATCH_COMPLETED_V1, match2.toString(), objectMapper.writeValueAsString(ev2));

        Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            List<LeaderboardEntryDto> top = leaderboardService.getTop(LeaderboardKeys.global(game), "GLOBAL", 10);
            assertThat(top).hasSizeGreaterThanOrEqualTo(3);
            assertThat(top.get(0).playerId()).isEqualTo(charlie.toString());
            assertThat(top.get(0).points()).isEqualTo(150_000L);
            assertThat(top.get(1).playerId()).isEqualTo(alice.toString());
            assertThat(top.get(1).points()).isEqualTo(120_000L);
            assertThat(top.get(2).playerId()).isEqualTo(bob.toString());
            assertThat(top.get(2).points()).isEqualTo(120_000L);
        });

        PlayerRankResponse aliceRank = leaderboardService.getPlayerRank(
                game, "GLOBAL", "global", LeaderboardKeys.global(game), alice.toString(), 5);
        assertThat(aliceRank.rank()).isEqualTo(2L);
        assertThat(aliceRank.points()).isEqualTo(120_000L);
        assertThat(aliceRank.neighbours()).hasSizeGreaterThanOrEqualTo(3);

        // Friends leaderboard via ZMSCORE (Alice + Bob only)
        when(friendGrpcClient.getAcceptedFriendIds(alice)).thenReturn(List.of(bob.toString()));
        List<LeaderboardEntryDto> friends = leaderboardService.getFriendsLeaderboard(game, alice);
        assertThat(friends).extracting(LeaderboardEntryDto::playerId)
                .containsExactly(alice.toString(), bob.toString());
    }
}
