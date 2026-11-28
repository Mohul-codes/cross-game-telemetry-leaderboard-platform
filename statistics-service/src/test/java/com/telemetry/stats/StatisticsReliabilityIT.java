package com.telemetry.stats;

import com.telemetry.events.EventIdGenerator;
import com.telemetry.events.MatchCompletedEvent;
import com.telemetry.events.PlayerMatchResult;
import com.telemetry.events.TelemetryConstants;
import com.telemetry.stats.consumer.MatchStatisticsConsumer;
import com.telemetry.stats.stats.PlayerGameStatsEntity;
import com.telemetry.stats.stats.PlayerGameStatsId;
import com.telemetry.stats.stats.PlayerGameStatsRepository;
import com.telemetry.stats.stats.StatisticsProcessor;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real PostgreSQL 17 + Apache Kafka 4 Testcontainers integration suite verifying:
 * - Exact single-count under duplicate Kafka deliveries.
 * - Scenario A: Consumer crash before DB commit -> rollback -> retry -> counted once.
 * - Scenario B: Consumer crash after DB commit before offset ack -> redelivery -> duplicate skipped.
 * - Scenario D: Malformed poison message -> bypasses retries -> lands in match.completed.v1.dlt.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@TestPropertySource(properties = {
        "management.tracing.enabled=false"
})
class StatisticsReliabilityIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17.12-alpine")
            .withDatabaseName("stats_db")
            .withUsername("stats_user")
            .withPassword("test_stats_pass");

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:4.4.0");

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PlayerGameStatsRepository statsRepository;

    @Autowired
    private StatisticsProcessor statisticsProcessor;

    @Autowired
    private MatchStatisticsConsumer consumer;

    @Test
    void duplicateEventDeliveryUpdatesStatisticsExactlyOnce() {
        UUID matchId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        MatchCompletedEvent event = sampleEvent(matchId, playerId, "valorant", 14, 5, 3, true);
        String json = objectMapper.writeValueAsString(event);

        kafkaTemplate.send(TelemetryConstants.TOPIC_MATCH_COMPLETED_V1, matchId.toString(), json);
        kafkaTemplate.send(TelemetryConstants.TOPIC_MATCH_COMPLETED_V1, matchId.toString(), json);

        Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            PlayerGameStatsEntity stats = statsRepository.findById(new PlayerGameStatsId(playerId, "valorant")).orElse(null);
            assertThat(stats).isNotNull();
            assertThat(stats.getKills()).isEqualTo(14);
            assertThat(stats.getDeaths()).isEqualTo(5);
            assertThat(stats.getAssists()).isEqualTo(3);
            assertThat(stats.getMatchesPlayed()).isEqualTo(1);
            assertThat(stats.getWins()).isEqualTo(1);
        });
    }

    @Test
    void scenarioACrashBeforeDbCommitRollsBackAndProcessesOnceOnRetry() {
        UUID matchId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        AtomicBoolean failFirstAttempt = new AtomicBoolean(true);

        statisticsProcessor.setBeforeCommitHook(() -> {
            if (failFirstAttempt.compareAndSet(true, false)) {
                throw new RuntimeException("Simulated consumer crash before DB commit (Scenario A)");
            }
        });

        try {
            MatchCompletedEvent event = sampleEvent(matchId, playerId, "apex", 9, 2, 4, true);
            kafkaTemplate.send(TelemetryConstants.TOPIC_MATCH_COMPLETED_V1, matchId.toString(),
                    objectMapper.writeValueAsString(event));

            Awaitility.await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
                PlayerGameStatsEntity stats = statsRepository.findById(new PlayerGameStatsId(playerId, "apex")).orElse(null);
                assertThat(stats).isNotNull();
                assertThat(stats.getKills()).isEqualTo(9);
                assertThat(stats.getMatchesPlayed()).isEqualTo(1);
                assertThat(stats.getWins()).isEqualTo(1);
            });
        } finally {
            statisticsProcessor.setBeforeCommitHook(null);
        }
    }

    @Test
    void scenarioBCrashAfterCommitBeforeOffsetAckDeduplicatesRedelivery() {
        UUID matchId = UUID.randomUUID();
        UUID playerId = UUID.randomUUID();
        AtomicBoolean failAfterCommit = new AtomicBoolean(true);

        consumer.setAfterCommitBeforeAckHook(() -> {
            if (failAfterCommit.compareAndSet(true, false)) {
                throw new RuntimeException("Simulated consumer crash after DB commit before offset ack (Scenario B)");
            }
        });

        try {
            MatchCompletedEvent event = sampleEvent(matchId, playerId, "fifa", 4, 1, 2, true);
            kafkaTemplate.send(TelemetryConstants.TOPIC_MATCH_COMPLETED_V1, matchId.toString(),
                    objectMapper.writeValueAsString(event));

            Awaitility.await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
                PlayerGameStatsEntity stats = statsRepository.findById(new PlayerGameStatsId(playerId, "fifa")).orElse(null);
                assertThat(stats).isNotNull();
                assertThat(stats.getKills()).isEqualTo(4);
                assertThat(stats.getMatchesPlayed()).isEqualTo(1);
                assertThat(stats.getWins()).isEqualTo(1);
            });
        } finally {
            consumer.setAfterCommitBeforeAckHook(null);
        }
    }

    @Test
    void scenarioDPoisonMessageBypassesRetriesAndReachesDlt() {
        String poisonKey = "poison-" + UUID.randomUUID();
        kafkaTemplate.send(TelemetryConstants.TOPIC_MATCH_COMPLETED_V1, poisonKey, "{invalid-json-payload");

        try (KafkaConsumer<String, String> dltConsumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "dlt-verifier-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class
        ))) {
            dltConsumer.subscribe(List.of(TelemetryConstants.TOPIC_MATCH_COMPLETED_V1_DLT));
            Awaitility.await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
                ConsumerRecords<String, String> records = dltConsumer.poll(Duration.ofMillis(500));
                boolean found = false;
                for (var rec : records) {
                    if (poisonKey.equals(rec.key())) {
                        found = true;
                        break;
                    }
                }
                assertThat(found).isTrue();
            });
        }
    }

    private static MatchCompletedEvent sampleEvent(UUID matchId, UUID playerId, String gameId,
                                                   int kills, int deaths, int assists, boolean won) {
        return new MatchCompletedEvent(
                EventIdGenerator.forMatchCompleted(matchId),
                matchId,
                "ext-" + matchId,
                gameId,
                "NA",
                "2026-S1",
                Instant.now(),
                MatchCompletedEvent.CURRENT_SCHEMA_VERSION,
                List.of(new PlayerMatchResult(playerId, kills, deaths, assists, 200L, won))
        );
    }
}
