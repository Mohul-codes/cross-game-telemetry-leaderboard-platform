package com.telemetry.stats.stats;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "player_game_stats")
public class PlayerGameStatsEntity {

    @EmbeddedId
    private PlayerGameStatsId id;

    @Column(name = "kills", nullable = false)
    private long kills;

    @Column(name = "deaths", nullable = false)
    private long deaths;

    @Column(name = "assists", nullable = false)
    private long assists;

    @Column(name = "matches_played", nullable = false)
    private long matchesPlayed;

    @Column(name = "wins", nullable = false)
    private long wins;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected PlayerGameStatsEntity() {
    }

    public PlayerGameStatsEntity(PlayerGameStatsId id, long kills, long deaths, long assists,
                                 long matchesPlayed, long wins, Instant updatedAt) {
        this.id = id;
        this.kills = kills;
        this.deaths = deaths;
        this.assists = assists;
        this.matchesPlayed = matchesPlayed;
        this.wins = wins;
        this.updatedAt = updatedAt;
    }

    public PlayerGameStatsId getId() {
        return id;
    }

    public long getKills() {
        return kills;
    }

    public long getDeaths() {
        return deaths;
    }

    public long getAssists() {
        return assists;
    }

    public long getMatchesPlayed() {
        return matchesPlayed;
    }

    public long getWins() {
        return wins;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
