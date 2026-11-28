package com.telemetry.player.grpc;

import com.telemetry.player.player.FriendshipRepository;
import com.telemetry.player.player.PlayerEntity;
import com.telemetry.player.player.PlayerRepository;
import com.telemetry.proto.v1.GetFriendIdsRequest;
import com.telemetry.proto.v1.GetFriendIdsResponse;
import com.telemetry.proto.v1.GetPlayerRequest;
import com.telemetry.proto.v1.GetPlayerResponse;
import com.telemetry.proto.v1.ValidatePlayersRequest;
import com.telemetry.proto.v1.ValidatePlayersResponse;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlayerGrpcServiceTest {

    @Mock
    private PlayerRepository playerRepository;

    @Mock
    private FriendshipRepository friendshipRepository;

    @InjectMocks
    private PlayerGrpcService grpcService;

    @Test
    void validatePlayersReturnsMissingIdsWhenAnyUnknown() {
        UUID validId = UUID.randomUUID();
        UUID missingId = UUID.randomUUID();
        when(playerRepository.findExistingIds(anyCollection())).thenReturn(List.of(validId));

        AtomicReference<ValidatePlayersResponse> responseRef = new AtomicReference<>();
        grpcService.validatePlayers(
                ValidatePlayersRequest.newBuilder()
                        .addPlayerIds(validId.toString())
                        .addPlayerIds(missingId.toString())
                        .build(),
                capturingObserver(responseRef)
        );

        assertThat(responseRef.get().getAllValid()).isFalse();
        assertThat(responseRef.get().getMissingIdsList()).containsExactly(missingId.toString());
    }

    @Test
    void getPlayerReturnsUsernameAndRegion() {
        UUID id = UUID.randomUUID();
        when(playerRepository.findById(id)).thenReturn(Optional.of(
                new PlayerEntity(id, "ace_player", "ace@example.com", "$2a$10$hash", "APAC", Instant.now())
        ));

        AtomicReference<GetPlayerResponse> responseRef = new AtomicReference<>();
        grpcService.getPlayer(GetPlayerRequest.newBuilder().setPlayerId(id.toString()).build(), capturingObserver(responseRef));

        assertThat(responseRef.get().getUsername()).isEqualTo("ace_player");
        assertThat(responseRef.get().getRegion()).isEqualTo("APAC");
    }

    @Test
    void getFriendIdsReturnsOnlyAcceptedFriends() {
        UUID playerId = UUID.randomUUID();
        UUID acceptedFriend = UUID.randomUUID();
        when(friendshipRepository.findAcceptedFriendIds(playerId)).thenReturn(List.of(acceptedFriend));

        AtomicReference<GetFriendIdsResponse> responseRef = new AtomicReference<>();
        grpcService.getFriendIds(GetFriendIdsRequest.newBuilder().setPlayerId(playerId.toString()).build(), capturingObserver(responseRef));

        assertThat(responseRef.get().getFriendIdsList()).containsExactly(acceptedFriend.toString());
    }

    private static <T> StreamObserver<T> capturingObserver(AtomicReference<T> ref) {
        return new StreamObserver<>() {
            @Override
            public void onNext(T value) {
                ref.set(value);
            }

            @Override
            public void onError(Throwable t) {
                throw new AssertionError("Unexpected gRPC error", t);
            }

            @Override
            public void onCompleted() {
            }
        };
    }
}
