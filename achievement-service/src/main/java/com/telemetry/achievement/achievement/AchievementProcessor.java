package com.telemetry.achievement.achievement;

import com.telemetry.achievement.rule.AchievementEvaluationContext;
import com.telemetry.achievement.rule.AchievementRule;
import com.telemetry.events.MatchCompletedEvent;
import com.telemetry.events.PlayerMatchResult;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Transactionally deduplicates events, updates player progress with event-time win-streak guards,
 * evaluates all {@link AchievementRule} strategies, and persists unlocks in the same transaction.
 */
@Service
public class AchievementProcessor {

    private static final Logger log = LoggerFactory.getLogger(AchievementProcessor.class);

    private static final String INSERT_PROCESSED_SQL = """
            INSERT INTO processed_events (event_id, processed_at)
            VALUES (?, NOW())
            ON CONFLICT (event_id) DO NOTHING
            """;

    private static final String INSERT_PLAYER_GAME_SQL = """
            INSERT INTO player_games (player_id, game_id, first_played_at)
            VALUES (?, ?, NOW())
            ON CONFLICT (player_id, game_id) DO NOTHING
            """;

    /**
     * Atomic progress upsert with event-time ordering guard:
     * An event whose {@code completedAt} is strictly older than {@code last_event_at}
     * still contributes cumulative kills/assists, but NEVER mutates {@code current_win_streak}
     * or regresses {@code last_event_at}.
     */
    private static final String UPSERT_PROGRESS_SQL = """
            INSERT INTO player_progress (player_id, total_kills, total_assists, current_win_streak, last_event_at)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT (player_id) DO UPDATE SET
                total_kills        = player_progress.total_kills + EXCLUDED.total_kills,
                total_assists      = player_progress.total_assists + EXCLUDED.total_assists,
                current_win_streak = CASE
                    WHEN player_progress.last_event_at IS NULL OR EXCLUDED.last_event_at >= player_progress.last_event_at
                        THEN CASE WHEN ? THEN player_progress.current_win_streak + 1 ELSE 0 END
                    ELSE player_progress.current_win_streak
                END,
                last_event_at      = CASE
                    WHEN player_progress.last_event_at IS NULL OR EXCLUDED.last_event_at >= player_progress.last_event_at
                        THEN EXCLUDED.last_event_at
                    ELSE player_progress.last_event_at
                END
            """;

    private static final String INSERT_UNLOCK_SQL = """
            INSERT INTO player_achievements (player_id, achievement_code, unlocked_at)
            VALUES (?, ?, NOW())
            ON CONFLICT (player_id, achievement_code) DO NOTHING
            """;

    private final JdbcTemplate jdbcTemplate;
    private final List<AchievementRule> rules;
    private final MeterRegistry meterRegistry;

    public AchievementProcessor(JdbcTemplate jdbcTemplate, List<AchievementRule> rules, MeterRegistry meterRegistry) {
        this.jdbcTemplate = jdbcTemplate;
        this.rules = List.copyOf(rules);
        this.meterRegistry = meterRegistry;
    }

    @Transactional
    public boolean processMatchCompleted(MatchCompletedEvent event) {
        int inserted = jdbcTemplate.update(INSERT_PROCESSED_SQL, event.eventId());
        if (inserted == 0) {
            meterRegistry.counter("telemetry.kafka.duplicates.skipped", "service", "achievement-service").increment();
            log.info("Skipped duplicate achievement eventId={} matchId={}", event.eventId(), event.matchId());
            return false;
        }

        Timestamp completedAtTs = Timestamp.from(event.completedAt());
        for (PlayerMatchResult player : event.players()) {
            jdbcTemplate.update(INSERT_PLAYER_GAME_SQL, player.playerId(), event.gameId());
            jdbcTemplate.update(
                    UPSERT_PROGRESS_SQL,
                    player.playerId(),
                    player.kills(),
                    player.assists(),
                    player.won() ? 1 : 0,
                    completedAtTs,
                    player.won()
            );

            ProgressSnapshot snapshot = loadProgressSnapshot(player.playerId());
            AchievementEvaluationContext ctx = new AchievementEvaluationContext(
                    player,
                    snapshot.totalKills(),
                    snapshot.totalAssists(),
                    snapshot.currentWinStreak(),
                    snapshot.distinctGamesPlayed()
            );

            for (AchievementRule rule : rules) {
                if (rule.isSatisfied(ctx)) {
                    int unlocked = jdbcTemplate.update(INSERT_UNLOCK_SQL, player.playerId(), rule.code());
                    if (unlocked > 0) {
                        meterRegistry.counter("achievements.unlocked", "code", rule.code()).increment();
                        log.info("Unlocked achievement code={} playerId={} matchId={}",
                                rule.code(), player.playerId(), event.matchId());
                    }
                }
            }
        }
        return true;
    }

    @Transactional(readOnly = true)
    public PlayerAchievementsResponse getPlayerAchievements(UUID playerId) {
        ProgressSnapshot snapshot = loadProgressSnapshotOrEmpty(playerId);
        List<UnlockedAchievementDto> unlocked = jdbcTemplate.query(
                """
                SELECT pa.achievement_code, ad.name, ad.description, pa.unlocked_at
                FROM player_achievements pa
                JOIN achievement_definitions ad ON ad.code = pa.achievement_code
                WHERE pa.player_id = ?
                ORDER BY pa.unlocked_at DESC
                """,
                (rs, rowNum) -> new UnlockedAchievementDto(
                        rs.getString("achievement_code"),
                        rs.getString("name"),
                        rs.getString("description"),
                        rs.getTimestamp("unlocked_at").toInstant()
                ),
                playerId
        );
        return new PlayerAchievementsResponse(
                playerId,
                snapshot.totalKills(),
                snapshot.totalAssists(),
                snapshot.currentWinStreak(),
                snapshot.distinctGamesPlayed(),
                snapshot.lastEventAt(),
                unlocked
        );
    }

    /** Pure helper exposing the exact event-time win-streak transition for fast unit testing. */
    public static int computeNextWinStreak(int currentStreak, Instant lastEventAt, Instant incomingCompletedAt, boolean won) {
        if (lastEventAt != null && incomingCompletedAt.isBefore(lastEventAt)) {
            return currentStreak;
        }
        return won ? currentStreak + 1 : 0;
    }

    private ProgressSnapshot loadProgressSnapshot(UUID playerId) {
        ProgressSnapshot snap = loadProgressSnapshotOrEmpty(playerId);
        return snap;
    }

    private ProgressSnapshot loadProgressSnapshotOrEmpty(UUID playerId) {
        Integer distinctGames = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM player_games WHERE player_id = ?",
                Integer.class,
                playerId
        );
        int gamesCount = distinctGames == null ? 0 : distinctGames;

        List<ProgressSnapshot> rows = jdbcTemplate.query(
                """
                SELECT total_kills, total_assists, current_win_streak, last_event_at
                FROM player_progress
                WHERE player_id = ?
                """,
                (rs, rowNum) -> {
                    Timestamp ts = rs.getTimestamp("last_event_at");
                    return new ProgressSnapshot(
                            rs.getLong("total_kills"),
                            rs.getLong("total_assists"),
                            rs.getInt("current_win_streak"),
                            gamesCount,
                            ts == null ? null : ts.toInstant()
                    );
                },
                playerId
        );
        return rows.isEmpty() ? new ProgressSnapshot(0L, 0L, 0, gamesCount, null) : rows.getFirst();
    }

    private record ProgressSnapshot(
            long totalKills,
            long totalAssists,
            int currentWinStreak,
            int distinctGamesPlayed,
            Instant lastEventAt
    ) {
    }
}
