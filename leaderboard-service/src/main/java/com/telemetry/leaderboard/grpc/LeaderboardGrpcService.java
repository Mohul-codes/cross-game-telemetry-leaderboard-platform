package com.telemetry.leaderboard.grpc;

import com.telemetry.leaderboard.board.LeaderboardEntryDto;
import com.telemetry.leaderboard.board.LeaderboardKeys;
import com.telemetry.leaderboard.board.LeaderboardService;
import com.telemetry.leaderboard.board.PlayerRankResponse;
import com.telemetry.proto.v1.GetPlayerRankRequest;
import com.telemetry.proto.v1.GetPlayerRankResponse;
import com.telemetry.proto.v1.GetTopPlayersRequest;
import com.telemetry.proto.v1.GetTopPlayersResponse;
import com.telemetry.proto.v1.LeaderboardEntry;
import com.telemetry.proto.v1.LeaderboardServiceGrpc;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class LeaderboardGrpcService extends LeaderboardServiceGrpc.LeaderboardServiceImplBase {

    private final LeaderboardService leaderboardService;

    public LeaderboardGrpcService(LeaderboardService leaderboardService) {
        this.leaderboardService = leaderboardService;
    }

    @Override
    public void getPlayerRank(GetPlayerRankRequest request, StreamObserver<GetPlayerRankResponse> responseObserver) {
        try {
            String key = LeaderboardKeys.resolve(request.getGameId(), request.getBoardType(), request.getScopeKey());
            int radius = request.getNeighbours() > 0 ? request.getNeighbours() : LeaderboardService.DEFAULT_NEIGHBOURS;
            PlayerRankResponse rank = leaderboardService.getPlayerRank(
                    request.getGameId(),
                    request.getBoardType().name(),
                    request.getScopeKey(),
                    key,
                    request.getPlayerId(),
                    radius
            );

            GetPlayerRankResponse.Builder builder = GetPlayerRankResponse.newBuilder()
                    .setRank(rank.rank())
                    .setPoints(rank.points())
                    .setTotalPlayers(rank.totalPlayers());

            for (LeaderboardEntryDto n : rank.neighbours()) {
                builder.addNeighbours(LeaderboardEntry.newBuilder()
                        .setRank(n.rank())
                        .setPlayerId(n.playerId())
                        .setPoints(n.points())
                        .build());
            }

            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (IllegalArgumentException ex) {
            responseObserver.onError(Status.INVALID_ARGUMENT.withDescription(ex.getMessage()).asRuntimeException());
        } catch (ResponseStatusException ex) {
            responseObserver.onError(Status.NOT_FOUND.withDescription(ex.getReason()).asRuntimeException());
        }
    }

    @Override
    public void getTopPlayers(GetTopPlayersRequest request, StreamObserver<GetTopPlayersResponse> responseObserver) {
        try {
            String key = LeaderboardKeys.resolve(request.getGameId(), request.getBoardType(), request.getScopeKey());
            List<LeaderboardEntryDto> top = leaderboardService.getTop(key, request.getBoardType().name(), request.getLimit());

            GetTopPlayersResponse.Builder builder = GetTopPlayersResponse.newBuilder();
            for (LeaderboardEntryDto entry : top) {
                builder.addEntries(LeaderboardEntry.newBuilder()
                        .setRank(entry.rank())
                        .setPlayerId(entry.playerId())
                        .setPoints(entry.points())
                        .build());
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (IllegalArgumentException ex) {
            responseObserver.onError(Status.INVALID_ARGUMENT.withDescription(ex.getMessage()).asRuntimeException());
        }
    }
}
