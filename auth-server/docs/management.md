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

It provides the default client apps, the signing keys, and the Default Page of every page (login, MFA, signup, password reset and change, email verification, errors) at the path the pages are served from (`static-asset/content/asset/[{asset-server.on-s3.bundle-version}/]*_bundle.js`). The Default Pages are built into the jar by Maven, under `pages/default`, and the setup fails if a page is missing (a jar built with `-Dskip.npm`).

Run it on a new tenant only: it saves the Default Pages and client apps again, replacing the pages an operator has replaced, and resetting the `admin` client secret and the management UI URIs.

The first Administrator is created by the identity server's own tenant setup (`identity-server/`). The management UI client app (`vauthenticator-management-ui`) comes from the `tenant-setup` properties; every one defaults to the local environment's value (`local/readme.md`). The Helm chart sets them from `application.tenantSetup` (`helm-charts/charts/README.md`).

| Property | Default | Notes |
|---|---|---|
| `tenant-setup.management-ui.redirect-uri` | `http://local.management.vauthenticator.com:8085/callback` | |
| `tenant-setup.management-ui.allowed-origin` | `http://local.management.vauthenticator.com:8085` | |
| `tenant-setup.management-ui.post-logout-redirect-uri` | `http://local.management.vauthenticator.com:8085/secure/admin/index` | |
| `tenant-setup.management-ui.logout-uri` | `http://local.management.vauthenticator.com:8085/logout` | |
| `tenant-setup.communication-server.client-secret` | `secret` | the secret of the client app `vauthenticator-communication-server` (client credentials, `admin:account-reader` only), which the communication server reads accounts as for the Welcome Resend; give the communication server the same value |

The email and SMS templates, their Default Templates and the `/api/email-template` and `/api/sms-template` endpoints belong to the communication server (`communication-server/README.md`). Resending an account's welcome email (`PUT /api/sign-up/welcome`) is the communication server's Welcome Resend (root `docs/adr/0003`). After an upgrade, the operator of an existing tenant replaces the authorization server's pages in the document store with the new Default Pages; a way to refresh them without that is tracked in #439.

*URI:* ```Post /actuator/tenant-setup```

*Request:* Empty request body

*Response Status:* ```204 NoContent```
