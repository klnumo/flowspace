#!/usr/bin/env bash
# Runs once, when the data volume is empty. Creates a non-superuser role and a database for the application
# and for Keycloak; neither role can connect to the other's database.
set -euo pipefail

: "${DB_NAME:?}" "${DB_USERNAME:?}" "${DB_PASSWORD:?}"
: "${KC_DB_NAME:?}" "${KC_DB_USERNAME:?}" "${KC_DB_PASSWORD:?}"

create() {
    local database="$1" role="$2" password="$3"
    # The password is passed through the environment, not the command line (visible in the process list).
    ROLE_PASSWORD="$password" psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
        -v database="$database" -v role="$role" <<'SQL'
\getenv password ROLE_PASSWORD
CREATE ROLE :"role" LOGIN PASSWORD :'password';
CREATE DATABASE :"database" OWNER :"role" ENCODING 'UTF8';
REVOKE ALL ON DATABASE :"database" FROM PUBLIC;
SQL
}

create "$DB_NAME" "$DB_USERNAME" "$DB_PASSWORD"
create "$KC_DB_NAME" "$KC_DB_USERNAME" "$KC_DB_PASSWORD"
