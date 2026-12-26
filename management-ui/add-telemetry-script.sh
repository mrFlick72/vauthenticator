#! /bin/bash
# Builds the platform's telemetry script into dist/telemetry, with the version its records carry (root docs/adr/0005).
set -e

SCRIPT_DIR=../platform/platform-browser-telemetry
(cd $SCRIPT_DIR && npm ci && npm run build)

mkdir -p dist/telemetry
cp $SCRIPT_DIR/dist/vauthenticator-telemetry.js dist/telemetry/
(cd src && node -p 'require("./package.json").version') > dist/telemetry/version.txt
