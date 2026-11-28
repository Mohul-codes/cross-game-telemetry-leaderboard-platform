-- =============================================================================
-- Tooling-Only Load Test Seed: 10,000 Deterministic Players in player_db
-- Uses PostgreSQL generate_series + one precomputed BCrypt hash for 'LoadTestPass123!'
-- NEVER include in Flyway production migrations.
-- =============================================================================

INSERT INTO players (id, username, email, password_hash, region, created_at)
SELECT
    ('00000000-0000-4000-8000-' || lpad(to_hex(gs), 12, '0'))::uuid AS id,
    'lt_player_' || lpad(gs::text, 5, '0')                           AS username,
    'lt_player_' || lpad(gs::text, 5, '0') || '@loadtest.local'      AS email,
    -- Precomputed BCrypt ($2a$10$) hash of 'LoadTestPass123!'
    '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy'   AS password_hash,
    (ARRAY['APAC', 'EU', 'NA'])[1 + (gs % 3)]                        AS region,
    NOW() - ((10000 - gs) || ' seconds')::interval                   AS created_at
FROM generate_series(1, 10000) AS gs
ON CONFLICT (id) DO NOTHING;
