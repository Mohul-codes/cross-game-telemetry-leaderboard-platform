package com.telemetry.gateway.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "telemetry.gateway")
public record GatewaySecurityProperties(
        String jwtPublicKeyPath,
        List<String> gameServerApiKeys
) {
    public GatewaySecurityProperties {
        gameServerApiKeys = gameServerApiKeys == null ? List.of() : List.copyOf(gameServerApiKeys);
    }
}
