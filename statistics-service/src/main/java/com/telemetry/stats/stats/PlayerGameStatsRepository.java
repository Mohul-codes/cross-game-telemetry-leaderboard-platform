package com.telemetry.stats.stats;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PlayerGameStatsRepository extends JpaRepository<PlayerGameStatsEntity, PlayerGameStatsId> {

    List<PlayerGameStatsEntity> findByIdPlayerIdOrderByIdGameIdAsc(UUID playerId);

    Optional<PlayerGameStatsEntity> findByIdPlayerIdAndIdGameId(UUID playerId, String gameId);
}
