#!/usr/bin/env bash
# Builds auth-server, communication-server, identity-server and management-ui
# from the working tree, starts a fresh e2e stack, provisions the default tenant
# and runs the Playwright suite.
#
# usage: ./run.sh [--keep] [playwright test args...]
#   --keep  leave the stack running afterwards; re-run tests with `npx playwright test`
set -euo pipefail

E2E_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(dirname "$E2E_DIR")"

KEEP=false
if [[ "${1:-}" == "--keep" ]]; then
  KEEP=true
  shift
fi

compose() {
  docker compose -f "$E2E_DIR/docker-compose.yml" "$@"
}

echo "==> building auth-server, communication-server and identity-server"
# the auth-server jar carries the Default Pages, built by Maven; built from the root aggregator with the platform modules they need
(cd "$ROOT_DIR" && ./mvnw -q clean package -DskipTests -pl auth-server,communication-server,identity-server -am)

# each server's document storage starts empty: the tenant setups below save the Default Templates
# (communication-server) and the Default Pages (auth-server) into them, as on a real new tenant.
# The container user is not the host user, hence the open permissions
for documents in .documents .communication-documents; do
  # what a previous run's containers wrote belongs to their user: delete it from a container when the host cannot
  rm -rf "${E2E_DIR:?}/$documents" 2>/dev/null \
    || docker run --rm -v "$E2E_DIR:/e2e" alpine rm -rf "/e2e/$documents"
  mkdir -p "$E2E_DIR/$documents"
  chmod -R a+rwX "$E2E_DIR/$documents"
done

echo "==> building management-ui"
(cd "$ROOT_DIR/management-ui" && bash production-build.sh)

echo "==> starting a fresh e2e stack"
compose down -v --remove-orphans
if [[ "$KEEP" == false ]]; then
  trap 'compose down -v --remove-orphans' EXIT
fi
compose up -d --build

wait_for() {
  local service="$1" health="$2"
  echo "==> waiting for $service"
  for _ in $(seq 1 90); do
    if curl -fs "$health" > /dev/null; then
      return 0
    fi
    sleep 2
  done
  compose logs "$service"
  echo "$service did not become healthy" >&2
  exit 1
}
wait_for communication-server http://localhost:9096/actuator/health
wait_for auth-server http://localhost:9091/actuator/health
# nothing calls the identity server yet: it only has to start, so it has no tenant setup below
wait_for identity-server http://localhost:9098/actuator/health

echo "==> provisioning the default tenant"
# the communication server's setup first: the auth-server's creates the first accounts, which are sent welcome emails
curl -fs -X POST http://localhost:9096/actuator/tenant-setup
curl -fs -X POST http://localhost:9091/actuator/tenant-setup

echo "==> running playwright"
cd "$E2E_DIR"
npm ci
npx playwright install chromium
npx playwright test "$@"
