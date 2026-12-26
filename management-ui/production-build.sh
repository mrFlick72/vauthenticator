#! /bin/bash
set -e

rm -rf dist/ source-maps/
cd src/
rm -rf node_modules/
npm ci
npm run-script production-build
cd ..
./add-telemetry-script.sh
