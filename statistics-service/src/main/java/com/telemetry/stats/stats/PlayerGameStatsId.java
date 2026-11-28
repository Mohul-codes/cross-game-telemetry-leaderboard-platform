package com.telemetry.stats.stats;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Embeddable
public class PlayerGameStatsId implements Serializable {

    @Column(name = "player_id", nullable = false)
    private UUID playerId;

    @Column(name = "game_id", nullable = false, length = 64)
    private String gameId;

    protected PlayerGameStatsId() {
    }

    public PlayerGameStatsId(UUID playerId, String gameId) {
        this.playerId = playerId;
        this.gameId = gameId;
    }

    public UUID getPlayerId() {
        return playerId;
    }

    public String getGameId() {
        return gameId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PlayerGameStatsId that)) return false;
        return Objects.equals(playerId, that.playerId) && Objects.equals(gameId, that.gameId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(playerId, gameId);
    }
}
