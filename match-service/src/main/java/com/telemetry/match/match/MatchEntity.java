package com.telemetry.match.match;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "matches")
public class MatchEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "external_match_id", nullable = false, length = 128, unique = true)
    private String externalMatchId;

    @Column(name = "game_id", nullable = false, length = 64)
    private String gameId;

    @Column(name = "region", nullable = false, length = 10)
    private String region;

    @Column(name = "season_id", nullable = false, length = 64)
    private String seasonId;

    @Column(name = "completed_at", nullable = false)
    private Instant completedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @OneToMany(mappedBy = "match", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<MatchParticipantEntity> participants = new ArrayList<>();

    protected MatchEntity() {
    }

    public MatchEntity(UUID id, String externalMatchId, String gameId, String region,
                       String seasonId, Instant completedAt, Instant createdAt) {
        this.id = id;
        this.externalMatchId = externalMatchId;
        this.gameId = gameId;
        this.region = region;
        this.seasonId = seasonId;
        this.completedAt = completedAt;
        this.createdAt = createdAt;
    }

    public void addParticipant(MatchParticipantEntity participant) {
        participants.add(participant);
    }

    public UUID getId() {
        return id;
    }

    public String getExternalMatchId() {
        return externalMatchId;
    }

    public String getGameId() {
        return gameId;
    }

    public String getRegion() {
        return region;
    }

    public String getSeasonId() {
        return seasonId;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public List<MatchParticipantEntity> getParticipants() {
        return participants;
    }
}
