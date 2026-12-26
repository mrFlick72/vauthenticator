#!/usr/bin/env bash
# Packages the source maps of the frontends, built before, in the zip a release publishes (docs/adr/0005). Fails when a
# script has no map, or when a map is where it would be shipped.
#
# usage: package-source-maps.sh <zip>
set -euo pipefail

ZIP="$(realpath -m "${1:?the zip to write}")"
cd "$(dirname "${BASH_SOURCE[0]}")/../.."

PAGES=auth-server/target
UI=management-ui
SCRIPT=platform/platform-browser-telemetry

shipped=$(find $PAGES/classes $UI/dist $SCRIPT/target/classes -name '*.map')
if [[ -n "$shipped" ]]; then
  echo "these source maps would be shipped: $shipped" >&2
  exit 1
fi

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

add() {
  local scripts="$1" maps="$2" script count=0
  while read -r script; do
    cp "$maps/$(basename "$script").map" "$work/"
    count=$((count + 1))
  done < <(find "$scripts" -maxdepth 1 -name '*.js')
  if [[ $count == 0 ]]; then
    echo "no script in $scripts: build it first" >&2
    exit 1
  fi
}
add $PAGES/classes/pages/default $PAGES/source-maps
add $UI/dist $UI/source-maps
add $SCRIPT/dist $SCRIPT/dist
cp $SCRIPT/source-lines.mjs LICENSE* "$work/"

rm -f "$ZIP"
(cd "$work" && zip -q "$ZIP" ./*)
echo "$(find "$work" -name '*.map' | wc -l) source maps in $ZIP"
