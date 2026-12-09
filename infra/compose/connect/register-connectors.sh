#!/bin/sh
# Keeps one Debezium outbox connector per file in connectors/ registered and running (docs/09-infrastructure.md §2);
# tools/new-service.sh adds the file. A connector task starts only after its service ran Flyway (the outbox table and
# the publication dbz_outbox exist); until then the task fails, and Kafka Connect never restarts a failed task. So
# every INTERVAL seconds this script registers connectors it does not know yet and restarts failed ones. Outbox rows
# written before the replication slot existed reach Kafka through the snapshot (snapshot.mode when_needed).
# ONCE=1 makes a single pass.
set -u

: "${CONNECT_URL:?}" "${DEBEZIUM_PASSWORD:?}"
CONNECTORS_DIR="${CONNECTORS_DIR:-/connectors}"
INTERVAL="${INTERVAL:-15}"
ONCE="${ONCE:-0}"
STATE_DIR=$(mktemp -d)

# Prints a message once per connector until the message changes.
report() {
    if [ "$(cat "$STATE_DIR/$1" 2>/dev/null)" != "$2" ]; then
        printf '%s\n' "$2" > "$STATE_DIR/$1"
        echo "$1: $2"
    fi
}

register() {
    response=$(sed "s/\${DEBEZIUM_PASSWORD}/$DEBEZIUM_PASSWORD/" "$2" \
        | curl -sS -w '\n%{http_code}' -X PUT -H 'Content-Type: application/json' --data-binary @- \
            "$CONNECT_URL/connectors/$1/config")
    case "$(printf '%s' "$response" | tail -n 1)" in
        200|201) report "$1" "registered" ;;
        *) report "$1" "not registered: $(printf '%s' "$response" | sed '$d' | cut -c 1-300)" ;;
    esac
}

pass() {
    for file in "$CONNECTORS_DIR"/*.json; do
        [ -e "$file" ] || return 0
        name=$(basename "$file" .json)
        status=$(curl -sS -w '\n%{http_code}' "$CONNECT_URL/connectors/$name/status") || continue
        case "$(printf '%s' "$status" | tail -n 1)" in
            404) register "$name" "$file" ;;
            200)
                if printf '%s' "$status" | grep -q '"state":"FAILED"'; then
                    reason=$(printf '%s' "$status" | sed -n 's/.*"trace":"\([^\\]*\).*/\1/p' | cut -c 1-200)
                    report "$name" "failed, restarting: ${reason:-see the Kafka Connect log}"
                    curl -sS -o /dev/null -X POST \
                        "$CONNECT_URL/connectors/$name/restart?includeTasks=true&onlyFailed=true"
                elif printf '%s' "$status" | grep -q '"tasks":\[{.*"state":"RUNNING"'; then
                    report "$name" "running"
                fi
                ;;
        esac
    done
}

# The first pass also applies changed files to connectors that already exist.
for file in "$CONNECTORS_DIR"/*.json; do
    [ -e "$file" ] || { echo "no connectors yet"; break; }
    register "$(basename "$file" .json)" "$file"
done
[ "$ONCE" = 1 ] && exit 0
while :; do
    sleep "$INTERVAL"
    pass
done
