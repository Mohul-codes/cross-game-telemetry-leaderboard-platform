package com.telemetry.gateway.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.telemetry.events.TelemetryConstants;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class GatewayAuthFilterTest {

    private static KeyPair keyPair;
    private static GatewayAuthFilter filter;

    @BeforeAll
    static void setup() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        keyPair = gen.generateKeyPair();
        GatewayJwtVerifier verifier = new GatewayJwtVerifier((RSAPublicKey) keyPair.getPublic(), Clock.systemUTC());
        GatewaySecurityProperties props = new GatewaySecurityProperties(null, List.of("test-valorant-key"));
        filter = new GatewayAuthFilter(verifier, props);
    }

    @Test
    void stripsSpoofedPlayerHeadersOnPublicRoute() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/leaderboards/valorant/global")
                        .header(TelemetryConstants.HEADER_PLAYER_ID, "spoofed-id")
                        .header(TelemetryConstants.HEADER_PLAYER_REGION, "NA")
                        .build()
        );
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
        GatewayFilterChain chain = ex -> {
            forwarded.set(ex);
            return Mono.empty();
        };

        filter.filter(exchange, chain).block();

        assertThat(forwarded.get()).isNotNull();
        assertThat(forwarded.get().getRequest().getHeaders().getFirst(TelemetryConstants.HEADER_PLAYER_ID)).isNull();
        assertThat(forwarded.get().getRequest().getHeaders().getFirst(TelemetryConstants.HEADER_PLAYER_REGION)).isNull();
    }

    @Test
    void enforcesApiKeyOnMatchCompleteEndpoint() {
        MockServerWebExchange unauthorized = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/matches/complete").build()
        );
        filter.filter(unauthorized, ex -> Mono.empty()).block();
        assertThat(unauthorized.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        MockServerWebExchange authorized = MockServerWebExchange.from(
                MockServerHttpRequest.post("/api/v1/matches/complete")
                        .header(TelemetryConstants.HEADER_API_KEY, "test-valorant-key")
                        .build()
        );
        AtomicReference<Boolean> called = new AtomicReference<>(false);
        filter.filter(authorized, ex -> {
            called.set(true);
            return Mono.empty();
        }).block();
        assertThat(called.get()).isTrue();
    }

    @Test
    void injectsVerifiedHeadersAndBlocksMismatchedFriendsLeaderboard() throws Exception {
        UUID alice = UUID.randomUUID();
        UUID bob = UUID.randomUUID();
        String aliceJwt = signToken(alice.toString(), "EU", Instant.now().plusSeconds(900));

        // Allowed: querying own friends leaderboard
        MockServerWebExchange ownRequest = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/leaderboards/valorant/friends/" + alice)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceJwt)
                        .header(TelemetryConstants.HEADER_PLAYER_ID, bob.toString())
                        .build()
        );
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
        filter.filter(ownRequest, ex -> {
            forwarded.set(ex);
            return Mono.empty();
        }).block();

        assertThat(forwarded.get()).isNotNull();
        assertThat(forwarded.get().getRequest().getHeaders().getFirst(TelemetryConstants.HEADER_PLAYER_ID))
                .isEqualTo(alice.toString());
        assertThat(forwarded.get().getRequest().getHeaders().getFirst(TelemetryConstants.HEADER_PLAYER_REGION))
                .isEqualTo("EU");

        // Forbidden: Alice attempting to query Bob's friends leaderboard
        MockServerWebExchange forbiddenRequest = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/leaderboards/valorant/friends/" + bob)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceJwt)
                        .build()
        );
        filter.filter(forbiddenRequest, ex -> Mono.empty()).block();
        assertThat(forbiddenRequest.getResponse().getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void rejectsExpiredJwtOnProtectedStatsRoute() throws Exception {
        String expiredJwt = signToken(UUID.randomUUID().toString(), "NA", Instant.now().minusSeconds(10));
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/api/v1/stats/" + UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredJwt)
                        .build()
        );
        filter.filter(exchange, ex -> Mono.empty()).block();
        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private static String signToken(String sub, String region, Instant exp) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(sub)
                .claim("region", region)
                .claim("roles", List.of("ROLE_PLAYER"))
                .issueTime(Date.from(Instant.now()))
                .expirationTime(Date.from(exp))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        jwt.sign(new RSASSASigner((RSAPrivateKey) keyPair.getPrivate()));
        return jwt.serialize();
    }
}
