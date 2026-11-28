package com.telemetry.player.player;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface FriendshipRepository extends JpaRepository<FriendshipEntity, FriendshipId> {

    @Query("""
            SELECT CASE WHEN f.id.playerId = :playerId THEN f.id.friendId ELSE f.id.playerId END
            FROM FriendshipEntity f
            WHERE (f.id.playerId = :playerId OR f.id.friendId = :playerId)
              AND f.status = com.telemetry.player.player.FriendshipStatus.ACCEPTED
            """)
    List<UUID> findAcceptedFriendIds(@Param("playerId") UUID playerId);
}
