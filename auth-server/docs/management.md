# Management

Custom Actuator Endpoint

## Clean Database Entry with TTL

Actuator Clean Database

*URI:* ```Post /actuator/database-clean-up```

*Request:* Empty request body

*Response Status:* ```204 NoContent```

An expired ticket can already not be redeemed (ADR ```docs/adr/0014-tickets-expire-on-read-with-a-lifetime-per-purpose.md```); this endpoint only removes the rows.

## Tenant Setup

Actuator to create a local tenant configuration setup it is the successor of the py script in the local-environment folder 

It provides the default admin account and client apps, the signing keys, and the Default Page of every page (login, MFA, signup, password reset and change, email verification, errors) at the path the pages are served from (`static-asset/content/asset/[{asset-server.on-s3.bundle-version}/]*_bundle.js`). The Default Pages are built into the jar by Maven, under `pages/default`, and the setup fails if a page is missing (a jar built with `-Dskip.npm`).

Run it on a new tenant only: it saves the Default Pages and client apps again, replacing the pages an operator has replaced, and resetting the `admin` client secret and the management UI URIs.

The first Administrator and the management UI client app (`vauthenticator-management-ui`) come from the `tenant-setup` properties; every one defaults to the local environment's value (`local/readme.md`). The Helm chart sets them from `application.tenantSetup` (`helm-charts/charts/README.md`).

| Property | Default | Notes |
|---|---|---|
| `tenant-setup.admin-account.email` | `admin@email.com` | also the username |
| `tenant-setup.admin-account.password` | `secret!` | the password policy applies, as on signup: a password it rejects fails the setup. Do not use `${` in it: Spring resolves `${...}` as a placeholder |
| `tenant-setup.admin-account.first-name` | `Admin` | |
| `tenant-setup.admin-account.last-name` | empty | |
| `tenant-setup.admin-account.birth-date` | not set | `yyyy-MM-dd` |
| `tenant-setup.admin-account.phone` | not set | `<country prefix> <prefix> <number>` or `<prefix> <number>`, e.g. `+39 333 1234567` |
| `tenant-setup.admin-account.locale` | not set | a language tag, e.g. `it-IT` |
| `tenant-setup.management-ui.redirect-uri` | `http://local.management.vauthenticator.com:8085/callback` | |
| `tenant-setup.management-ui.allowed-origin` | `http://local.management.vauthenticator.com:8085` | |
| `tenant-setup.management-ui.post-logout-redirect-uri` | `http://local.management.vauthenticator.com:8085/secure/admin/index` | |
| `tenant-setup.management-ui.logout-uri` | `http://local.management.vauthenticator.com:8085/logout` | |
| `tenant-setup.communication-server.client-secret` | `secret` | the secret of the client app `vauthenticator-communication-server` (client credentials, `admin:account-reader` only), which the communication server reads accounts as for the Welcome Resend; give the communication server the same value |

Each property falls back on its own default: setting the email but not the password creates that account with `secret!`. A birth date, phone or locale that does not parse stops the server at startup, naming the property.

The email and SMS templates, their Default Templates and the `/api/email-template` and `/api/sms-template` endpoints belong to the communication server (`communication-server/README.md`). Run the communication server's tenant setup **before** this one: the first accounts' sign-ups are published, and the communication server welcomes them with templates that must be in place. Resending an account's welcome email (`PUT /api/sign-up/welcome`) is the communication server's Welcome Resend (root `docs/adr/0003`). Its Default Pages are uploaded to the document store by the operator; refreshing the pages of an existing tenant after an upgrade is tracked in #439.

*URI:* ```Post /actuator/tenant-setup```

*Request:* Empty request body

*Response Status:* ```204 NoContent```
