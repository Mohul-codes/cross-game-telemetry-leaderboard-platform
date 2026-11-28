package com.telemetry.leaderboard.board;

import com.telemetry.proto.v1.BoardType;

public final class LeaderboardKeys {

    private LeaderboardKeys() {
    }

    public static String global(String gameId) {
        return "lb:" + gameId + ":global";
    }

    public static String region(String gameId, String region) {
        return "lb:" + gameId + ":region:" + region;
    }

    public static String season(String gameId, String seasonId) {
        return "lb:" + gameId + ":season:" + seasonId;
    }

    public static String processedEvent(String eventId) {
        return "processed:lb:" + eventId;
    }

    public static String resolve(String gameId, BoardType boardType, String scopeKey) {
        return switch (boardType) {
            case GLOBAL -> global(gameId);
            case REGION -> region(gameId, scopeKey);
            case SEASON -> season(gameId, scopeKey);
            default -> throw new IllegalArgumentException("Unsupported boardType: " + boardType);
        };
    }
}
