---
layout: ../../layouts/DocsLayout.astro
title: Kubernetes & Helm
description: Explore the separate Helm charts for the authorization server, communication server, and management UI.
section: Get started · Kubernetes
---

## Three application charts

The chart repository includes one chart for each application, with its own configuration values:

- `vauthenticator`: the authorization server
- `communication-server`: the server that sends the emails and SMS
- `management-ui`: the management UI

## Add the chart repository

```sh
helm repo add vauthenticator https://mrflick72.github.io/vauthenticator
helm repo update
helm search repo vauthenticator
```

This lists the available charts. A working deployment also needs server infrastructure and profile configuration, management UI runtime settings, and your cluster's networking configuration.

## Install order

1. Install the `vauthenticator` chart. By default it also runs a single-node Kafka, secured with TLS, passwords and access rules, and generates its credentials.
2. Install the `communication-server` chart in the same namespace. By default it connects to that Kafka with those credentials, and to the authorization server with the client secret the `vauthenticator` chart generates for it. Set your SMTP server, the sender address and subjects, the storage for the templates, and the management UI's address in `application.cors.allowedOrigins`.
3. Install the `management-ui` chart, with the communication server's public address in `application.communicationBaseUrl`.

To use your own Kafka, turn off `in-namespace.kafka.enabled` and set the connection in both charts. The [authorization server chart configuration](https://github.com/mrFlick72/vauthenticator/blob/main/helm-charts/charts/README.md#kafka) lists what the broker must offer.

## First administrator and management UI addresses

The tenant setup creates the first administrator account, registers the management UI, and registers the communication server as a client that can read accounts, which it needs to resend welcome emails. Set their values in the `vauthenticator` chart before you run it:

```yaml
application:
  tenantSetup:
    adminAccount:
      email: admin@example.com
      passwordSecret:
        name: my-admin-password
        key: password
    managementUi:
      redirectUri: https://management.example.com/callback
      allowedOrigin: https://management.example.com
      postLogoutRedirectUri: https://management.example.com/secure/admin/index
      logoutUri: https://management.example.com/logout
```

Create the Secret with the password before installing. Without a password the account gets a publicly documented default, and without the addresses the management UI is registered for the local environment only.

## After installing

A new installation has no accounts, keys, templates or pages yet. Each server has its own tenant setup, on its management port (`8081`), which is not exposed outside the cluster. Run each one once, the communication server's first: the first accounts are sent emails, which need the templates in place.

Forward the communication server's port in one terminal:

```sh
kubectl port-forward deploy/communication-server 8081:8081
```

Then run its tenant setup in another:

```sh
curl -X POST http://localhost:8081/actuator/tenant-setup
```

It saves the default email and SMS templates. Stop the port-forward, then do the same for the authorization server:

```sh
kubectl port-forward deploy/vauthenticator 8081:8081
```

```sh
curl -X POST http://localhost:8081/actuator/tenant-setup
```

It creates the first administrator account and client applications, the signing keys, and the default sign-in, MFA, signup, password and error pages.

Run both on a new installation only. Running them again replaces the templates and pages you have edited, and resets the administrator client application's secret and the management UI's registered addresses.

## Documents

Each server has its own document store, an S3 bucket or a directory with the file-system engine: the authorization server keeps the pages there, the communication server the email and SMS templates. With the file-system engine, each chart mounts a volume at the configured path, which must be absolute. By default it is an `emptyDir`, so its documents are lost when the pod is replaced; name a PersistentVolumeClaim in the chart values to keep them.

## Routing

Each chart can publish its service through an Ingress or through the Gateway API, with an HTTPRoute attached to a Gateway the chart creates. The communication server needs a public address too, because the management UI calls its template APIs from the browser.

The authorization server chart's HTTPRoute can also attach to a Gateway already in your cluster, such as a shared Traefik gateway.

## Updates without failed requests

When a pod is replaced, the old one keeps serving for 5 more seconds, so that your gateway or ingress stops sending it requests before it stops. Set `pod.preStopSleepSeconds` in each chart to change it. It needs Kubernetes 1.30 or later: on an older one set it to `0`, which turns it off.

## Telemetry

Both server charts can send traces, metrics and logs to an OpenTelemetry collector, over HTTP. Set the same values in the `vauthenticator` and `communication-server` charts:

```yaml
application:
  telemetry:
    otlp:
      endpoint: http://otel-collector.observability:4318
      authorizationSecret:
        name: my-collector-credentials
        key: authorization
```

The Secret holds the whole value of the `Authorization` header; leave it out if your collector asks for none. Without an endpoint nothing is sent.

The OpenTelemetry agent that sends them makes a pod slower to start and uses more memory, so check your limits. The Prometheus endpoint, `/actuator/prometheus` on the management port, stays available; the metrics sent to a collector have names of their own.

The sign-in pages and the management UI can report from the browser too, to a collector with a public address. Set the same values in the `vauthenticator` and `management-ui` charts:

```yaml
application:
  browserTelemetry:
    collectorUrl: https://collector.example.com
```

Anyone can reach that collector: keep it apart from the servers' one, behind a rate limit, and let it answer CORS requests from both addresses.

To let the collector refuse senders that never opened your pages, choose an Ingest Key of letters, digits, `-` and `_`, and set it in the same two charts:

```yaml
application:
  browserTelemetry:
    collectorUrl: https://collector.example.com
    ingestKey: my-ingest-key
```

The pages send it as `Authorization: Bearer my-ingest-key`. An OpenTelemetry Collector checks it with its `bearertokenauth` extension:

```yaml
extensions:
  bearertokenauth:
    tokens: [my-ingest-key]
receivers:
  otlp:
    protocols:
      http:
        endpoint: 0.0.0.0:4318
        auth:
          authenticator: bearertokenauth
        cors:
          allowed_origins: [https://auth.example.com, https://admin.example.com]
          allowed_headers: [Authorization, Content-Type]
service:
  extensions: [bearertokenauth]
```

The key is not a secret: anyone who opens a page can read it, so keep the rate limit. To replace it, add the new key to `tokens`, set it in both charts, and remove the old one a day later. The telemetry guide below has the order to turn it on in.

To follow a whole login or password reset with one search, also set `visitDomain`, in the same two charts, to the domain both sites share:

```yaml
application:
  browserTelemetry:
    collectorUrl: https://collector.example.com
    visitDomain: example.com
```

It adds a cookie with a random id that lasts 30 minutes, and traces have the id as `session.id`. It is off by default, and any consent the cookie needs is yours to ask.

[Read the telemetry guide](https://github.com/mrFlick72/vauthenticator/blob/main/platform/docs/telemetry.md).

## Upgrading from 0.10

- The authorization server now needs Kafka and the communication server to send emails and SMS. The `vauthenticator` chart runs Kafka by default; install the `communication-server` chart next to it.
- Copy the `email/` and `sms/` folders, as they are, from the authorization server's document store to the communication server's. Do not run the tenant setups on an existing installation.
- Move the `application.emailProvider` and `application.email` values from the `vauthenticator` chart to the `communication-server` chart. The email-verification message now uses its own subject, `verificationEMailSubject`, instead of the welcome one.
- Set `application.communicationBaseUrl`, now required, in the `management-ui` chart, and the management UI's address in `application.cors.allowedOrigins` in the `communication-server` chart.
- Everyone is asked to sign in once: login sessions are now stored in Redis, shared by all replicas. The session cookie is `SESSION` instead of `JSESSIONID`, so change any ingress or firewall rule that names it.
- The Redis the `vauthenticator` chart installs now asks for a password, which the chart generates and gives to the authorization server. With Argo CD, or for a Redis of your own, name a Secret with the password in the chart values.
- The charts need Kubernetes 1.30 or later, unless you set `pod.preStopSleepSeconds` to `0`.
- The template APIs, `/api/email-template` and `/api/sms-template`, and the welcome email resend, `/api/sign-up/welcome`, moved to the communication server with the same paths and scopes. Point your integrations at its address.
- The communication server resends welcome emails as the client `vauthenticator-communication-server`, which the tenant setup creates only on a new installation. On an existing one, register it yourself in the management UI, as the upgrade notes describe, with the secret the `vauthenticator` chart generated.

[Read the 0.11 upgrade notes](https://github.com/mrFlick72/vauthenticator/blob/main/changelog/0.11.md#warning-upgrade-notes), which also cover installations without the charts, your own Kafka, and Argo CD.

## Upgrading from 0.9

Follow these steps as well as the ones above.


- The database schema is applied to an empty database only. Run the SQL in the 0.10 upgrade notes on your PostgreSQL database before upgrading.
- DynamoDB is no longer supported and its data is not migrated. Its chart values are removed, the caches have their own values and are off by default, and the default profile is `kms`.
- The tenant setup is not for an existing installation. Save the new SMS template through the management UI, and upload the default pages to the document store.

[Read the 0.10 upgrade notes](https://github.com/mrFlick72/vauthenticator/blob/main/changelog/0.10.md#warning-upgrade-notes).

## Configuration references

- [Chart repository overview](https://github.com/mrFlick72/vauthenticator/blob/main/helm-charts/README.md).
- [Authorization server chart configuration](https://github.com/mrFlick72/vauthenticator/blob/main/helm-charts/charts/README.md).
- [Communication server chart configuration](https://github.com/mrFlick72/vauthenticator/blob/main/helm-charts/charts/communication-server/README.md).
- [Management UI chart configuration](https://github.com/mrFlick72/vauthenticator/blob/main/helm-charts/charts/management-ui/README.md).

Begin with the [local setup](../local/) if you are evaluating the project for the first time.
