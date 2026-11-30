# shellcheck shell=bash
# Shared by backup.sh and restore.sh. Expects "root" (repository directory) to be set.

# shellcheck disable=SC2154 # set by the sourcing script
env_file="${ENV_FILE:-$root/.env.prod}"

fail() {
    echo "ERROR: $*" >&2
    exit 1
}

[ -f "$env_file" ] || fail "$env_file not found (set ENV_FILE)."

# Reads one value from the env file without executing it.
env_value() {
    sed -n "s/^$1=//p" "$env_file" | tail -n 1 | tr -d '\r"'"'"
}

compose() {
    docker compose --project-directory "$root" -f "$root/docker-compose.prod.yml" --env-file "$env_file" "$@"
}
