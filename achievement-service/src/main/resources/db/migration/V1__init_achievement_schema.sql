CREATE TABLE achievement_definitions (
    code        VARCHAR(64)  PRIMARY KEY,
    name        VARCHAR(100) NOT NULL,
    description TEXT         NOT NULL
);

INSERT INTO achievement_definitions (code, name, description) VALUES
    ('FIRST_BLOOD',         'First Blood',         'Record your very first kill in any supported game.'),
    ('CENTURION_100_KILLS', 'Centurion',           'Accumulate at least 100 total kills across all games.'),
    ('WIN_STREAK_5',        'Unstoppable',         'Achieve a 5-match consecutive win streak in event-time order.'),
    ('CROSS_GAME_VETERAN',  'Cross-Game Veteran',  'Complete matches across at least 3 distinct games.'),
    ('FLAWLESS_VICTORY',    'Flawless Victory',    'Win a match with 0 deaths and at least 1 kill.'),
    ('ASSIST_MASTER_50',    'Assist Master',       'Accumulate at least 50 total assists across all games.');

CREATE TABLE player_achievements (
    id               BIGSERIAL   PRIMARY KEY,
    player_id        UUID        NOT NULL,
    achievement_code VARCHAR(64) NOT NULL REFERENCES achievement_definitions (code),
    unlocked_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_player_achievement UNIQUE (player_id, achievement_code)
);

CREATE INDEX idx_player_achievements_player ON player_achievements (player_id, unlocked_at DESC);

CREATE TABLE player_progress (
    player_id          UUID        PRIMARY KEY,
    total_kills        BIGINT      NOT NULL DEFAULT 0 CHECK (total_kills >= 0),
    total_assists      BIGINT      NOT NULL DEFAULT 0 CHECK (total_assists >= 0),
    current_win_streak INT         NOT NULL DEFAULT 0 CHECK (current_win_streak >= 0),
    last_event_at      TIMESTAMPTZ NULL
);

CREATE TABLE player_games (
    player_id       UUID        NOT NULL,
    game_id         VARCHAR(64) NOT NULL,
    first_played_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (player_id, game_id)
);

CREATE TABLE processed_events (
    event_id     UUID        PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
