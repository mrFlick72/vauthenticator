#! /bin/bash
set -e

rm -rf dist/ source-maps/
cd src/
rm -rf node_modules/
npm install
npm run-script build
cd ..
./add-telemetry-script.sh
