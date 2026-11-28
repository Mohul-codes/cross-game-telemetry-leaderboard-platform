CREATE TABLE player_game_stats (
    player_id      UUID        NOT NULL,
    game_id        VARCHAR(64) NOT NULL,
    kills          BIGINT      NOT NULL DEFAULT 0 CHECK (kills >= 0),
    deaths         BIGINT      NOT NULL DEFAULT 0 CHECK (deaths >= 0),
    assists        BIGINT      NOT NULL DEFAULT 0 CHECK (assists >= 0),
    matches_played BIGINT      NOT NULL DEFAULT 0 CHECK (matches_played >= 0),
    wins           BIGINT      NOT NULL DEFAULT 0 CHECK (wins >= 0 AND wins <= matches_played),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (player_id, game_id)
);

CREATE INDEX idx_player_game_stats_game ON player_game_stats (game_id);

CREATE TABLE processed_events (
    event_id     UUID        PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
