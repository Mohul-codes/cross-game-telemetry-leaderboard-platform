package com.telemetry.gateway.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.X509EncodedKeySpec;
import java.text.ParseException;
import java.time.Clock;
import java.util.Base64;
import java.util.Date;
import java.util.Optional;

@Component
public class GatewayJwtVerifier {

    private static final Logger log = LoggerFactory.getLogger(GatewayJwtVerifier.class);

    private final RSAPublicKey publicKey;
    private final Clock clock;

    @Autowired
    public GatewayJwtVerifier(GatewaySecurityProperties properties) {
        this(loadPublicKey(properties.jwtPublicKeyPath()), Clock.systemUTC());
    }

    public GatewayJwtVerifier(RSAPublicKey publicKey, Clock clock) {
        this.publicKey = publicKey;
        this.clock = clock;
    }

    public Optional<AuthenticatedPlayer> verify(String token) {
        if (publicKey == null || token == null || token.isBlank()) {
            return Optional.empty();
        }
        try {
            SignedJWT jwt = SignedJWT.parse(token);
            if (!JWSAlgorithm.RS256.equals(jwt.getHeader().getAlgorithm())) {
                return Optional.empty();
            }
            if (!jwt.verify(new RSASSAVerifier(publicKey))) {
                return Optional.empty();
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            Date expiration = claims.getExpirationTime();
            if (expiration == null || expiration.toInstant().isBefore(clock.instant())) {
                return Optional.empty();
            }
            String sub = claims.getSubject();
            String region = claims.getStringClaim("region");
            if (sub == null || sub.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(new AuthenticatedPlayer(sub, region == null ? "" : region));
        } catch (ParseException | JOSEException ex) {
            return Optional.empty();
        }
    }

    public record AuthenticatedPlayer(String playerId, String region) {
    }

    private static RSAPublicKey loadPublicKey(String pathStr) {
        if (pathStr == null || pathStr.isBlank()) {
            log.warn("No JWT public key path configured; JWT authentication will fail closed");
            return null;
        }
        Path path = Path.of(pathStr);
        if (!Files.isRegularFile(path)) {
            log.warn("JWT public key file not found at {}; JWT authentication will fail closed until provisioned", path);
            return null;
        }
        try {
            String pem = Files.readString(path)
                    .replace("-----BEGIN PUBLIC KEY-----", "")
                    .replace("-----END PUBLIC KEY-----", "")
                    .replaceAll("\\s+", "");
            byte[] decoded = Base64.getDecoder().decode(pem);
            return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(decoded));
        } catch (IOException | NoSuchAlgorithmException | InvalidKeySpecException ex) {
            throw new IllegalStateException("Failed to load RSA public key from " + path, ex);
        }
    }
}
