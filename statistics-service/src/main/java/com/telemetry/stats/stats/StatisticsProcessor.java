package com.telemetry.stats.stats;

import com.telemetry.events.MatchCompletedEvent;
import com.telemetry.events.PlayerMatchResult;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies match statistics in a single atomic database transaction:
 * 1. Deduplicates via {@code INSERT INTO processed_events ... ON CONFLICT DO NOTHING}.
 * 2. Applies atomic SQL {@code INSERT ... ON CONFLICT (player_id, game_id) DO UPDATE} upserts.
 * Never performs read-modify-write loops.
 */
@Service
public class StatisticsProcessor {

    private static final Logger log = LoggerFactory.getLogger(StatisticsProcessor.class);

    private static final String INSERT_PROCESSED_EVENT_SQL = """
            INSERT INTO processed_events (event_id, processed_at)
            VALUES (?, NOW())
            ON CONFLICT (event_id) DO NOTHING
            """;

    private static final String UPSERT_STATS_SQL = """
            INSERT INTO player_game_stats (player_id, game_id, kills, deaths, assists, matches_played, wins, updated_at)
            VALUES (?, ?, ?, ?, ?, 1, ?, NOW())
            ON CONFLICT (player_id, game_id) DO UPDATE SET
                kills          = player_game_stats.kills + EXCLUDED.kills,
                deaths         = player_game_stats.deaths + EXCLUDED.deaths,
                assists        = player_game_stats.assists + EXCLUDED.assists,
                matches_played = player_game_stats.matches_played + 1,
                wins           = player_game_stats.wins + EXCLUDED.wins,
                updated_at     = NOW()
            """;

    private final JdbcTemplate jdbcTemplate;
    private final MeterRegistry meterRegistry;
    private volatile Runnable beforeCommitHook = () -> { };

    public StatisticsProcessor(JdbcTemplate jdbcTemplate, MeterRegistry meterRegistry) {
        this.jdbcTemplate = jdbcTemplate;
        this.meterRegistry = meterRegistry;
    }

    /** Test-only hook invoked inside transaction after upsert and before commit (Scenario A). */
    public void setBeforeCommitHook(Runnable beforeCommitHook) {
        this.beforeCommitHook = beforeCommitHook == null ? () -> { } : beforeCommitHook;
    }

    @Transactional
    public boolean processMatchCompleted(MatchCompletedEvent event) {
        int inserted = jdbcTemplate.update(INSERT_PROCESSED_EVENT_SQL, event.eventId());
        if (inserted == 0) {
            meterRegistry.counter("telemetry.kafka.duplicates.skipped", "service", "statistics-service").increment();
            log.info("Skipped duplicate match eventId={} matchId={}", event.eventId(), event.matchId());
            return false;
        }

        for (PlayerMatchResult player : event.players()) {
            jdbcTemplate.update(
                    UPSERT_STATS_SQL,
                    player.playerId(),
                    event.gameId(),
                    player.kills(),
                    player.deaths(),
                    player.assists(),
                    player.won() ? 1L : 0L
            );
        }

        beforeCommitHook.run();
        log.info("Updated statistics for matchId={} eventId={} players={}",
                event.matchId(), event.eventId(), event.players().size());
        return true;
    }
}
