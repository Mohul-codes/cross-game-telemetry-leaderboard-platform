package com.telemetry.player.auth;

import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenServiceTest {

    @Test
    void issuesAndVerifiesRs256TokenWith15MinuteExpiry() {
        KeyPair keyPair = JwtTokenService.generateEphemeralKeyPair();
        Instant fixedNow = Instant.parse("2026-06-01T10:00:00Z");
        JwtProperties props = new JwtProperties("telemetry-player-service", 900L, null, null);
        JwtTokenService service = new JwtTokenService(props, keyPair, Clock.fixed(fixedNow, ZoneOffset.UTC));

        UUID playerId = UUID.randomUUID();
        String token = service.issueAccessToken(playerId, "NA", List.of("ROLE_PLAYER"));
        JwtTokenService.VerifiedClaims claims = service.verify(token);

        assertThat(claims.playerId()).isEqualTo(playerId);
        assertThat(claims.region()).isEqualTo("NA");
        assertThat(claims.roles()).containsExactly("ROLE_PLAYER");
    }

    @Test
    void rejectsExpiredToken() {
        KeyPair keyPair = JwtTokenService.generateEphemeralKeyPair();
        Instant issuedAt = Instant.parse("2026-06-01T10:00:00Z");
        JwtProperties props = new JwtProperties("telemetry-player-service", 900L, null, null);

        JwtTokenService issuer = new JwtTokenService(props, keyPair, Clock.fixed(issuedAt, ZoneOffset.UTC));
        String token = issuer.issueAccessToken(UUID.randomUUID(), "EU", List.of("ROLE_PLAYER"));

        JwtTokenService verifierAfterExpiry = new JwtTokenService(
                props, keyPair, Clock.fixed(issuedAt.plusSeconds(901), ZoneOffset.UTC));

        assertThatThrownBy(() -> verifierAfterExpiry.verify(token))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void rejectsTokenSignedByDifferentKey() {
        JwtProperties props = new JwtProperties("telemetry-player-service", 900L, null, null);
        JwtTokenService signer = new JwtTokenService(props, JwtTokenService.generateEphemeralKeyPair(), Clock.systemUTC());
        JwtTokenService otherVerifier = new JwtTokenService(props, JwtTokenService.generateEphemeralKeyPair(), Clock.systemUTC());

        String token = signer.issueAccessToken(UUID.randomUUID(), "APAC", List.of("ROLE_PLAYER"));

        assertThatThrownBy(() -> otherVerifier.verify(token))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid JWT signature");
    }
}
