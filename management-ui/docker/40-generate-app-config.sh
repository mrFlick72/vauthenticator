#!/bin/sh
set -eu

envsubst '${IDP_BASE_URL} ${CLIENT_APPLICATION_ID} ${REDIRECT_URI} ${API_BASE_URL} ${COMMUNICATION_BASE_URL} ${IDENTITY_BASE_URL}' \
    < /etc/nginx/app-config/config.json.template \
    > /usr/share/nginx/html/config.json

# Telemetry from the browser is off without a collector: the pages then stay as they were built. The tag goes right
# before the page's own script: it must run first, or it would miss the first calls, such as the ones of a failing login.
# Not higher: it is long, and a browser looks for the charset in the first 1024 bytes only.
if [ -n "${TELEMETRY_COLLECTOR_URL:-}" ]; then
    VERSION="$(cat /usr/share/nginx/html/telemetry/version.txt)"
    TELEMETRY_SAMPLING_RATE="${TELEMETRY_SAMPLING_RATE:-1}"
    TELEMETRY_VISIT_DOMAIN="${TELEMETRY_VISIT_DOMAIN:-}"
    TELEMETRY_INGEST_KEY="${TELEMETRY_INGEST_KEY:-}"
    # it is written into the page as it is
    case "$TELEMETRY_INGEST_KEY" in
        *[!A-Za-z0-9_-]*) echo "TELEMETRY_INGEST_KEY can have only letters, digits, - and _" >&2; exit 1 ;;
    esac
    # an empty entry in the telemetry's list of servers would stand for the page's own address
    IDENTITY_BASE_URL="${IDENTITY_BASE_URL:-$IDP_BASE_URL}"
    export VERSION TELEMETRY_SAMPLING_RATE TELEMETRY_VISIT_DOMAIN TELEMETRY_INGEST_KEY IDENTITY_BASE_URL
    TELEMETRY_TAG="$(envsubst '${TELEMETRY_VISIT_DOMAIN} ${TELEMETRY_INGEST_KEY} ${TELEMETRY_COLLECTOR_URL} ${TELEMETRY_SAMPLING_RATE} ${VERSION} ${IDP_BASE_URL} ${COMMUNICATION_BASE_URL} ${IDENTITY_BASE_URL}' \
        < /etc/nginx/app-config/telemetry.html.template)"
    export TELEMETRY_TAG

    for page in callback.html logout.html secure/admin/index.html; do
        page="/usr/share/nginx/html/$page"
        # a restarted container already has it
        if ! grep -q 'data-telemetry' "$page"; then
            awk '{
                script = done ? 0 : index($0, "<script")
                if (script) { $0 = substr($0, 1, script - 1) ENVIRON["TELEMETRY_TAG"] substr($0, script); done = 1 }
                print
            }' "$page" > /tmp/page.html
            cat /tmp/page.html > "$page"
        fi
    done
fi
