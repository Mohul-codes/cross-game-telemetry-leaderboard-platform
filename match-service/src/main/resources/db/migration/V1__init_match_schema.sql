CREATE TABLE matches (
    id                UUID         PRIMARY KEY,
    external_match_id VARCHAR(128) NOT NULL,
    game_id           VARCHAR(64)  NOT NULL,
    region            VARCHAR(10)  NOT NULL,
    season_id         VARCHAR(64)  NOT NULL,
    completed_at      TIMESTAMPTZ  NOT NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_matches_external_match_id UNIQUE (external_match_id),
    CONSTRAINT ck_matches_region            CHECK (region IN ('APAC', 'EU', 'NA'))
);

CREATE INDEX idx_matches_game_region_season
    ON matches (game_id, region, season_id, completed_at DESC);

CREATE TABLE match_participants (
    match_id    UUID    NOT NULL REFERENCES matches (id) ON DELETE CASCADE,
    player_id   UUID    NOT NULL,
    kills       INT     NOT NULL CHECK (kills >= 0),
    deaths      INT     NOT NULL CHECK (deaths >= 0),
    assists     INT     NOT NULL CHECK (assists >= 0),
    score_delta BIGINT  NOT NULL CHECK (score_delta >= -1000000 AND score_delta <= 1000000),
    won         BOOLEAN NOT NULL,
    PRIMARY KEY (match_id, player_id)
);

CREATE INDEX idx_match_participants_player
    ON match_participants (player_id, match_id);

CREATE TABLE match_outbox (
    id           BIGSERIAL    PRIMARY KEY,
    aggregate_id UUID         NOT NULL,
    topic        VARCHAR(128) NOT NULL,
    msg_key      VARCHAR(128) NOT NULL,
    payload      JSONB        NOT NULL,
    headers      JSONB        NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    published_at TIMESTAMPTZ  NULL
);

CREATE INDEX idx_match_outbox_unpublished
    ON match_outbox (id)
    WHERE published_at IS NULL;
