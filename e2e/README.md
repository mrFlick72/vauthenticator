# VAuthenticator e2e tests

Browser-driven [Playwright](https://playwright.dev) tests that run the management UI against a real auth-server,
identity server and communication server.

## Prerequisites

- Docker with the compose plugin
- JDK 25 and Node 22
- the local hosts entries already needed for local development:

  ```
  127.0.0.1   local.api.vauthenticator.com
  127.0.0.1   local.management.vauthenticator.com
  ```

- ports `9090`, `9091`, `9095` to `9098` and `8085` free (a locally running auth-server or management UI must be stopped,
  and so must the `communication-server` and `identity-server` containers of `auth-server/local`; its infrastructure
  containers can keep running, the e2e stack does not publish their ports)

## Run

```shell
./run.sh
```

`run.sh` builds auth-server, communication-server, identity-server and management-ui from the working tree, starts a
fresh stack from `docker-compose.yml` (postgres, redis, localstack, mailhog, kafka, communication-server, auth-server,
identity-server, management-ui), provisions the default tenant via `POST :9096/actuator/tenant-setup` (communication-server, first:
the first Administrator is sent a welcome email), `POST :9098/actuator/tenant-setup` (identity-server, which creates that
Administrator) and `POST :9091/actuator/tenant-setup` (auth-server), in this order, runs the suite and tears the stack
down.
Extra arguments are passed to `playwright test`.

While writing tests keep the stack up and re-run only Playwright:

```shell
./run.sh --keep
npx playwright test          # or: npx playwright test --ui
docker compose down -v       # when done
```

## Layout

- `docker-compose.yml`: the e2e stack; postgres has no volume and at start loads `auth-server/src/main/resources/data/schema.sql`, and creates the database `identity` for the identity server (`auth-server/local/identity-database.sql`)
- `auth-server/application.yml`, `communication-server/application.yml` and `identity-server/application.yml`: each server's configuration for the stack, mounted as `config/application.yml`
- `management-ui.env`: runtime configuration for the management UI container
- `tests/admin-login.setup.ts`: logs in as the seeded `admin@email.com` and saves the browser storage state
- `tests/account-journeys.spec.ts`: what an account holder and a client app see of an account, from `/oauth2/authorize` to
  the tokens: signup and email verification, MFA, password reset, the Failed-Login Lock and groups. Each scenario has a
  client app of its own (`support/authorization.ts`) and a browser with no session
- `pages/`: page objects, one per management UI or auth-server screen; they own locators and actions, specs own assertions
- `pages/components/`: page objects for the shared management UI components (table, select, confirmation dialog, header)
- `support/`: test data builders (`aClientApplication()`, `anAccount()`), `AdminApi` (the apis of the auth-server, the identity server and the communication server, with the
  seeded m2m `admin` client, used to arrange data and prove a result), logins as a test account from a fresh browser,
  and `stack.ts`, which reaches into the containers: server logs, the emails MailHog received, stopping and starting the identity server, and the SQL for what no
  api does (putting an account in a group, #525)
- the other `tests/*.spec.ts`: scenarios, written against the page objects, one file per management UI section
- `.documents/` and `.communication-documents/` (gitignored): each server's document storage, created empty by
  `run.sh`; the tenant setups save the Default Pages (login page...) and the Default Templates into them, so every run
  proves the jars seed a new tenant, and the template scenarios save templates there without touching the working tree

## Login and storage state

The setup project logs in once and saves Playwright's `storageState`. That captures the auth-server session
cookie but not `sessionStorage`, where the management UI keeps its tokens: each test still goes through
`/oauth2/authorize`, and the cookie lets it through without the login form.

Scenarios that need another user (an account being locked, disabled or forced to reset its password) or that end
a session (logout) log in from a browser context of their own, so the shared admin session is never touched.

## Global state

Some management UI screens change state that every scenario shares:

- signature keys: `tests/keys.spec.ts` runs in its own `keys` project, after the `chromium` project and serially,
  and only rotates or deletes keys it created
- telemetry: every page reports to one address, so `tests/telemetry.spec.ts`, which listens there, runs alone in its
  own `telemetry` project; the servers run with their OpenTelemetry agent on, which writes each span to the container's log,
  where `support/telemetry.ts` reads those of the three servers
- the identity server: `tests/identity-server-outage.spec.ts` stops it, to see what a login then answers, and starts it again;
  nobody can log in meanwhile, so it runs last and alone in its own project
- email and SMS templates: only the `MFA` templates are edited, and the original is put back through the communication
  server's template api (`AdminApi`, `COMMUNICATION_SERVER_URL`); the account journeys receive MFA emails meanwhile,
  so an edited template keeps `{{ mfaCode }}`
- accounts: scenarios sign up accounts of their own and never edit the admin; bulk password lifecycle rules use a
  pattern on a domain unique to the scenario

## CI

`.github/workflows/e2e.yml` runs `./run.sh` on pull requests and uploads the Playwright report.
