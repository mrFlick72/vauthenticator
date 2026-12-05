# Fills the local file-system document storage (dist) with the Default Pages, so a
# page change can be seen without running the tenant setup again. Maven builds the pages (frontend-maven-plugin
# with a pinned Node); the tenant setup does the same seeding on a new tenant.
set -e

cd ..
rm -rf dist

mkdir -p dist/static-asset/content/asset/

../mvnw -q generate-resources

cp target/classes/pages/default/*_bundle.js dist/static-asset/content/asset/
