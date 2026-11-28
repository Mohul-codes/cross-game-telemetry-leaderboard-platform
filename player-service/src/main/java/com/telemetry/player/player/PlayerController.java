package com.telemetry.player.player;

import com.telemetry.events.TelemetryConstants;
import com.telemetry.player.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/players")
public class PlayerController {

    private final PlayerService playerService;

    public PlayerController(PlayerService playerService) {
        this.playerService = playerService;
    }

    @GetMapping("/me")
    public PlayerResponse me(@RequestHeader(name = TelemetryConstants.HEADER_PLAYER_ID, required = false) String playerIdHeader) {
        return playerService.getPlayer(parseRequiredPlayerId(playerIdHeader));
    }

    @GetMapping("/{id}")
    public PlayerResponse getById(@PathVariable UUID id) {
        return playerService.getPlayer(id);
    }

    @PostMapping("/me/friends/{friendId}")
    @ResponseStatus(HttpStatus.CREATED)
    public FriendshipResponse sendFriendRequest(
            @RequestHeader(name = TelemetryConstants.HEADER_PLAYER_ID, required = false) String playerIdHeader,
            @PathVariable UUID friendId) {
        return playerService.sendFriendRequest(parseRequiredPlayerId(playerIdHeader), friendId);
    }

    @PostMapping("/me/friends/{friendId}/accept")
    public FriendshipResponse acceptFriendRequest(
            @RequestHeader(name = TelemetryConstants.HEADER_PLAYER_ID, required = false) String playerIdHeader,
            @PathVariable UUID friendId) {
        return playerService.acceptFriendRequest(parseRequiredPlayerId(playerIdHeader), friendId);
    }

    @GetMapping("/me/friends")
    public List<PlayerResponse> getFriends(
            @RequestHeader(name = TelemetryConstants.HEADER_PLAYER_ID, required = false) String playerIdHeader) {
        return playerService.getAcceptedFriends(parseRequiredPlayerId(playerIdHeader));
    }

    private UUID parseRequiredPlayerId(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Missing Player Context", "Authenticated player header is required");
        }
        try {
            return UUID.fromString(headerValue.trim());
        } catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid Player ID", "Authenticated player header is not a valid UUID");
        }
    }
}
