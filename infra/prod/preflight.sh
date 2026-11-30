#!/usr/bin/env bash
# Checks the production settings before a start. Values of secrets are never printed.
#
#   bash infra/prod/preflight.sh [env-file] [--skip-certs]
#
# Exit code 0: no errors. Warnings do not change the exit code.
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
env_file="$root/.env.prod"
check_certs=true
for argument in "$@"; do
    case "$argument" in
        --skip-certs) check_certs=false ;;
        -*) echo "Unknown option: $argument" >&2; exit 2 ;;
        *) env_file="$argument" ;;
    esac
done

if [ ! -f "$env_file" ]; then
    echo "ERROR: $env_file not found. Create it from .env.prod.example." >&2
    exit 1
fi

errors=0
error() { echo "ERROR: $*" >&2; errors=$((errors + 1)); }
warn() { echo "WARNING: $*" >&2; }

declare -A env=()
while IFS= read -r line || [ -n "$line" ]; do
    line="${line%$'\r'}"
    case "$line" in ''|'#'*) continue ;; esac
    [[ "$line" == *=* ]] || { error "Line without '=' in $env_file"; continue; }
    name="${line%%=*}"
    value="${line#*=}"
    if [[ "$value" == \"*\" || "$value" == \'*\' ]]; then value="${value:1:${#value}-2}"; fi
    env["$name"]="$value"
done < "$env_file"

get() { printf '%s' "${env[$1]:-}"; }

for name in PUBLIC_HOST PUBLIC_URL TENANT_ID APP_VERSION KEYCLOAK_ADMIN_USERNAME; do
    value="$(get "$name")"
    [ -n "$value" ] || error "$name is empty."
    [[ "$value" != *CHANGE_ME* ]] || error "$name still has the placeholder value."
done

secrets=(POSTGRES_ADMIN_PASSWORD DB_PASSWORD KC_DB_PASSWORD KEYCLOAK_ADMIN_PASSWORD METRICS_PASSWORD
    GRAFANA_ADMIN_PASSWORD)
declare -A seen=()
for name in "${secrets[@]}"; do
    value="$(get "$name")"
    if [ "${#value}" -lt 12 ]; then error "$name must be at least 12 characters."; continue; fi
    case "$value" in
        *CHANGE_ME*|process_platform_dev|local-only-password|student123|viewer123|admin123)
            error "$name still has a placeholder or development value." ;;
    esac
    [[ "$value" =~ ^[A-Za-z0-9_.-]+$ ]] || error "$name may contain only letters, digits, '.', '-' and '_'."
    if [ -n "${seen[$value]:-}" ]; then error "$name repeats ${seen[$value]}; use different secrets."; fi
    seen[$value]="$name"
done

host="$(get PUBLIC_HOST)"
url="$(get PUBLIC_URL)"
[[ "$host" =~ ^[A-Za-z0-9.-]+$ ]] || error "PUBLIC_HOST must be a host name without scheme, port or path."
[[ "$host" != *example.com ]] || error "PUBLIC_HOST is still the example domain."
https_port="$(get HTTPS_PORT)"
expected="https://$host"
if [ -n "$https_port" ] && [ "$https_port" != 443 ]; then expected="$expected:$https_port"; fi
[ "$url" = "$expected" ] || error "PUBLIC_URL must be $expected (https, no trailing slash)."
[[ "$(get TENANT_ID)" =~ ^[A-Za-z0-9_-]+$ ]] || error "TENANT_ID may contain only letters, digits, '-' and '_'."

[[ "$(get CORS_ALLOWED_ORIGINS)" != *'*'* ]] || error "CORS_ALLOWED_ORIGINS must not contain '*'."
[ "$(get LOCAL_AUTH_ENABLED)" != true ] || error "LOCAL_AUTH_ENABLED=true is not allowed in production."
[ "$(get FLOWABLE_SCHEMA_UPDATE)" != true ] \
    || warn "FLOWABLE_SCHEMA_UPDATE=true: keep it only for the first start or a Flowable upgrade."
if [ -z "$(get GROQ_API_KEY)$(get GEMINI_API_KEY)$(get OPENROUTER_API_KEY)$(get AI_API_KEY)" ]; then
    warn "No AI API key: process generation from text will not work."
fi
if [ -n "$(get SMTP_HOST)" ] && [ "$(get SMTP_STARTTLS)" = false ]; then
    warn "SMTP_STARTTLS=false: mail and the SMTP password may be sent unencrypted."
fi

mode="$(stat -c '%a' "$env_file" 2>/dev/null || echo '')"
[[ -z "$mode" || "$mode" == *00 ]] || warn "$env_file is readable by other users: chmod 600 it."

if [ "$check_certs" = true ]; then
    cert_dir="$(get TLS_CERT_DIR)"
    cert_dir="${cert_dir:-./certs}"
    [[ "$cert_dir" == /* ]] || cert_dir="$root/${cert_dir#./}"
    if [ -d "$cert_dir" ] && [ ! -x "$cert_dir" ]; then
        warn "This user cannot look into $cert_dir: run the preflight with sudo to check the certificates."
    else
        for file in fullchain.pem privkey.pem; do
            if [ ! -f "$cert_dir/$file" ]; then error "Certificate file $cert_dir/$file is missing."; continue; fi
            # nginx runs as uid/gid 101 inside the container.
            read -r owner group permissions < <(stat -L -c '%u %g %a' "$cert_dir/$file")
            others=$((8#$permissions & 4))
            by_owner=$(( owner == 101 ? 8#$permissions & 8#400 : 0 ))
            by_group=$(( group == 101 ? 8#$permissions & 8#40 : 0 ))
            if (( others == 0 && by_owner == 0 && by_group == 0 )); then
                error "$cert_dir/$file is not readable by uid/gid 101 (chgrp 101 and chmod 640)."
            fi
            if [ "$file" = privkey.pem ] && (( others != 0 )); then
                warn "$cert_dir/$file is readable by everybody."
            fi
        done
        certificate="$cert_dir/fullchain.pem"
        if [ -f "$certificate" ] && [ ! -r "$certificate" ]; then
            warn "This user cannot read $certificate: run the preflight with sudo to check its validity."
        elif [ -f "$certificate" ] && command -v openssl >/dev/null; then
            openssl x509 -in "$certificate" -noout -checkend $((14 * 86400)) >/dev/null \
                || error "The certificate is invalid or expires within 14 days."
            openssl x509 -in "$certificate" -noout -checkhost "$host" | grep -q 'does match' \
                || warn "The certificate does not match $host."
        fi
    fi
fi

if command -v docker >/dev/null; then
    docker compose -f "$root/docker-compose.prod.yml" --env-file "$env_file" config --quiet \
        || error "docker compose config failed."
else
    warn "docker not found: the compose file was not checked."
fi

if [ "$errors" -gt 0 ]; then
    echo "Preflight failed: $errors error(s)." >&2
    exit 1
fi
echo "Preflight passed."
