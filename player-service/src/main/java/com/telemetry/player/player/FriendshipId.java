package com.telemetry.player.player;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public class FriendshipId implements Serializable {

    @Column(name = "player_id", nullable = false)
    private UUID playerId;

    @Column(name = "friend_id", nullable = false)
    private UUID friendId;

    protected FriendshipId() {
    }

    public FriendshipId(UUID playerId, UUID friendId) {
        this.playerId = playerId;
        this.friendId = friendId;
    }

    public UUID getPlayerId() {
        return playerId;
    }

    public UUID getFriendId() {
        return friendId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof FriendshipId that)) return false;
        return Objects.equals(playerId, that.playerId) && Objects.equals(friendId, that.friendId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(playerId, friendId);
    }
}
