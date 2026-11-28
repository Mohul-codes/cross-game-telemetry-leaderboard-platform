package com.telemetry.player.player;

import java.time.Instant;
import java.util.UUID;

public record FriendshipResponse(
        UUID playerId,
        UUID friendId,
        FriendshipStatus status,
        Instant createdAt
) {
    public static FriendshipResponse from(FriendshipEntity entity) {
        return new FriendshipResponse(
                entity.getId().getPlayerId(),
                entity.getId().getFriendId(),
                entity.getStatus(),
                entity.getCreatedAt()
        );
    }
}
