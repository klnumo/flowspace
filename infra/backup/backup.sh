#!/usr/bin/env bash
# Backup of the application and Keycloak databases of the production stack, with rotation.
#
#   bash infra/backup/backup.sh
#
# Environment: ENV_FILE (default <repo>/.env.prod), BACKUP_DIR, BACKUP_RETENTION_DAYS (14). The last two may
# also be set in the env file. Each run creates <BACKUP_DIR>/<UTC time>/ with app.dump, keycloak.dump and
# SHA256SUMS. The dumps contain personal data and password hashes: keep them private and copy them off the host.
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
# shellcheck source=infra/backup/common.sh
source "$root/infra/backup/common.sh"

backup_dir="${BACKUP_DIR:-$(env_value BACKUP_DIR)}"
backup_dir="${backup_dir:-./backups}"
[[ "$backup_dir" == /* ]] || backup_dir="$root/${backup_dir#./}"
retention="${BACKUP_RETENTION_DAYS:-$(env_value BACKUP_RETENTION_DAYS)}"
retention="${retention:-14}"
[[ "$retention" =~ ^[0-9]+$ ]] || fail "BACKUP_RETENTION_DAYS must be a number."

umask 077
mkdir -p "$backup_dir"

# One backup at a time.
exec 9>"$backup_dir/.lock"
flock -n 9 || fail "Another backup is running."

stamp="$(date -u +%Y%m%dT%H%M%SZ)"
target="$backup_dir/$stamp"
partial="$target.partial"
[ ! -e "$target" ] || fail "$target already exists."
mkdir "$partial"
trap 'rm -rf "$partial"' EXIT

# Database names are taken from the container environment.
dump() {
    local variable="$1" file="$2"
    echo "Dumping $file ..."
    # shellcheck disable=SC2016 # expanded inside the container
    compose exec -T postgres sh -c 'pg_dump --username postgres --format custom "$(printenv "$1")"' sh "$variable" \
        >"$partial/$file"
    [ -s "$partial/$file" ] || fail "$file is empty."
    # The archive must be readable before the backup counts.
    compose exec -T postgres pg_restore --list <"$partial/$file" >/dev/null || fail "$file is damaged."
}

dump DB_NAME app.dump
dump KC_DB_NAME keycloak.dump
(cd "$partial" && sha256sum app.dump keycloak.dump >SHA256SUMS)

mv "$partial" "$target"
trap - EXIT
echo "Backup written to $target"

# Rotation: only directories created by this script; the new backup is always younger than the limit.
find "$backup_dir" -mindepth 1 -maxdepth 1 -type d -name '20??????T??????Z' -mtime +"$retention" \
    -print -exec rm -rf -- {} +
find "$backup_dir" -mindepth 1 -maxdepth 1 -type d -name '20??????T??????Z.partial' -mtime +1 \
    -exec rm -rf -- {} +
