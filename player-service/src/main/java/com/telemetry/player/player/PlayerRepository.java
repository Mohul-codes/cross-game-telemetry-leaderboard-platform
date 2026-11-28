package com.telemetry.player.player;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PlayerRepository extends JpaRepository<PlayerEntity, UUID> {

    Optional<PlayerEntity> findByUsernameIgnoreCase(String username);

    Optional<PlayerEntity> findByEmailIgnoreCase(String email);

    boolean existsByUsernameIgnoreCase(String username);

    boolean existsByEmailIgnoreCase(String email);

    @Query("SELECT p.id FROM PlayerEntity p WHERE p.id IN :ids")
    List<UUID> findExistingIds(@Param("ids") Collection<UUID> ids);
}
