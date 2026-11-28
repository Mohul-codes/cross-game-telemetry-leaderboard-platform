package com.telemetry.player.auth;

import java.util.UUID;

public record AuthResponse(
        UUID playerId,
        String username,
        String email,
        String region,
        String accessToken,
        String tokenType,
        long expiresInSeconds
) {
}
