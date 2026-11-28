package com.telemetry.match.match;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;

@Entity
@Table(name = "match_participants")
public class MatchParticipantEntity {

    @EmbeddedId
    private MatchParticipantId id;

    @ManyToOne(fetch = FetchType.LAZY)
    @MapsId("matchId")
    @JoinColumn(name = "match_id", nullable = false)
    private MatchEntity match;

    @Column(name = "kills", nullable = false)
    private int kills;

    @Column(name = "deaths", nullable = false)
    private int deaths;

    @Column(name = "assists", nullable = false)
    private int assists;

    @Column(name = "score_delta", nullable = false)
    private long scoreDelta;

    @Column(name = "won", nullable = false)
    private boolean won;

    protected MatchParticipantEntity() {
    }

    public MatchParticipantEntity(MatchEntity match, MatchParticipantId id, int kills, int deaths,
                                  int assists, long scoreDelta, boolean won) {
        this.match = match;
        this.id = id;
        this.kills = kills;
        this.deaths = deaths;
        this.assists = assists;
        this.scoreDelta = scoreDelta;
        this.won = won;
    }

    public MatchParticipantId getId() {
        return id;
    }

    public int getKills() {
        return kills;
    }

    public int getDeaths() {
        return deaths;
    }

    public int getAssists() {
        return assists;
    }

    public long getScoreDelta() {
        return scoreDelta;
    }

    public boolean isWon() {
        return won;
    }
}
