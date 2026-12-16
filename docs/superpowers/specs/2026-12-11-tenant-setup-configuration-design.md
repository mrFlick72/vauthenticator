# Tenant Setup takes the first admin account and the management-ui URLs from configuration

## Why

Testing a Helm install needs a first Administrator and a management-ui client app that fit the installation. Today
`POST /actuator/tenant-setup` on the auth-server hardcodes both: the account `admin@email.com` / `secret!`, and the
management-ui client's URLs on `http://local.management.vauthenticator.com:8085`, so a management UI installed on any
other host cannot log in.

## Goals

- The auth-server reads the first admin account and the management-ui client app URLs from configuration properties
  under `tenant-setup`:
  - `tenant-setup.admin-account`: `email` (also the username), `password`, `first-name`, `last-name`, `birth-date`,
    `phone`, `locale`
  - `tenant-setup.management-ui`: `redirect-uri`, `allowed-origin`, `post-logout-redirect-uri`, `logout-uri`
- A property not set: today's value. `e2e/run.sh`, local runs and existing installs behave as before.
- The call does not change: `curl -X POST .../actuator/tenant-setup`, no body.
- The vauthenticator chart sets them from values; the password comes from a Secret the operator names.

## Non-goals

- The communication server's Tenant Setup: it has no data to configure.
- The `admin` M2M client app and its `secret`: unchanged.
- A Helm hook Job running the setup.
- Making the tenant setup safe to re-run (#436).

## Approaches

- **A. Server configuration properties rendered by the chart (picked)**: the call stays as today; the password lives
  in the pod environment, from a Secret.
- **B. The data in the POST body**: first picked, then dropped: it moves the data out of Helm, into whoever runs the
  `curl`, which is not what the Helm test needs.
- **C. Both, body overriding properties**: two ways to set the same thing, nothing asked for needs it.

## Design

### auth-server

- `@ConfigurationProperties("tenant-setup") data class TenantSetUpProperties` with nested `adminAccount` and
  `managementUi`, every field defaulted in Kotlin to today's value (`birth-date`, `phone`, `locale` default to unset);
  registered in `@EnableConfigurationProperties` like `OtpConfigurationProperties`. `application.yml` does not need
  to list them.
- `TenantInitConfig` builds an `AdminAccount` for `AccountSetUpJob` and a `ManagementUiUris` for
  `ClientApplicationSetUpJob` from the properties. `birth-date`, `phone` and `locale` are parsed with
  `Date.isoDateFor` (`yyyy-MM-dd`), `Phone.phoneFor` and `UserLocale.localeFrom`, the formats the account API accepts.
  A value set but not parseable fails the startup with a message naming the property: a misconfigured install
  is found at deploy time, not at setup time.
- The username is always the email. The password still goes through `SignUpUse`, so the password policy applies.
- `TenantSetUpEndPoint` does not change.

### vauthenticator chart

- New values under `application.tenantSetup`:
  - `adminAccount.email`, `firstName`, `lastName`, `birthDate`, `phone`, `locale`
  - `adminAccount.passwordSecret.name` / `.key`: the Secret holding the password, created by the operator
  - `managementUi.redirectUri`, `allowedOrigin`, `postLogoutRedirectUri`, `logoutUri`
- Every value defaults to empty: an empty value is not rendered, so the server default applies (one source of truth
  for the defaults, the server).
- The ConfigMap's `application.yml` renders the non-empty ones under `tenant-setup:`; the Deployment sets
  `TENANT_SETUP_ADMIN_ACCOUNT_PASSWORD` from `secretKeyRef` when `passwordSecret.name` is set, and the ConfigMap then
  renders `tenant-setup.admin-account.password: ${TENANT_SETUP_ADMIN_ACCOUNT_PASSWORD}` (as `KAFKA_PASSWORD` is wired).
- `adminAccount.password`: a fallback, quoted, used only when no Secret is named (added on request for test installs).
  The chart keeps it in its own Secret `<chart name>-tenant-setup-admin`, read through the same env var: the ConfigMap
  never holds a password. Its default stays empty (helm-charts AGENTS.md: no secrets in default values).

## Docs

- `auth-server/docs/management.md`: the properties, their formats and defaults; the startup failure on a bad value.
- `helm-charts/charts/README.md`: the `application.tenantSetup` values and how to create the password Secret.
- `auth-server/local/readme.md`: one line, the defaults can be changed with the `tenant-setup` properties.
- No upgrade note: nothing set behaves as before.

## Left to the builder

- Property and value names above are fixed; class layout within `management/init` is the builder's.
