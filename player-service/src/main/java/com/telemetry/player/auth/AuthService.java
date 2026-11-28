package com.telemetry.player.auth;

import com.telemetry.player.error.ApiException;
import com.telemetry.player.player.PlayerEntity;
import com.telemetry.player.player.PlayerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final List<String> DEFAULT_ROLES = List.of("ROLE_PLAYER");

    private final PlayerRepository playerRepository;
    private final JwtTokenService jwtTokenService;
    private final PasswordEncoder passwordEncoder;

    @Autowired
    public AuthService(PlayerRepository playerRepository, JwtTokenService jwtTokenService) {
        this(playerRepository, jwtTokenService, new BCryptPasswordEncoder());
    }

    public AuthService(PlayerRepository playerRepository, JwtTokenService jwtTokenService, PasswordEncoder passwordEncoder) {
        this.playerRepository = playerRepository;
        this.jwtTokenService = jwtTokenService;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (playerRepository.existsByUsernameIgnoreCase(request.username())) {
            throw new ApiException(HttpStatus.CONFLICT, "Username Unavailable", "Username is already registered");
        }
        if (playerRepository.existsByEmailIgnoreCase(request.email())) {
            throw new ApiException(HttpStatus.CONFLICT, "Email Unavailable", "Email is already registered");
        }

        UUID playerId = UUID.randomUUID();
        String passwordHash = passwordEncoder.encode(request.password());
        PlayerEntity entity = new PlayerEntity(
                playerId,
                request.username().trim(),
                request.email().trim().toLowerCase(),
                passwordHash,
                request.region(),
                Instant.now()
        );
        playerRepository.save(entity);
        log.info("Registered playerId={} region={}", playerId, entity.getRegion());

        String token = jwtTokenService.issueAccessToken(playerId, entity.getRegion(), DEFAULT_ROLES);
        return new AuthResponse(
                playerId,
                entity.getUsername(),
                entity.getEmail(),
                entity.getRegion(),
                token,
                "Bearer",
                jwtTokenService.expirationSeconds()
        );
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        String identifier = request.usernameOrEmail().trim();
        PlayerEntity entity = playerRepository.findByUsernameIgnoreCase(identifier)
                .or(() -> playerRepository.findByEmailIgnoreCase(identifier))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Invalid Credentials", "Invalid username/email or password"));

        if (!passwordEncoder.matches(request.password(), entity.getPasswordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid Credentials", "Invalid username/email or password");
        }

        String token = jwtTokenService.issueAccessToken(entity.getId(), entity.getRegion(), DEFAULT_ROLES);
        log.info("Authenticated playerId={}", entity.getId());
        return new AuthResponse(
                entity.getId(),
                entity.getUsername(),
                entity.getEmail(),
                entity.getRegion(),
                token,
                "Bearer",
                jwtTokenService.expirationSeconds()
        );
    }
}
