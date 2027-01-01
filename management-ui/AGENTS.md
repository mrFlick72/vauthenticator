# VAuthenticator Management UI Agent Guide

## Purpose

This project is the standalone admin UI for VAuthenticator. It is a React and TypeScript application that builds static bundles for the management experience, including the admin SPA plus OAuth callback and RP-initiated logout entry points.

Use this guide for any work under `management-ui`. Per the repo root instructions, this file takes precedence over the monorepo-level `AGENTS.md` for this subtree.

## Stack

- React 19
- TypeScript 6
- webpack 5
- Material UI 9
- React Router 7
- Runtime auth/API settings are loaded from a static `/config.json` generated at container start

The package manifest is `src/package.json` and the webpack config is `src/webpack.config.js`.

## Repository Layout

- `src/admin`: admin SPA routes and feature pages
- `src/auth`: OAuth callback, logout, authentication helpers, and OIDC session-management iframe integration
- `src/components`: shared UI components used across pages
- `src/config`: runtime config loading from `GET /config.json`
- `src/telemetry`: the test that keeps the telemetry's list of pages and calls complete
- `src/theme`: MUI theme setup
- `src/utils`: shared frontend utilities
- `local`: docker-compose file and local client app provisioning for local static serving
- `docker`: production nginx config template, `config.json.template`, and the entrypoint script used by the root `Dockerfile`
- `dist`: generated frontend output
- `docs/adr`: architecture decision records for this project

## App Shape

Webpack builds three entry points:

- `admin` -> `src/admin/index.tsx`
- `callback` -> `src/auth/Callback.tsx`
- `logout` -> `src/auth/Logout.tsx`

The admin app uses `BrowserRouter` with `basename="/secure/admin"`. Current top-level routes include:

- home
- client applications list/create/edit
- roles
- accounts list/edit
- keys
- email templates (`/email-templates`)
- SMS templates (`/sms-templates`, today only the MFA challenge text)

  Both template pages edit through `components/TemplateEditor.tsx`, a CodeMirror 6 editor that keeps the template's
  exact text (HTML mode for email, plain text for SMS). Placeholders are plain text: the UI does not know the rendering engine.
- password lifecycle (`/password-lifecycle`, optional `?account=<email>` preloads an account)

The home screen is a card-based navigation page that links into those feature areas.

## Authentication And Backend Coupling

Authentication is handled in `src/auth/Authenticator.ts` using an OAuth2 authorization code flow with PKCE. Tokens are stored in `window.sessionStorage`.

Logout in this UI is RP-initiated OIDC logout against the authorization server. It is not an OIDC Front-Channel Logout receiver.

Runtime configuration is loaded by `src/config/ConfigLoader.ts` from `GET /config.json`, a static file generated at container start (see "Production Image" below). The response is cached in `window.sessionStorage` under `appConfig` and cleared on logout. A cached one without `identityBaseUrl`, from before an upgrade, is read again. Without that address the pages that need it say so and call nothing (`ConfigurationError`), the others work.

OIDC Session Management is implemented in `src/auth/SessionManagement.tsx`. It uses the OP iframe at `${idpBaseUrl}/session/management`, stores the current `SESSION_STATE`, and shows a relogin dialog when the OP reports `changed` or `error` and the silent session check fails.

On mount, `isAuthenticated()` sends the access token to `/userinfo`, so the authorization server validates it (signature, expiry, revocation). Missing tokens or a 401 renew at once with `prompt=none` (an **Expired Access**, see `CONTEXT.md`): the session renews silently, or the authorization server shows its login form for an **Expired Session**, then the page is back through `returnTo`. Any other failure does not redirect, so a down auth-server cannot cause a redirect loop. This depends on the auth-server answering the `/userinfo` CORS preflight (#422). `Callback.tsx` turns an interaction-required `prompt=none` answer into a `prompt=login` redirect, and lands home when `returnTo` is missing. Any other failure of the login (another `error`, no `code`, a token request refused or unanswered) stops at `errors/FailurePage.tsx` with a "Try again" that asks for a silent renewal: never redirect on such a failure, one that lasts would loop. A 401 from an api call while the page is open only shows the page's message.

`checkOfSession()`, used by the OP iframe path, fetches the authorize endpoint and follows a cross-origin redirect back to `/callback`, which the browser blocks, so it reports a live session as ended (#420).

Important session keys:

- `ID_TOKEN`
- `ACCESS_TOKEN`
- `SESSION_STATE`
- `codeVerifier`
- `returnTo`
- `appConfig`

The UI depends on the VAuthenticator backend for:

- `/oauth2/authorize`
- `/oauth2/token`
- `/userinfo`
- `/connect/logout`
- `/session/management`
- `/api/...` management endpoints used by repositories under `src/admin`: accounts, roles and password lifecycle rules
  are the identity server's (`getIdentityBaseUrl`), the templates the communication server's (`getCommunicationBaseUrl`)

When changing admin pages, always check the corresponding repository class to confirm the backend contract rather than inferring request and response shapes from UI usage alone.

## Environment And Local Runtime

Runtime configuration comes from `GET /config.json`, a static file generated inside the
container at start time from environment variables (see "Production Image" below).

Local dev runs the actual project image via `local/docker-compose.yml` (`build:` against
the root `Dockerfile`), so it exercises the same entrypoint/template code path as
production and Helm. Values come from `local/.env` (copy `local/.env.example`):

- `REDIRECT_URI`
- `CLIENT_APPLICATION_ID`
- `IDP_BASE_URL`
- `API_BASE_URL`
- `COMMUNICATION_BASE_URL`: the communication server, which serves the email and SMS template API
  (`/api/email-template`, `/api/sms-template`); it must list the UI's origin in `communication.cors.allowed-origins`
- `IDENTITY_BASE_URL`: the identity server, which serves accounts, roles and password lifecycle rules (root
  `docs/adr/0006`); it must list the UI's origin in `identity.cors.allowed-origins`. Required: the container does not
  start without it

Local defaults point to:

- management UI: `http://local.management.vauthenticator.com:8085`
- auth server/API: `http://local.api.vauthenticator.com:9090`
- communication server (templates): `http://local.api.vauthenticator.com:9095`
- identity server (accounts, roles, password lifecycle rules): `http://local.api.vauthenticator.com:9097`

## Production Image

The root `Dockerfile` builds the SPA (`npm run production-build`) and copies it into an
`nginx:1.27-alpine` image. `docker/default.conf.template` is the production nginx config,
rendered at container start via the official nginx image's envsubst-on-templates
mechanism. A second startup step, `docker/40-generate-app-config.sh` (installed into
`/docker-entrypoint.d/`, the base image's own extension hook), runs `envsubst` over
`docker/config.json.template` to produce `/usr/share/nginx/html/config.json` from the
env vars above — sourced from a ConfigMap in the `helm-charts/charts/management-ui` chart
via `envFrom`. `GET /config.json` is served with `Cache-Control: no-store` so a redeploy's
new values are never served stale, and every HTML page with `no-cache`, so a browser asks for the new page after
an upgrade. See `helm-charts/charts/management-ui/README.md` for
the chart side.

The same script adds the platform's telemetry script (root `docs/adr/0005`, `platform/docs/telemetry.md`) to the three HTML
pages, from `docker/telemetry.html.template`, when `TELEMETRY_COLLECTOR_URL` is set. It is a tag in the page, not something
`/config.json` switches on, because it must run before the page's first calls. `add-telemetry-script.sh` builds the script from
`platform/platform-browser-telemetry` into `dist/telemetry`, so the build needs the whole repo.
The production build writes the source maps to `source-maps/`, out of `dist` and of the image: only the release publishes them.

## Build And Run Commands

From `management-ui/src`:

- `npm install`
- `npm run build`
- `npm run production-build`
- `npm run watch`
- `npm test`

From `management-ui`:

- `bash build.sh`

Notes:

- `build.sh` removes `dist/`, reinstalls `src/node_modules`, and runs the development webpack build.
- The generated output is written to `management-ui/dist`.
- `production-build` sets `NODE_ENV=production`: babel's preset-react picks dev or prod JSX from it, and it must match webpack's `--mode` or the bundle calls the undefined `jsxDEV` of React's production runtime and renders nothing.
- The suite under the root `e2e/` builds this project with `production-build.sh` and drives it in a browser.
- For the local UI to start authentication correctly, set `local/.env` (from `local/.env.example`) to match the local auth server before running `docker compose up --build` in `local/`. If the container keeps serving an old bundle or `config.json` after a rebuild or an `.env` change, use `docker compose up --build --force-recreate` to get a fresh container from the updated image.

## Conventions For Changes

- Keep feature logic inside the existing admin domains such as `account`, `clientapp`, `communication`, `key`, `passwordlifecycle`, and `roles`.
- Reuse shared components from `src/components` before introducing new one-off widgets.
- Preserve the existing routing style with `BrowserRouter` (basename `/secure/admin`) unless a broader routing migration is explicitly requested. Internal navigation must go through `react-router`'s `Link`/`useNavigate` (which respect the basename automatically) rather than raw `<a href>` tags, which bypass it.
- Keep runtime values in the `/config.json` response and `src/config/ConfigLoader.ts`; do not hardcode backend hosts or client IDs into feature components.
- When changing authentication, token usage, or OIDC session management, verify the callback, logout, config cache, and session-storage flow together.
- If a page fetches backend data, inspect the matching repository file first and keep request/response changes aligned with backend APIs.
- Every repository call goes through `src/utils/ApiError.ts`: `ensureOk` throws an `ApiError` (status and body text) for any non-2xx status, `jsonOf` parses only a successful body. Never check `=== 200` or call `response.json()` directly, and never parse the body of a 201/204. See `docs/adr/0001-api-failures-go-through-api-error.md`.
- Pages turn a failure into text with `failureMessage(action, error, subject)`: "Could not <action>: <reason>", e.g. "Could not delete the role: it is a protected role". The action names what the call was doing; the reason comes from the status, worded with the `ApiSubject` the repository exports (`CLIENT_APPLICATIONS`, `ROLES`, ...) for the resource that call reached, not for the page. A status with an api-specific meaning gets its reason as an override (`{412: "it is a protected role"}`).
- A failed load shows an inline `Alert` in place of its table or form, so an unloaded form cannot be saved over stored data. A failed write shows `components/ErrorToast`; a dialog with input stays open, keeping the input, until its call succeeds, and closing it forgets the input. Confirmation dialogs (no input) close at once. Password lifecycle is the exception: each card reports success and failure alike in its own feedback `Alert`.
- Every entry point renders inside `errors/ErrorBoundary.tsx` (`ComponentInitializer` adds it; `admin/index.tsx` does it itself), so a page that crashes, or whose code cannot be downloaded, shows a message and a reload instead of a blank page. It passes the crash on to the telemetry script with `reportError`.
- A new api call or route goes in `docker/telemetry.html.template` too, or `npm test` fails: telemetry reports what is not there as `unknown`. Write the path in the `fetch` itself, so that the test can read it.
- Avoid mixing `management-ui` edits with `auth-server` or Helm changes unless explicitly requested.

## Files Worth Reading First

- `src/webpack.config.js`
- `src/admin/index.tsx`
- `src/auth/Authenticator.ts`
- `src/auth/SessionManagement.tsx`
- `src/config/ConfigLoader.ts`
- `local/docker-compose.yml`
- `docker/default.conf.template`
- `docker/config.json.template`

## Practical Notes For Future Agents

- This project already contains generated output in `dist/`; do not edit generated files by hand.
- `src/node_modules` is present inside the project tree, so be careful to avoid noisy searches or accidental edits there.
