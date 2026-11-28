package com.telemetry.player.player;

import java.time.Instant;
import java.util.UUID;

public record PlayerResponse(
        UUID id,
        String username,
        String region,
        Instant createdAt
) {
    public static PlayerResponse from(PlayerEntity entity) {
        return new PlayerResponse(
                entity.getId(),
                entity.getUsername(),
                entity.getRegion(),
                entity.getCreatedAt()
        );
    }
}
