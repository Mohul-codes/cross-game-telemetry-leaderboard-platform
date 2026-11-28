package com.telemetry.leaderboard.grpc;

import com.telemetry.proto.v1.GetFriendIdsRequest;
import com.telemetry.proto.v1.GetFriendIdsResponse;
import com.telemetry.proto.v1.PlayerServiceGrpc;
import io.grpc.StatusRuntimeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.grpc.client.GrpcChannelFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
public class PlayerFriendGrpcClient {

    private static final Logger log = LoggerFactory.getLogger(PlayerFriendGrpcClient.class);

    private final PlayerServiceGrpc.PlayerServiceBlockingStub stub;
    private final long deadlineMs;

    @Autowired
    public PlayerFriendGrpcClient(
            GrpcChannelFactory channelFactory,
            @Value("${telemetry.leaderboard.player-grpc-deadline-ms:500}") long deadlineMs) {
        this(PlayerServiceGrpc.newBlockingStub(channelFactory.createChannel("player-service")), deadlineMs);
    }

    public PlayerFriendGrpcClient(PlayerServiceGrpc.PlayerServiceBlockingStub stub, long deadlineMs) {
        this.stub = stub;
        this.deadlineMs = deadlineMs;
    }

    public List<String> getAcceptedFriendIds(UUID playerId) {
        try {
            GetFriendIdsResponse response = stub
                    .withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS)
                    .getFriendIds(GetFriendIdsRequest.newBuilder().setPlayerId(playerId.toString()).build());
            return response.getFriendIdsList();
        } catch (StatusRuntimeException ex) {
            log.error("gRPC GetFriendIds failed for playerId={} status={}", playerId, ex.getStatus().getCode(), ex);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Player friendship service unavailable", ex);
        }
    }
}
