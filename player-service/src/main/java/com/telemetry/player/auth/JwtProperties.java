package com.telemetry.player.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "telemetry.jwt")
public record JwtProperties(
        String issuer,
        long expirationSeconds,
        String privateKeyPath,
        String publicKeyPath
) {
}
