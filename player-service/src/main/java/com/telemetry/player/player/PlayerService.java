package com.telemetry.player.player;

import com.telemetry.player.error.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class PlayerService {

    private static final Logger log = LoggerFactory.getLogger(PlayerService.class);

    private final PlayerRepository playerRepository;
    private final FriendshipRepository friendshipRepository;

    public PlayerService(PlayerRepository playerRepository, FriendshipRepository friendshipRepository) {
        this.playerRepository = playerRepository;
        this.friendshipRepository = friendshipRepository;
    }

    @Transactional(readOnly = true)
    public PlayerResponse getPlayer(UUID playerId) {
        PlayerEntity entity = playerRepository.findById(playerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Player Not Found", "Player " + playerId + " does not exist"));
        return PlayerResponse.from(entity);
    }

    @Transactional
    public FriendshipResponse sendFriendRequest(UUID requesterId, UUID friendId) {
        if (requesterId.equals(friendId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid Friendship", "Cannot send a friend request to yourself");
        }
        ensurePlayerExists(requesterId);
        ensurePlayerExists(friendId);

        FriendshipId forwardId = new FriendshipId(requesterId, friendId);
        FriendshipId reverseId = new FriendshipId(friendId, requesterId);

        if (friendshipRepository.existsById(forwardId) || friendshipRepository.existsById(reverseId)) {
            throw new ApiException(HttpStatus.CONFLICT, "Friendship Exists", "Friendship or request already exists between these players");
        }

        FriendshipEntity saved = friendshipRepository.save(
                new FriendshipEntity(forwardId, FriendshipStatus.PENDING, Instant.now())
        );
        log.info("Friend request created requesterId={} friendId={}", requesterId, friendId);
        return FriendshipResponse.from(saved);
    }

    @Transactional
    public FriendshipResponse acceptFriendRequest(UUID acceptingPlayerId, UUID requesterId) {
        FriendshipId pendingId = new FriendshipId(requesterId, acceptingPlayerId);
        FriendshipEntity entity = friendshipRepository.findById(pendingId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Friend Request Not Found",
                        "No pending friend request from " + requesterId));

        if (entity.getStatus() == FriendshipStatus.ACCEPTED) {
            return FriendshipResponse.from(entity);
        }

        entity.accept();
        FriendshipEntity saved = friendshipRepository.save(entity);
        log.info("Friend request accepted requesterId={} accepterId={}", requesterId, acceptingPlayerId);
        return FriendshipResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<PlayerResponse> getAcceptedFriends(UUID playerId) {
        ensurePlayerExists(playerId);
        List<UUID> friendIds = friendshipRepository.findAcceptedFriendIds(playerId);
        if (friendIds.isEmpty()) {
            return List.of();
        }
        return playerRepository.findAllById(friendIds).stream()
                .map(PlayerResponse::from)
                .toList();
    }

    private void ensurePlayerExists(UUID playerId) {
        if (!playerRepository.existsById(playerId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Player Not Found", "Player " + playerId + " does not exist");
        }
    }
}
