package com.telemetry.player.player;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "friendships")
public class FriendshipEntity {

    @EmbeddedId
    private FriendshipId id;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private FriendshipStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected FriendshipEntity() {
    }

    public FriendshipEntity(FriendshipId id, FriendshipStatus status, Instant createdAt) {
        this.id = id;
        this.status = status;
        this.createdAt = createdAt;
    }

    public FriendshipId getId() {
        return id;
    }

    public FriendshipStatus getStatus() {
        return status;
    }

    public void accept() {
        this.status = FriendshipStatus.ACCEPTED;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
