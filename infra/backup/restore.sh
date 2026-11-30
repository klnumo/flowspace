#!/usr/bin/env bash
# Restores the application and Keycloak databases from a backup made by backup.sh.
#
#   bash infra/backup/restore.sh <backup-directory> [--yes]
#
# The dumps are first loaded into new databases; only when both succeed are the services stopped and the
# databases swapped. The replaced databases are kept as <name>_before_<time> until you drop them.
# Environment: ENV_FILE (default <repo>/.env.prod).
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
# shellcheck source=infra/backup/common.sh
source "$root/infra/backup/common.sh"

source_dir=""
confirmed=false
for argument in "$@"; do
    case "$argument" in
        --yes) confirmed=true ;;
        -*) fail "Unknown option: $argument" ;;
        *) source_dir="$argument" ;;
    esac
done
[ -n "$source_dir" ] || fail "Usage: restore.sh <backup-directory> [--yes]"
[ -f "$source_dir/SHA256SUMS" ] || fail "$source_dir is not a backup directory (no SHA256SUMS)."
source_dir="$(cd "$source_dir" && pwd)"
(cd "$source_dir" && sha256sum --check --quiet SHA256SUMS) || fail "Checksum mismatch."

if [ "$confirmed" != true ]; then
    echo "The databases of the production stack will be replaced with the backup from:"
    echo "  $source_dir"
    echo "Data written after that backup will not be in the restored databases."
    read -r -p 'Type "restore" to continue: ' answer
    [ "$answer" = restore ] || fail "Cancelled."
fi

# Runs a shell snippet in the database container; its arguments arrive as $1, $2, ...
in_postgres() {
    local snippet="$1"
    shift
    compose exec -T postgres bash -euo pipefail -c "$snippet" bash "$@"
}

stamp="$(date -u +%Y%m%d%H%M%S)"
# "<variable with database name> <variable with role> <dump file>"
databases=("DB_NAME DB_USERNAME app.dump" "KC_DB_NAME KC_DB_USERNAME keycloak.dump")

compose up -d --wait postgres

for entry in "${databases[@]}"; do
    read -r name_variable role_variable file <<<"$entry"
    echo "Loading $file into a new database ..."
    # shellcheck disable=SC2016 # expanded inside the container
    in_postgres '
        database="$(printenv "$1")_restore_$3"
        role="$(printenv "$2")"
        createdb --username postgres --owner "$role" --encoding UTF8 "$database"
        psql --username postgres --dbname postgres -v ON_ERROR_STOP=1 --quiet \
            -c "REVOKE ALL ON DATABASE \"$database\" FROM PUBLIC"
        pg_restore --username postgres --dbname "$database" --no-owner --role "$role" --exit-on-error
    ' "$name_variable" "$role_variable" "$stamp" <"$source_dir/$file"
done

echo "Stopping the application services ..."
compose stop frontend backend keycloak

for entry in "${databases[@]}"; do
    read -r name_variable role_variable file <<<"$entry"
    # shellcheck disable=SC2016 # expanded inside the container
    in_postgres '
        database="$(printenv "$1")"
        psql --username postgres --dbname postgres -v ON_ERROR_STOP=1 --quiet \
            -c "SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = '"'"'$database'"'"'" \
            -c "BEGIN" \
            -c "ALTER DATABASE \"$database\" RENAME TO \"${database}_before_$2\"" \
            -c "ALTER DATABASE \"${database}_restore_$2\" RENAME TO \"$database\"" \
            -c "COMMIT" >/dev/null
        echo "$database restored; previous data kept in ${database}_before_$2"
    ' "$name_variable" "$stamp" </dev/null
done

echo "Starting the services ..."
compose up -d
echo "Done. After checking the system, drop the *_before_$stamp databases (see DEPLOY.md)."
