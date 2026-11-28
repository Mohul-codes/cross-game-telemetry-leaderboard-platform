#!/usr/bin/env bash
set -euo pipefail

# Creates four isolated databases and dedicated least-privilege users.
# Passwords are read from environment variables supplied at container startup.

psql -v ON_ERROR_STOP=1 --username "${POSTGRES_USER}" --dbname "${POSTGRES_DB}" <<-EOSQL
    CREATE ROLE player_user LOGIN PASSWORD '${PLAYER_DB_PASSWORD}';
    CREATE ROLE match_user LOGIN PASSWORD '${MATCH_DB_PASSWORD}';
    CREATE ROLE stats_user LOGIN PASSWORD '${STATS_DB_PASSWORD}';
    CREATE ROLE achievement_user LOGIN PASSWORD '${ACHIEVEMENT_DB_PASSWORD}';

    CREATE DATABASE player_db OWNER player_user;
    CREATE DATABASE match_db OWNER match_user;
    CREATE DATABASE stats_db OWNER stats_user;
    CREATE DATABASE achievement_db OWNER achievement_user;

    REVOKE ALL ON DATABASE postgres FROM PUBLIC;
    REVOKE ALL ON DATABASE player_db FROM PUBLIC;
    REVOKE ALL ON DATABASE match_db FROM PUBLIC;
    REVOKE ALL ON DATABASE stats_db FROM PUBLIC;
    REVOKE ALL ON DATABASE achievement_db FROM PUBLIC;

    GRANT ALL PRIVILEGES ON DATABASE player_db TO player_user;
    GRANT ALL PRIVILEGES ON DATABASE match_db TO match_user;
    GRANT ALL PRIVILEGES ON DATABASE stats_db TO stats_user;
    GRANT ALL PRIVILEGES ON DATABASE achievement_db TO achievement_user;
EOSQL

for pair in "player_db:player_user" "match_db:match_user" "stats_db:stats_user" "achievement_db:achievement_user"; do
    db="${pair%%:*}"
    role="${pair##*:}"
    psql -v ON_ERROR_STOP=1 --username "${POSTGRES_USER}" --dbname "${db}" <<-EOSQL
        REVOKE ALL ON SCHEMA public FROM PUBLIC;
        GRANT USAGE, CREATE ON SCHEMA public TO ${role};
        ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT ALL ON TABLES TO ${role};
        ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT ALL ON SEQUENCES TO ${role};
EOSQL
done
