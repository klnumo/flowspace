#!/usr/bin/env bash
# Evaluation of the AI pipeline on src/test/resources/ai-eval/cases.json against a real LLM.
#
#   scripts/ai-eval.sh [output-dir]
#   AI_PROVIDER=gemini scripts/ai-eval.sh
#   AI_EVAL_CASES=RU-01,EN-02 scripts/ai-eval.sh /tmp/smoke
#
# Keys are read from software/backend/.env (variables already set in the shell win). Fallback providers
# are off by default so the numbers describe one model. Run the command again to repeat the cases that
# ended with a provider error (for example an exhausted daily quota).
set -euo pipefail

backend="$(cd "$(dirname "$0")/.." && pwd)"

if [ -f "$backend/.env" ]; then
    while IFS='=' read -r name value; do
        case "$name" in ''|\#*) continue ;; esac
        value="${value%$'\r'}"
        value="${value%\"}"; value="${value#\"}"
        if [ -z "${!name+set}" ]; then export "$name=$value"; fi
    done < "$backend/.env"
fi

provider="${AI_PROVIDER:-groq}"
output="${1:-$backend/target/ai-evaluation/$(date +%F)_$provider}"
mkdir -p "$output"

export AI_EVAL=true
export AI_EVAL_OUTPUT="$(cd "$output" && pwd)"
export AI_FALLBACK_PROVIDERS="${AI_FALLBACK_PROVIDERS:-none}"
export AI_MAX_RATE_LIMIT_WAIT="${AI_MAX_RATE_LIMIT_WAIT:-120s}"
export AI_TIME_BUDGET="${AI_TIME_BUDGET:-15m}"

cd "$backend"
mvn -B test -Dtest=AiEvaluationTest ${MAVEN_ARGS:-}
echo "Report: $AI_EVAL_OUTPUT/summary.md"
