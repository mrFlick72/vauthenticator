# VAuthenticator e2e Agent Guide

## Purpose

Browser-driven end-to-end tests: Playwright drives the management UI against a real auth-server, identity server and
communication server, all built from the working tree.
Use this guide for any work under `e2e`; it takes precedence over the root `AGENTS.md` for this subtree.

## Stack

- `@playwright/test` with TypeScript, Chromium only
- its own npm package (`package.json` here), not shared with `management-ui/src`
- a dedicated `docker-compose.yml`: postgres, redis, localstack, mailhog, kafka, communication-server, auth-server, identity-server, management-ui

## How A Run Works

`run.sh` is the single entry point:

1. builds the auth-server jar, Default Pages included, and the communication-server and identity-server jars (`./mvnw clean package -DskipTests -pl auth-server,communication-server,identity-server -am` from the repo root), and creates the empty,
   writable, gitignored `.documents/` and `.communication-documents/` storages the stack mounts
2. builds the management UI (`management-ui/production-build.sh`)
3. `docker compose down -v` then `up -d --build`, so every run starts from an empty database
4. waits for `:9096`, `:9091` and `:9098/actuator/health`, then runs the tenant setups **in this order**:
   `POST :9096/actuator/tenant-setup` (communication-server: the Default Templates), `POST :9098/actuator/tenant-setup`
   (identity-server: the first Administrator, whose welcome email needs the templates) and
   `POST :9091/actuator/tenant-setup` (auth-server: the client apps, keys and Default Pages; the login page only exists
   once this setup has run)
5. `npx playwright test`, then tears the stack down (skipped with `--keep`)

Playwright runs on the host against the published ports, so the browser uses the same hostnames as the
seeded client applications (`local.api.vauthenticator.com:9090`, `local.management.vauthenticator.com:8085`).
The hosts entries are a prerequisite, see `README.md`.

## Conventions For Changes

- Keep e2e-only configuration here: `auth-server/application.yml`, `communication-server/application.yml`, `identity-server/application.yml` and `management-ui.env` mirror the local
  development config with compose service names. Do not change `auth-server/local` or `management-ui/local` for e2e needs.
- Tests must not depend on each other or on data from a previous run: use unique ids (`e2e-<timestamp>`).
- Log in through the `setup` project and its storage state; do not drive the login form in every test. The
  exception is a scenario that needs another user or ends a session: it logs in from a fresh browser context
  (`support/accounts.ts`), never from the shared admin state.
- Arrange data and prove results through `support/admin-api.ts` rather than through other screens, so a
  scenario only drives the screen it covers.
- The one exception is SQL for what no api does: `putInGroup` in `support/stack.ts`, until #525.
- Never edit the seeded admin account, seeded signature keys or a template other than `MFA`; scenarios that
  change global state follow the rules in `README.md` ("Global state"). Key scenarios belong to the `keys` project.
- Use the Page Object Model: locators and actions live in `pages/` (one class per screen), specs keep the
  assertions and must not call `page.locator` directly. Navigation methods wait for the target URL and return
  the next page object.
- MUI icons carry no `data-testid` in the production build the stack serves: locate a bare icon by its table
  column or by the field it adorns, as the client application page objects do.
- Use the shared component page objects in `pages/components/`: every `StickyHeadTable` paginates at 10 rows
  (`showAllRows()`), and every `FormSelect` gives its label and its select the same id (`FormSelect` targets
  `div#<id>`). Snackbars that hide after 600ms are not asserted: wait for the api response status instead.
  The error toast and the inline load-failure alert stay long enough to assert: page objects expose them as `failure`.
- Stub an api failure with `support/api-failures.ts` (`failApiCall`): it answers the call, and its cors preflight,
  without reaching the server, so a stubbed write changes nothing. Do not use `route.fetch()` for a write.
- Prefer locating elements by the ids and labels the UI already renders. If a test needs a UI change to be
  locatable, that is a `management-ui` change and must be called out as cross-project.
- The auth-server's pages and the management UI send telemetry to an address only `support/telemetry.ts` (`startCollector`)
  listens on; the servers' agent writes its spans to their logs, and `sentByServers` reads those of auth-server, communication-server and identity-server. Its scenarios belong to the `telemetry` project, which runs alone; each also checks that no secret it used was sent.
- `identity-server-outage.spec.ts` stops the identity server, so its project runs last and alone; its `afterEach` starts
  the server again also when the scenario fails. No other scenario stops a container.
- `storageState` does not capture `sessionStorage`: do not try to reuse management UI tokens across tests.

## Commands

From `e2e`:

- `./run.sh` / `./run.sh --keep`
- `npx playwright test` (against a kept stack)
- `npm run typecheck`
