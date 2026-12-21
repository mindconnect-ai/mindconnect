#!/usr/bin/env bash
# Starts the agent admin UI on Quarkus, with the monorepo's mc.env loaded into
# the environment first (API keys, model config, …).
#
# Packages mc-agent-quarkus-admin-ui-app together with the modules it depends
# on, so a fresh clone needs no `mvn install` first, and runs its jar from the
# repo root, so relative paths (data/, logs/) resolve the same way they do for
# the Spring application.
#
# Arguments go to the JVM, e.g. ./start-quarkus.sh -Dquarkus.http.port=9091
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APP_MODULE="agents/platform/quarkus/mc-agent-quarkus-admin-ui-app"
ENV_FILE="$REPO_ROOT/mc.env"

if [[ -f "$ENV_FILE" ]]; then
    echo "Loading environment from $ENV_FILE"
    # Parse line by line instead of sourcing: mc.env is a docker-style env
    # file, so values may contain unquoted spaces (e.g. KC_SCOPE=openid
    # profile email) that bash `source` would try to execute as commands.
    while IFS= read -r line || [[ -n "$line" ]]; do
        [[ "$line" =~ ^[[:space:]]*(#|$) ]] && continue
        if [[ "$line" =~ ^[A-Za-z_][A-Za-z0-9_]*= ]]; then
            key="${line%%=*}"
            value="${line#*=}"
            # Strip one pair of surrounding quotes, if present.
            if [[ "$value" == \"*\" && "$value" == *\" ]]; then value="${value%\"}"; value="${value#\"}"; fi
            if [[ "$value" == \'*\' && "$value" == *\' ]]; then value="${value%\'}"; value="${value#\'}"; fi
            export "$key=$value"
        else
            echo "WARN: skipping malformed line in mc.env: ${line%% *}" >&2
        fi
    done < "$ENV_FILE"
else
    echo "WARN: $ENV_FILE not found — starting without it" >&2
fi

cd "$REPO_ROOT"
mvn -q package -DskipTests -pl "$APP_MODULE" -am
exec java "$@" -jar "$APP_MODULE/target/quarkus-app/quarkus-run.jar"
