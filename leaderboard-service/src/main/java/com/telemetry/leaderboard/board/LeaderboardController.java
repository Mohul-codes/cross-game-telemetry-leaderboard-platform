package com.telemetry.leaderboard.board;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/leaderboards")
public class LeaderboardController {

    private final LeaderboardService leaderboardService;

    public LeaderboardController(LeaderboardService leaderboardService) {
        this.leaderboardService = leaderboardService;
    }

    @GetMapping("/{gameId}/global")
    public List<LeaderboardEntryDto> getGlobal(
            @PathVariable String gameId,
            @RequestParam(name = "top", defaultValue = "50") int top) {
        return leaderboardService.getTop(LeaderboardKeys.global(gameId), "GLOBAL", top);
    }

    @GetMapping("/{gameId}/region/{region}")
    public List<LeaderboardEntryDto> getRegion(
            @PathVariable String gameId,
            @PathVariable String region,
            @RequestParam(name = "top", defaultValue = "50") int top) {
        return leaderboardService.getTop(LeaderboardKeys.region(gameId, region), "REGION", top);
    }

    @GetMapping("/{gameId}/season/{seasonId}")
    public List<LeaderboardEntryDto> getSeason(
            @PathVariable String gameId,
            @PathVariable String seasonId,
            @RequestParam(name = "top", defaultValue = "50") int top) {
        return leaderboardService.getTop(LeaderboardKeys.season(gameId, seasonId), "SEASON", top);
    }

    @GetMapping("/{gameId}/rank/{playerId}")
    public PlayerRankResponse getPlayerRank(
            @PathVariable String gameId,
            @PathVariable UUID playerId) {
        return leaderboardService.getPlayerRank(
                gameId, "GLOBAL", "global", LeaderboardKeys.global(gameId),
                playerId.toString(), LeaderboardService.DEFAULT_NEIGHBOURS
        );
    }

    @GetMapping("/{gameId}/friends/{playerId}")
    public List<LeaderboardEntryDto> getFriends(
            @PathVariable String gameId,
            @PathVariable UUID playerId) {
        return leaderboardService.getFriendsLeaderboard(gameId, playerId);
    }
}
