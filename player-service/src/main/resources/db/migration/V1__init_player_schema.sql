CREATE TABLE players (
    id            UUID         PRIMARY KEY,
    username      VARCHAR(50)  NOT NULL,
    email         VARCHAR(255) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    region        VARCHAR(10)  NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_players_username UNIQUE (username),
    CONSTRAINT uq_players_email    UNIQUE (email),
    CONSTRAINT ck_players_region   CHECK (region IN ('APAC', 'EU', 'NA'))
);

CREATE INDEX idx_players_region ON players (region);

CREATE TABLE friendships (
    player_id  UUID        NOT NULL REFERENCES players (id) ON DELETE CASCADE,
    friend_id  UUID        NOT NULL REFERENCES players (id) ON DELETE CASCADE,
    status     VARCHAR(16) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (player_id, friend_id),
    CONSTRAINT ck_friendships_status    CHECK (status IN ('PENDING', 'ACCEPTED')),
    CONSTRAINT ck_friendships_not_self  CHECK (player_id <> friend_id)
);

CREATE INDEX idx_friendships_player_status ON friendships (player_id, status);
CREATE INDEX idx_friendships_friend_status ON friendships (friend_id, status);
