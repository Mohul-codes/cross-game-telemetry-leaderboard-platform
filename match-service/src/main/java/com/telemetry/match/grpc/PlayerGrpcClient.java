package com.telemetry.match.grpc;

import com.telemetry.match.error.UnknownPlayersException;
import com.telemetry.match.error.UpstreamUnavailableException;
import com.telemetry.proto.v1.PlayerServiceGrpc;
import com.telemetry.proto.v1.ValidatePlayersRequest;
import com.telemetry.proto.v1.ValidatePlayersResponse;
import io.grpc.StatusRuntimeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.grpc.client.GrpcChannelFactory;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
public class PlayerGrpcClient {

    private static final Logger log = LoggerFactory.getLogger(PlayerGrpcClient.class);

    private final PlayerServiceGrpc.PlayerServiceBlockingStub stub;
    private final long deadlineMs;

    @Autowired
    public PlayerGrpcClient(
            GrpcChannelFactory channelFactory,
            @Value("${telemetry.player-grpc.deadline-ms:1000}") long deadlineMs) {
        this(PlayerServiceGrpc.newBlockingStub(channelFactory.createChannel("player-service")), deadlineMs);
    }

    public PlayerGrpcClient(PlayerServiceGrpc.PlayerServiceBlockingStub stub, long deadlineMs) {
        this.stub = stub;
        this.deadlineMs = deadlineMs;
    }

    public void validatePlayersExist(Collection<UUID> playerIds) {
        ValidatePlayersRequest request = ValidatePlayersRequest.newBuilder()
                .addAllPlayerIds(playerIds.stream().map(UUID::toString).toList())
                .build();
        try {
            ValidatePlayersResponse response = stub
                    .withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)
                    .validatePlayers(request);
            if (!response.getAllValid()) {
                throw new UnknownPlayersException(response.getMissingIdsList());
            }
        } catch (StatusRuntimeException ex) {
            log.error("gRPC ValidatePlayers failed status={} description={}",
                    ex.getStatus().getCode(), ex.getStatus().getDescription(), ex);
            throw new UpstreamUnavailableException("player-service gRPC validation unavailable", 5, ex);
        }
    }
}
