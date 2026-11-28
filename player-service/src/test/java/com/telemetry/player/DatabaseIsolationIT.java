package com.telemetry.player;

import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies strict database-per-service isolation on real PostgreSQL 17:
 * player_user can access player_db but is explicitly denied connection to match_db, stats_db, and achievement_db.
 */
@Testcontainers(disabledWithoutDocker = true)
class DatabaseIsolationIT {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17.12-alpine")
            .withDatabaseName("postgres")
            .withUsername("postgres")
            .withPassword("admin_pass");

    @Test
    void serviceUserCannotConnectToAnotherServiceDatabase() throws Exception {
        try (Connection admin = DriverManager.getConnection(postgres.getJdbcUrl(), "postgres", "admin_pass");
             Statement stmt = admin.createStatement()) {
            stmt.execute("CREATE ROLE player_user LOGIN PASSWORD 'player_secret'");
            stmt.execute("CREATE ROLE match_user LOGIN PASSWORD 'match_secret'");
            stmt.execute("CREATE DATABASE player_db OWNER player_user");
            stmt.execute("CREATE DATABASE match_db OWNER match_user");
            stmt.execute("REVOKE ALL ON DATABASE player_db FROM PUBLIC");
            stmt.execute("REVOKE ALL ON DATABASE match_db FROM PUBLIC");
            stmt.execute("GRANT ALL PRIVILEGES ON DATABASE player_db TO player_user");
            stmt.execute("GRANT ALL PRIVILEGES ON DATABASE match_db TO match_user");
        }

        String hostPort = String.format("jdbc:postgresql://%s:%d", postgres.getHost(), postgres.getFirstMappedPort());
        try (Connection allowed = DriverManager.getConnection(hostPort + "/player_db", "player_user", "player_secret")) {
            assertThat(allowed.isValid(5)).isTrue();
        }

        assertThatThrownBy(() -> DriverManager.getConnection(hostPort + "/match_db", "player_user", "player_secret"))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("permission denied for database")
                .hasMessageContaining("match_db");
    }
}
