package com.telemetry.player.auth;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.text.ParseException;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * Signs and verifies RS256 player access tokens with a 15-minute expiration.
 * Loads PKCS#8 private and X.509 public PEM files from environment-configured paths.
 */
@Service
public class JwtTokenService {

    private static final Logger log = LoggerFactory.getLogger(JwtTokenService.class);

    private final JwtProperties properties;
    private final RSAPrivateKey privateKey;
    private final RSAPublicKey publicKey;
    private final Clock clock;

    @Autowired
    public JwtTokenService(JwtProperties properties) {
        this(properties, loadKeyPair(properties), Clock.systemUTC());
    }

    public JwtTokenService(JwtProperties properties, KeyPair keyPair, Clock clock) {
        this.properties = properties;
        this.privateKey = (RSAPrivateKey) keyPair.getPrivate();
        this.publicKey = (RSAPublicKey) keyPair.getPublic();
        this.clock = clock;
    }

    public String issueAccessToken(UUID playerId, String region, List<String> roles) {
        Instant now = clock.instant();
        Instant expiresAt = now.plusSeconds(properties.expirationSeconds());

        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(properties.issuer())
                .subject(playerId.toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(expiresAt))
                .claim("region", region)
                .claim("roles", roles)
                .build();

        SignedJWT signedJWT = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        try {
            signedJWT.sign(new RSASSASigner(privateKey));
            return signedJWT.serialize();
        } catch (JOSEException ex) {
            throw new IllegalStateException("Failed to sign RS256 access token", ex);
        }
    }

    public VerifiedClaims verify(String token) {
        try {
            SignedJWT jwt = SignedJWT.parse(token);
            if (!JWSAlgorithm.RS256.equals(jwt.getHeader().getAlgorithm())) {
                throw new IllegalArgumentException("Unsupported JWT algorithm");
            }
            if (!jwt.verify(new RSASSAVerifier(publicKey))) {
                throw new IllegalArgumentException("Invalid JWT signature");
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            Date exp = claims.getExpirationTime();
            if (exp == null || exp.toInstant().isBefore(clock.instant())) {
                throw new IllegalArgumentException("JWT has expired");
            }
            return new VerifiedClaims(
                    UUID.fromString(claims.getSubject()),
                    claims.getStringClaim("region"),
                    claims.getStringListClaim("roles")
            );
        } catch (ParseException | JOSEException ex) {
            throw new IllegalArgumentException("Malformed or unverifiable JWT", ex);
        }
    }

    public long expirationSeconds() {
        return properties.expirationSeconds();
    }

    public RSAPublicKey publicKey() {
        return publicKey;
    }

    public record VerifiedClaims(UUID playerId, String region, List<String> roles) {
    }

    private static KeyPair loadKeyPair(JwtProperties properties) {
        Path privatePath = properties.privateKeyPath() != null ? Path.of(properties.privateKeyPath()) : null;
        Path publicPath = properties.publicKeyPath() != null ? Path.of(properties.publicKeyPath()) : null;

        if (privatePath != null && Files.isRegularFile(privatePath)
                && publicPath != null && Files.isRegularFile(publicPath)) {
            try {
                RSAPrivateKey priv = readPrivateKey(privatePath);
                RSAPublicKey pub = readPublicKey(publicPath);
                log.info("Loaded RS256 JWT keypair from configured paths");
                return new KeyPair(pub, priv);
            } catch (IOException | NoSuchAlgorithmException | InvalidKeySpecException ex) {
                throw new IllegalStateException("Failed to load RSA keypair from configured PEM paths", ex);
            }
        }
        log.warn("RSA PEM files not found at configured paths; generating ephemeral in-memory RSA-2048 keypair");
        return generateEphemeralKeyPair();
    }

    public static KeyPair generateEphemeralKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("RSA KeyPairGenerator unavailable", ex);
        }
    }

    private static RSAPrivateKey readPrivateKey(Path path)
            throws IOException, NoSuchAlgorithmException, InvalidKeySpecException {
        String pem = Files.readString(path)
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s+", "");
        byte[] decoded = Base64.getDecoder().decode(pem);
        return (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(decoded));
    }

    private static RSAPublicKey readPublicKey(Path path)
            throws IOException, NoSuchAlgorithmException, InvalidKeySpecException {
        String pem = Files.readString(path)
                .replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replaceAll("\\s+", "");
        byte[] decoded = Base64.getDecoder().decode(pem);
        return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(decoded));
    }
}
