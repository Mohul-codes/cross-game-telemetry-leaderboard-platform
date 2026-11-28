package com.telemetry.gateway.ratelimit;

import com.telemetry.events.TelemetryConstants;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;

@Configuration
public class RateLimitConfig {

    /**
     * Resolves the Redis token-bucket key using the trusted X-Player-Id header when authenticated,
     * falling back to client IP for unauthenticated/public routes.
     */
    @Bean("playerOrIpKeyResolver")
    public KeyResolver playerOrIpKeyResolver() {
        return exchange -> {
            String playerId = exchange.getRequest().getHeaders().getFirst(TelemetryConstants.HEADER_PLAYER_ID);
            if (playerId != null && !playerId.isBlank()) {
                return Mono.just("player:" + playerId);
            }
            String forwarded = exchange.getRequest().getHeaders().getFirst("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                return Mono.just("ip:" + forwarded.split(",")[0].trim());
            }
            InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
            String ip = remote != null && remote.getAddress() != null ? remote.getAddress().getHostAddress() : "unknown";
            return Mono.just("ip:" + ip);
        };
    }
}
