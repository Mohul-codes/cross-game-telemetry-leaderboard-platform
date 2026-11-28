package com.telemetry.match.match;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface MatchRepository extends JpaRepository<MatchEntity, UUID> {

    @EntityGraph(attributePaths = "participants")
    Optional<MatchEntity> findByExternalMatchId(String externalMatchId);
}
