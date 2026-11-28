package com.telemetry.player;

import com.telemetry.player.auth.AuthResponse;
import com.telemetry.player.auth.AuthService;
import com.telemetry.player.auth.LoginRequest;
import com.telemetry.player.auth.RegisterRequest;
import com.telemetry.player.grpc.PlayerGrpcService;
import com.telemetry.player.player.PlayerService;
import com.telemetry.proto.v1.GetFriendIdsRequest;
import com.telemetry.proto.v1.GetFriendIdsResponse;
import com.telemetry.proto.v1.ValidatePlayersRequest;
import com.telemetry.proto.v1.ValidatePlayersResponse;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@ActiveProfiles("test")
class PlayerServiceIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17.12-alpine")
            .withDatabaseName("player_db")
            .withUsername("player_user")
            .withPassword("test_player_pass");

    @Autowired
    private AuthService authService;

    @Autowired
    private PlayerService playerService;

    @Autowired
    private PlayerGrpcService playerGrpcService;

    @Test
    void registersAuthenticatesAcceptsFriendshipAndValidatesViaGrpc() {
        AuthResponse alice = authService.register(new RegisterRequest("alice_it", "alice@it.local", "Password123!", "NA"));
        AuthResponse bob = authService.register(new RegisterRequest("bob_it", "bob@it.local", "Password123!", "EU"));
        AuthResponse pendingOnly = authService.register(new RegisterRequest("charlie_it", "charlie@it.local", "Password123!", "APAC"));

        AuthResponse loggedIn = authService.login(new LoginRequest("alice_it", "Password123!"));
        assertThat(loggedIn.accessToken()).isNotBlank();
        assertThat(loggedIn.playerId()).isEqualTo(alice.playerId());

        playerService.sendFriendRequest(alice.playerId(), bob.playerId());
        playerService.acceptFriendRequest(bob.playerId(), alice.playerId());
        playerService.sendFriendRequest(alice.playerId(), pendingOnly.playerId());

        AtomicReference<GetFriendIdsResponse> friendsRef = new AtomicReference<>();
        playerGrpcService.getFriendIds(
                GetFriendIdsRequest.newBuilder().setPlayerId(alice.playerId().toString()).build(),
                observer(friendsRef)
        );
        // Only ACCEPTED friendships are returned
        assertThat(friendsRef.get().getFriendIdsList()).containsExactly(bob.playerId().toString());

        UUID unknown = UUID.randomUUID();
        AtomicReference<ValidatePlayersResponse> validRef = new AtomicReference<>();
        playerGrpcService.validatePlayers(
                ValidatePlayersRequest.newBuilder()
                        .addPlayerIds(alice.playerId().toString())
                        .addPlayerIds(unknown.toString())
                        .build(),
                observer(validRef)
        );
        assertThat(validRef.get().getAllValid()).isFalse();
        assertThat(validRef.get().getMissingIdsList()).containsExactly(unknown.toString());
    }

    private static <T> StreamObserver<T> observer(AtomicReference<T> ref) {
        return new StreamObserver<>() {
            @Override
            public void onNext(T value) {
                ref.set(value);
            }

            @Override
            public void onError(Throwable t) {
                throw new AssertionError(t);
            }

            @Override
            public void onCompleted() {
            }
        };
    }
}
