package com.telemetry.player.grpc;

import com.telemetry.player.player.FriendshipRepository;
import com.telemetry.player.player.PlayerEntity;
import com.telemetry.player.player.PlayerRepository;
import com.telemetry.proto.v1.GetFriendIdsRequest;
import com.telemetry.proto.v1.GetFriendIdsResponse;
import com.telemetry.proto.v1.GetPlayerRequest;
import com.telemetry.proto.v1.GetPlayerResponse;
import com.telemetry.proto.v1.PlayerServiceGrpc;
import com.telemetry.proto.v1.ValidatePlayersRequest;
import com.telemetry.proto.v1.ValidatePlayersResponse;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class PlayerGrpcService extends PlayerServiceGrpc.PlayerServiceImplBase {

    private static final Logger log = LoggerFactory.getLogger(PlayerGrpcService.class);

    private final PlayerRepository playerRepository;
    private final FriendshipRepository friendshipRepository;

    public PlayerGrpcService(PlayerRepository playerRepository, FriendshipRepository friendshipRepository) {
        this.playerRepository = playerRepository;
        this.friendshipRepository = friendshipRepository;
    }

    @Override
    public void getPlayer(GetPlayerRequest request, StreamObserver<GetPlayerResponse> responseObserver) {
        UUID playerId;
        try {
            playerId = UUID.fromString(request.getPlayerId());
        } catch (IllegalArgumentException ex) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription("Invalid UUID format: " + request.getPlayerId())
                    .asRuntimeException());
            return;
        }

        PlayerEntity entity = playerRepository.findById(playerId).orElse(null);
        if (entity == null) {
            responseObserver.onError(Status.NOT_FOUND
                    .withDescription("Player not found: " + playerId)
                    .asRuntimeException());
            return;
        }

        responseObserver.onNext(GetPlayerResponse.newBuilder()
                .setPlayerId(entity.getId().toString())
                .setUsername(entity.getUsername())
                .setRegion(entity.getRegion())
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void validatePlayers(ValidatePlayersRequest request, StreamObserver<ValidatePlayersResponse> responseObserver) {
        List<String> rawIds = request.getPlayerIdsList();
        if (rawIds.isEmpty()) {
            responseObserver.onNext(ValidatePlayersResponse.newBuilder().setAllValid(true).build());
            responseObserver.onCompleted();
            return;
        }

        List<UUID> validUuids = new ArrayList<>();
        List<String> missingIds = new ArrayList<>();
        for (String raw : rawIds) {
            try {
                validUuids.add(UUID.fromString(raw));
            } catch (IllegalArgumentException ex) {
                missingIds.add(raw);
            }
        }

        Set<UUID> existingIds = validUuids.isEmpty()
                ? Set.of()
                : new HashSet<>(playerRepository.findExistingIds(validUuids));

        for (UUID uuid : validUuids) {
            if (!existingIds.contains(uuid)) {
                missingIds.add(uuid.toString());
            }
        }

        boolean allValid = missingIds.isEmpty();
        log.debug("ValidatePlayers count={} allValid={} missingCount={}", rawIds.size(), allValid, missingIds.size());
        responseObserver.onNext(ValidatePlayersResponse.newBuilder()
                .setAllValid(allValid)
                .addAllMissingIds(missingIds)
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void getFriendIds(GetFriendIdsRequest request, StreamObserver<GetFriendIdsResponse> responseObserver) {
        UUID playerId;
        try {
            playerId = UUID.fromString(request.getPlayerId());
        } catch (IllegalArgumentException ex) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription("Invalid UUID format: " + request.getPlayerId())
                    .asRuntimeException());
            return;
        }

        List<String> friendIds = friendshipRepository.findAcceptedFriendIds(playerId).stream()
                .map(UUID::toString)
                .toList();

        responseObserver.onNext(GetFriendIdsResponse.newBuilder()
                .addAllFriendIds(friendIds)
                .build());
        responseObserver.onCompleted();
    }
}
