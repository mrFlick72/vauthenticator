---
layout: ../../layouts/DocsLayout.astro
title: Kubernetes & Helm
description: Explore the separate Helm charts for the authorization server, identity server, communication server, and management UI.
section: Get started · Kubernetes
---

## Four application charts

The chart repository includes one chart for each application, with its own configuration values:

- `vauthenticator`: the authorization server
- `communication-server`: the server that sends the emails and SMS
- `identity-server`: the server that owns accounts, passwords, roles and groups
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
3. Create the identity server's own PostgreSQL database and load its schema: the chart does neither. The [identity server chart configuration](https://github.com/mrFlick72/vauthenticator/blob/main/helm-charts/charts/identity-server/README.md#database) has the commands.
4. Install the `identity-server` chart in the same namespace, with the values below.
5. Install the `management-ui` chart, with the public addresses of the communication server in `application.communicationBaseUrl` and of the identity server in `application.identityBaseUrl`.

These are the values the `identity-server` chart needs:

```yaml
application:
  datasource:
    url: jdbc:postgresql://postgres:5432/identity
    credentialsSecret:
      name: identity-database
  authorizationServer:
    baseUrl: http://vauthenticator:8080
  frontChannelBaseUrl: https://auth.example.com
  cors:
    allowedOrigins:
      - https://management.example.com
ingress:
  host: identity.example.com
```

`frontChannelBaseUrl` is the public address of the authorization server, where the links in the emails lead. The authorization server finds the identity server at `http://identity-server:8080`; for another address set `application.identityServer.baseUrl` in the `vauthenticator` and `communication-server` charts.

`allowedOrigins` lists every browser application that calls the server's API, not only the management UI: the allowed origins of your client applications count on the authorization server only. The same goes for the communication server's list.

The authorization server sends the identity server the passwords people type, over HTTP by default. Keep that traffic inside a network you trust, or encrypt it with an `https` address or a service mesh, and turn on `networkPolicy.enabled` in the `identity-server` chart, with the sources it may be called from.

To use your own Kafka, turn off `in-namespace.kafka.enabled` and set the connection in the three server charts. The [authorization server chart configuration](https://github.com/mrFlick72/vauthenticator/blob/main/helm-charts/charts/README.md#kafka) lists what the broker must offer.

## First administrator and management UI addresses

The identity server's tenant setup creates the first administrator account. Set its values in the `identity-server` chart before you run it:

```yaml
application:
  tenantSetup:
    adminAccount:
      email: admin@example.com
      passwordSecret:
        name: my-admin-password
        key: password
```

The authorization server's registers the management UI, and the communication server as a client that can read accounts, which it needs to resend welcome emails. Set the management UI's addresses in the `vauthenticator` chart:

```yaml
application:
  tenantSetup:
    managementUi:
      redirectUri: https://management.example.com/callback
      allowedOrigin: https://management.example.com
      postLogoutRedirectUri: https://management.example.com/secure/admin/index
      logoutUri: https://management.example.com/logout
```

Create the Secret with the password before installing. Without a password the account gets a publicly documented default, and without the addresses the management UI is registered for the local environment only.

## After installing

A new installation has no accounts, keys, templates or pages yet. Each server has its own tenant setup, on its management port (`8081`), which is not exposed outside the cluster. Run each one once, in this order: communication server, identity server, authorization server. The first administrator is sent a welcome email, which needs the templates in place.

Forward the communication server's port in one terminal:

```sh
kubectl port-forward deploy/communication-server 8081:8081
```

Then run its tenant setup in another:

```sh
curl -X POST http://localhost:8081/actuator/tenant-setup
```

It saves the default email and SMS templates. Stop the port-forward, then do the same for the identity server, which creates the default roles and the first administrator account:

```sh
kubectl port-forward deploy/identity-server 8081:8081
```

```sh
curl -X POST http://localhost:8081/actuator/tenant-setup
```

Stop it again, and finish with the authorization server:

```sh
kubectl port-forward deploy/vauthenticator 8081:8081
```

```sh
curl -X POST http://localhost:8081/actuator/tenant-setup
```

It creates the first client applications, the signing keys, and the default sign-in, MFA, signup, password and error pages.

Run them on a new installation only. Running them again replaces the templates and pages you have edited, resets the administrator client application's secret and the management UI's registered addresses, and can create another administrator.

## Documents

The authorization server and the communication server each have a document store, an S3 bucket or a directory with the file-system engine: the first keeps the pages there, the second the email and SMS templates. The identity server has none. With the file-system engine, their charts mount a volume at the configured path, which must be absolute. By default it is an `emptyDir`, so its documents are lost when the pod is replaced; name a PersistentVolumeClaim in the chart values to keep them.

## Routing

Each chart can publish its service through an Ingress or through the Gateway API, with an HTTPRoute attached to a Gateway the chart creates. The communication server and the identity server need a public address too, because the management UI calls their APIs from the browser. Give the identity server a host of its own: its chart routes only `/api`, and the API the authorization server calls stays inside the cluster.

The authorization server chart's HTTPRoute can also attach to a Gateway already in your cluster, such as a shared Traefik gateway.

## Updates without failed requests

When a pod is replaced, the old one keeps serving for 5 more seconds, so that your gateway or ingress stops sending it requests before it stops. Set `pod.preStopSleepSeconds` in each chart to change it. It needs Kubernetes 1.30 or later: on an older one set it to `0`, which turns it off.

## Telemetry

The server charts can send traces, metrics and logs to an OpenTelemetry collector, over HTTP. Set the same values in the `vauthenticator`, `identity-server` and `communication-server` charts:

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

In 0.11 the accounts, passwords, roles and groups move to the identity server and its own database. Nobody can sign in during the upgrade, so plan a stop.

**Follow the [upgrade guide](https://github.com/mrFlick72/vauthenticator/blob/main/identity-server/docs/upgrade-0.11.md)**: it has the whole upgrade in order, with the script that copies the accounts, the checks, and how to go back. Do not run any tenant setup on an existing installation.

What changes for you:

- **Identity server:** install the `identity-server` chart, with a database and a public host of its own. Set the same password algorithm as the authorization server's.
- **Kafka and the communication server:** both are now needed to send emails and SMS. The `vauthenticator` chart runs Kafka by default; install the `communication-server` chart next to it, after copying the `email/` and `sms/` folders from the authorization server's document store to the communication server's.
- **Chart values:** the password policy and history, password lifecycle schedule (`application.password.lifeCycle.cron`), failed-login lock, link lifetime, protected role, account cache and role cache values move from the `vauthenticator` chart to the `identity-server` chart, and the email values to the `communication-server` chart. `application.password.generatorCriteria` stays in the `vauthenticator` chart. Pass your values with `-f` or `--reset-then-reuse-values`: `--reuse-values` stops the upgrade. The `management-ui` chart requires `application.communicationBaseUrl` and `application.identityBaseUrl`.
- **APIs:** those of accounts, roles, groups and password lifecycle rules move to the identity server, and the template APIs and `/api/sign-up/welcome` to the communication server, with the same paths and scopes. Point your integrations at the new addresses, and add the origin of every browser application that calls them to `application.cors.allowedOrigins` of the chart that serves them.
- **Account holders:** everyone signs in once, because sessions are now stored in Redis, and links in emails sent before the upgrade stop working. The session cookie is `SESSION` instead of `JSESSIONID`, so change any ingress or firewall rule that names it.
- **Redis:** the one the `vauthenticator` chart installs now asks for a password, which the chart generates. With Argo CD, or for a Redis of your own, name a Secret with the password in the chart values.
- **Welcome emails:** the communication server resends them as the client `vauthenticator-communication-server`, which the tenant setup creates only on a new installation. Register it yourself in the management UI, as the upgrade notes describe, with the secret the `vauthenticator` chart generated.
- **Email-verification subject:** the message now uses its own subject, `verificationEMailSubject`, instead of the welcome one.
- **Kubernetes:** the charts need 1.30 or later, unless you set `pod.preStopSleepSeconds` to `0`.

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
- [Identity server chart configuration](https://github.com/mrFlick72/vauthenticator/blob/main/helm-charts/charts/identity-server/README.md).
- [Communication server chart configuration](https://github.com/mrFlick72/vauthenticator/blob/main/helm-charts/charts/communication-server/README.md).
- [Management UI chart configuration](https://github.com/mrFlick72/vauthenticator/blob/main/helm-charts/charts/management-ui/README.md).

Begin with the [local setup](../local/) if you are evaluating the project for the first time.
