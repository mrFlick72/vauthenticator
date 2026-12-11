# Tenant Setup takes the first admin account and the management-ui URLs in its request body

## Why

Testing a Helm install needs a first Administrator and a management-ui client app that fit the installation. Today
`POST /actuator/tenant-setup` on the auth-server hardcodes both: the account `admin@email.com` / `secret!`, and the
management-ui client's URLs on `http://local.management.vauthenticator.com:8085`, so a management UI installed on any
other host cannot log in.

## Goals

- `POST /actuator/tenant-setup` (auth-server) accepts an optional JSON body with:
  - the admin account: `email` (also the username), `password`, `firstName`, `lastName`, `birthDate`, `phone`, `locale`
  - the management-ui client app: redirect URI, allowed origin, post-logout redirect URI, logout URI
- No body, or a field left out: today's value for that field. `e2e/run.sh` and local runs keep working unchanged.

## Non-goals

- The communication server's Tenant Setup: it has no data to configure.
- The `admin` M2M client app and its `secret`: unchanged.
- A Helm hook Job or chart values: the chart does not change. The tenant setup is still run by hand, now with a body.
- Making the tenant setup safe to re-run (#436).

## Approaches

- **A. Server configuration properties rendered by the chart**: password through a Secret env var; it lives in the pod
  environment for the pod's lifetime.
- **B. The data in the POST body (picked)**: nothing configured on the server, the password never lives in the pod or
  in Kubernetes; the caller sends it once.
- **C. Both, body overriding properties**: two ways to set the same thing, nothing asked for needs it.

Picked B, run by a manual `curl` (a hook Job would bring back most of A's cost), with an optional body.

## Design

- `TenantSetUpEndPoint.tenantInit` takes the fields as nullable `@WriteOperation` parameters (actuator maps top-level
  JSON keys to parameters; all nullable means the body is optional). It passes an admin-account value to
  `AccountSetUpJob` and a management-ui-URLs value to `ClientApplicationSetUpJob`, each with today's values as defaults.
- The username is always the email.
- `birthDate`, `phone` and `locale` are parsed with the domain's existing parsers (`Date.isoDateFor`,
  `Phone.phoneFor`, `UserLocale.localeFrom`), the same formats the account API accepts.
- The password still goes through `SignUpUse`, so the password policy applies to it.
- The communication server's Tenant Setup still runs first; nothing changes in the order.

## Docs

- `auth-server/docs/management.md`: the body, its fields and defaults, a `curl` example.
- `helm-charts/charts/README.md` and the vauthenticator chart's `NOTES.txt`: the `curl` with a body through a
  port-forward to 8081.
- No upgrade note: no migration, no configuration or value changes; the endpoint without a body behaves as before.

## Left to the builder

- Parameter names (flat, e.g. `adminEmail`, `managementUiRedirectUri`) and how an invalid value (bad date, phone,
  locale) is reported: prefer a 400 over silently dropping it.
- Tests: `TenantSetUpEndPointTest` and the jobs' tests for the defaults and the overrides; `TenantInitConfigTest`
  keeps passing.
