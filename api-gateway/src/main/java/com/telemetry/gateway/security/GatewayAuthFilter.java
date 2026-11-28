package com.telemetry.gateway.security;

import com.telemetry.events.TelemetryConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Enforces gateway-level authentication, header hygiene, API-key validation for match ingestion,
 * RS256 JWT validation for protected endpoints, and strict ownership authorization on friend leaderboards.
 */
@Component
public class GatewayAuthFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(GatewayAuthFilter.class);

    private static final Pattern FRIENDS_LEADERBOARD_PATTERN =
            Pattern.compile("^/api/v1/leaderboards/[^/]+/friends/([^/]+)$");
    private static final Pattern PUBLIC_LEADERBOARD_PATTERN =
            Pattern.compile("^/api/v1/leaderboards/[^/]+/(global|region/[^/]+|season/[^/]+|rank/[^/]+)$");

    private final GatewayJwtVerifier jwtVerifier;
    private final GatewaySecurityProperties properties;

    public GatewayAuthFilter(GatewayJwtVerifier jwtVerifier, GatewaySecurityProperties properties) {
        this.jwtVerifier = jwtVerifier;
        this.properties = properties;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest sanitizedRequest = stripUntrustedPlayerHeaders(exchange.getRequest());
        ServerWebExchange sanitizedExchange = exchange.mutate().request(sanitizedRequest).build();

        String path = sanitizedRequest.getURI().getPath();
        HttpMethod method = sanitizedRequest.getMethod();

        if (isPublicEndpoint(method, path)) {
            return chain.filter(sanitizedExchange);
        }

        if (HttpMethod.POST.equals(method) && "/api/v1/matches/complete".equals(path)) {
            String apiKey = sanitizedRequest.getHeaders().getFirst(TelemetryConstants.HEADER_API_KEY);
            if (!isValidGameServerApiKey(apiKey)) {
                log.warn("Rejected match ingestion request with missing/invalid API key");
                return writeProblem(sanitizedExchange, HttpStatus.UNAUTHORIZED,
                        "Invalid API Key", "A valid X-Api-Key header is required for match ingestion");
            }
            return chain.filter(sanitizedExchange);
        }

        String authHeader = sanitizedRequest.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return writeProblem(sanitizedExchange, HttpStatus.UNAUTHORIZED,
                    "Authentication Required", "A valid Bearer RS256 JWT is required");
        }

        String token = authHeader.substring("Bearer ".length()).trim();
        Optional<GatewayJwtVerifier.AuthenticatedPlayer> verified = jwtVerifier.verify(token);
        if (verified.isEmpty()) {
            return writeProblem(sanitizedExchange, HttpStatus.UNAUTHORIZED,
                    "Invalid Token", "JWT signature or expiration check failed");
        }

        GatewayJwtVerifier.AuthenticatedPlayer player = verified.get();
        Matcher friendsMatcher = FRIENDS_LEADERBOARD_PATTERN.matcher(path);
        if (friendsMatcher.matches()) {
            String pathPlayerId = friendsMatcher.group(1);
            if (!player.playerId().equals(pathPlayerId)) {
                log.warn("Forbidden friends leaderboard access caller={} requested={}", player.playerId(), pathPlayerId);
                return writeProblem(sanitizedExchange, HttpStatus.FORBIDDEN,
                        "Forbidden", "You may only query your own friends leaderboard");
            }
        }

        ServerHttpRequest authenticatedRequest = sanitizedRequest.mutate()
                .header(TelemetryConstants.HEADER_PLAYER_ID, player.playerId())
                .header(TelemetryConstants.HEADER_PLAYER_REGION, player.region())
                .build();

        return chain.filter(sanitizedExchange.mutate().request(authenticatedRequest).build());
    }

    private ServerHttpRequest stripUntrustedPlayerHeaders(ServerHttpRequest request) {
        return request.mutate()
                .headers(headers -> {
                    var toRemove = headers.headerNames().stream()
                            .filter(name -> name.toLowerCase().startsWith("x-player-"))
                            .toList();
                    toRemove.forEach(headers::remove);
                })
                .build();
    }

    private boolean isPublicEndpoint(HttpMethod method, String path) {
        if (path.startsWith("/actuator/") || path.startsWith("/swagger-ui") || path.startsWith("/v3/api-docs")) {
            return true;
        }
        if (HttpMethod.POST.equals(method) && ("/api/v1/auth/register".equals(path) || "/api/v1/auth/login".equals(path))) {
            return true;
        }
        return HttpMethod.GET.equals(method) && PUBLIC_LEADERBOARD_PATTERN.matcher(path).matches();
    }

    private boolean isValidGameServerApiKey(String providedKey) {
        if (providedKey == null || providedKey.isBlank()) {
            return false;
        }
        byte[] providedBytes = providedKey.getBytes(StandardCharsets.UTF_8);
        for (String configured : properties.gameServerApiKeys()) {
            if (configured != null && !configured.isBlank()
                    && MessageDigest.isEqual(providedBytes, configured.getBytes(StandardCharsets.UTF_8))) {
                return true;
            }
        }
        return false;
    }

    private Mono<Void> writeProblem(ServerWebExchange exchange, HttpStatus status, String title, String detail) {
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        String body = """
                {"type":"https://telemetry.platform/errors/%d","title":"%s","status":%d,"detail":"%s"}
                """.formatted(status.value(), title, status.value(), detail).trim();
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }
}
