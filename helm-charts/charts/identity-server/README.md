# VAuthenticator Identity Server Chart

Deploys the identity server (`identity-server/` in this repository), which owns the accounts, passwords, roles and
groups of a tenant (root `docs/adr/0006`). The authorization server asks it at every login, the management UI and the
communication server read accounts from it: an installation needs it. See `identity-server/README.md` for
its API and `identity-server/docs/management.md` for its management endpoints.

## What it needs

- **A database of its own**, PostgreSQL, which the chart does not create.
- **Redis**, required: it keeps the counts of failed logins. The account and role caches on it are off by default.
- **Kafka**, for its events on the topic `identity-server-events`.
- **The authorization server**, whose keys verify the tokens of the API's callers. The server starts without it.

## Install order

1. the `vauthenticator` chart, installed or upgraded: by default it runs Redis and Kafka and creates their Secrets,
   the password of this server's Kafka user included
2. the `communication-server` chart, in the same namespace: it sends the emails and SMS
3. the database and its schema, then the Secret with its user and password
4. this chart, in the same namespace
5. on a new tenant only, the Tenant Setups, in this order: communication server, identity server, authorization server

## Database

To upgrade from 0.10 follow `identity-server/docs/upgrade-0.11.md`: it creates the database, but leaves the schema to the
copy of the accounts.

Create a database named `identity`, owned by the user of this server, and load into it, as that user, the schema of the
release you install, `identity-server/src/main/resources/data/schema.sql`: the server does not create its tables.

```bash
createuser -h <host> -U <admin user> --pwprompt <user of this server>
createdb -h <host> -U <admin user> --owner <user of this server> identity
psql -h <host> -U <user of this server> -d identity -v ON_ERROR_STOP=1 -f schema.sql

kubectl -n <namespace> create secret generic identity-database \
  --from-literal=username='<user>' --from-literal=password='<password>'
```

For the PostgreSQL the `vauthenticator` chart runs in the namespace (a release named `vauthenticator`), the admin user
is `postgres` and `<host>` is `localhost` while this runs in another terminal:

```bash
kubectl -n <namespace> port-forward svc/vauthenticator-postgresql 5432:5432
```

The admin password, asked by `createuser` and `createdb`, is in the Secret the subchart creates:

```bash
kubectl -n <namespace> get secret vauthenticator-postgresql -o jsonpath='{.data.postgres-password}' | base64 -d
```

The server then reaches it at `jdbc:postgresql://vauthenticator-postgresql:5432/identity`.

**A pod that is Ready does not mean the schema is loaded:** its health check only connects. Check that the tables are
listed:

```bash
psql -h <host> -U <user of this server> -d identity -c '\dt'
```

## Install

```bash
helm install identity charts/identity-server --namespace <namespace> \
  --set application.datasource.url=jdbc:postgresql://postgres:5432/identity \
  --set application.datasource.credentialsSecret.name=identity-database \
  --set application.authorizationServer.baseUrl=http://vauthenticator:8080 \
  --set application.frontChannelBaseUrl=https://auth.example.com \
  --set 'application.cors.allowedOrigins[0]=https://management.example.com' \
  --set ingress.host=identity.example.com
```

## What is reachable from where

The Ingress and the HTTPRoute route `/api` only, and this is not configurable: `/internal` is the API the authorization
server calls, so it is reached through the Service only.

Give this Ingress, or HTTPRoute, a host of its own: on the authorization server's host it would take that host's whole
`/api`. So `ingress.host`, or `httpRoute.hostnames`, is required; `*` alone says you want every host.

The management port, 8081, has no authentication and is in no Service, Ingress or HTTPRoute. **Never expose it outside
the cluster.**

The authorization server's calls carry the passwords people type, and the Service speaks plain HTTP: keep them inside a
network you trust, or encrypt them with a service mesh or an `https` address in the `vauthenticator` chart's
`application.identityServer.baseUrl`, and turn on the NetworkPolicy below.

### NetworkPolicy

Off by default. When on, the pod accepts only the sources named, separately for the two ports; a port with no sources
is closed. Your cluster's network plugin must enforce NetworkPolicies. Allow:

- on the API port: the authorization server, the communication server and the ingress controller (or gateway);
- on the management port: the metrics collector, and whatever runs the Tenant Setup from another pod. Whoever reaches
  this port can create an Administrator. `kubectl port-forward` needs no entry with the usual network plugins.

```yaml
networkPolicy:
  enabled: true
  api:
    from:
      - podSelector:
          matchLabels:
            app: vauthenticator
      - podSelector:
          matchLabels:
            app: vauthenticator-communication
      - namespaceSelector:
          matchLabels:
            kubernetes.io/metadata.name: ingress-nginx
  management:
    from:
      - namespaceSelector:
          matchLabels:
            kubernetes.io/metadata.name: monitoring
```

## Tenant Setup

It creates the roles `ROLE_USER` and `VAUTHENTICATOR_ADMIN` and the first Administrator. **Run it on a new tenant only,
never on a database that already has accounts.** On an existing installation do not run it: its accounts are copied in
from the authorization server's database, see `identity-server/docs/upgrade-0.11.md`.

```bash
kubectl -n <namespace> port-forward deploy/identity-server 8081:8081
curl -X POST http://localhost:8081/actuator/tenant-setup
```

Without `application.tenantSetup.adminAccount` values the first Administrator is `admin@email.com` with the documented
default password `secret!`: set them before the setup on a real tenant. The pod reads the password when it starts: if you
change only that, run `kubectl rollout restart deploy/identity-server` before the setup. A password Secret of your own must
exist before installing:

```bash
kubectl -n <namespace> create secret generic identity-admin --from-literal=password='<password>'
```

The password policy applies to it. Do not use `${` in it, nor in the database password: Spring resolves `${...}` as a
placeholder.

The expired Tickets are removed by `POST /actuator/database-clean-up` on the same port; nothing runs it on a schedule.

## Sizing

A password check is slow and costly on purpose, so that a stolen hash is hard to guess. Size the pod by the logins that
arrive at the same time, and add replicas (`replicaCount`) for more of them.

- **CPU**, with either algorithm: checks above the CPU limit queue, and every login waits for those before it.
- **Memory**, with `argon2`: each check in progress needs about 16 MiB of heap. The heap may take
  `application.jvm.maxRamPercentage` of the memory limit, so about 600 MiB of the default 1 GiB: enough for some tens of
  checks at once, not for hundreds. Raise the limit for more, or the server runs out of memory.

  The checks that can arrive at once are `application.identityServer.maxConcurrentSlowCalls` of the `vauthenticator`
  chart (`30`) times the replicas of the authorization server. One replica needs 480 MiB and fits the default; for more,
  raise the memory limit of each pod or lower `maxConcurrentSlowCalls`.

The chart sets `JAVA_TOOL_OPTIONS`, so the one of an image built on this one is replaced: its options are lost.

## Redis

The defaults are the `vauthenticator` chart's Redis, for a release named `vauthenticator`: the host
`vauthenticator-redis-master`, with the password of its Secret `vauthenticator-redis`. For another Redis set
`application.redis.host` and name the Secret with its password in `application.redis.passwordSecret`; an empty name
means Redis asks for none. The connection is not encrypted (no TLS): keep it inside a network you trust.

## Kafka

```yaml
kafka:
  bootstrapServers: vauthenticator-kafka:9092
  eventChannel: identity-server-events
  username: identityserver
  passwordSecret:
    name: vauthenticator-kafka-users
    key: identityserver-password
  caSecret:
    name: vauthenticator-kafka-tls
    key: ca.crt
```

The connection is always SASL PLAIN over TLS, trusting `ca.crt`. The names match the `vauthenticator` chart's defaults;
change them together with its `kafka.*` values, or point them at an external Kafka, which needs the topics
`identity-server-events` and `identity-server-events-dead-letter` and their ACLs (`charts/README.md`, "Kafka").

## Copying your settings

The keys under `application.password`, `application.login`, `application.ticket`, `application.role` and
`application.tenantSetup.adminAccount` were the `vauthenticator` chart's: copy your values.
`application.password.encoder` is the exception: that chart has no such value, and this one must name the algorithm the
authorization server uses. Do not copy the cache names: on a shared
Redis each server would read what the other cached.

## Values

| Key | Description | Default |
| --- | --- | --- |
| `image.repository` / `image.tag` / `image.pullPolicy` | the identity server image | `mrflick72/vauthenticator-identity-k8s` / `latest` / `Always` |
| `imagePullSecrets`, `replicaCount`, `labels`, `selectorLabels` | as in the other charts | see `values.yaml` |
| `resources` | see "Sizing" | `500m` / `512Mi` requested, `2` / `1Gi` at most |
| `service.type` / `service.port` | the API port the Service exposes | `ClusterIP` / `8080` |
| `ingress.enabled` / `ingress.host` / `ingress.class` / `ingress.annotations` / `ingress.tls` | Ingress for `/api`. The host is **required** with the Ingress; `*` means every host | on / `""` / `nginx` |
| `gateway.enabled`, `httpRoute.*` | Gateway API routing of `/api`, as in the other charts; `ingress.enabled` and `httpRoute.enabled` are exclusive. `httpRoute.hostnames` is **required** with the HTTPRoute; `["*"]` means every host | off |
| `networkPolicy.enabled` / `networkPolicy.api.from` / `networkPolicy.management.from` | see above; the `from` entries are NetworkPolicy peers | `false` / `[]` / `[]` |
| `pod.probes.liveness.*` / `pod.probes.readiness.*` | probe timing (`initialDelaySeconds`, `periodSeconds`, `timeoutSeconds`); a startup probe waits up to 5 minutes | `20`, `30`, `5` |
| `pod.preStopSleepSeconds` | how long a pod that is being replaced keeps serving before it is told to stop. Needs Kubernetes 1.30 or later: set `0` on an older one | `5` |
| `pod.terminationGracePeriodSeconds` | how long Kubernetes waits before it kills a pod that is stopping | `45` |
| `pod.podAnnotations` / `pod.dnsConfig.ndots` | pod annotations; the DNS `ndots` option, low so external names resolve as absolute first | `{}` / `"1"` |
| `kafka.*` | see "Kafka" | |
| `application.server.port` | the API container port | `8080` |
| `application.jvm.maxRamPercentage` | the share of the memory limit the heap may take, rendered in `JAVA_TOOL_OPTIONS`; see "Sizing" | `60` |
| `application.datasource.url` | **required**: JDBC URL of the identity database | `""` |
| `application.datasource.credentialsSecret.name` / `.usernameKey` / `.passwordKey` | **required** name: your Secret with the database user and password | `""` / `username` / `password` |
| `application.redis.database` / `.host` | Redis | `0` / `vauthenticator-redis-master` |
| `application.redis.passwordSecret.name` / `.key` | the Secret with the Redis password; empty name: none | `vauthenticator-redis` / `redis-password` |
| `application.authorizationServer.baseUrl` | **required**: the authorization server inside the cluster; `/oauth2/jwks` is read there | `""` |
| `application.frontChannelBaseUrl` | **required**: the public address of the authorization server's pages, for the verification and reset links | `""` |
| `application.cors.allowedOrigins` | **required**: browser origins allowed to call the API: the management UI's, and those of every other browser app that calls it. The allowed origins of the client apps do not count here | `[]` |
| `application.role.protectedFromDelete` | roles that cannot be deleted, comma-separated or a list | `ROLE_USER,VAUTHENTICATOR_ADMIN` |
| `application.cache.account.enabled` / `.ttl` / `.name` | Redis cache of the accounts, without passwords | `false` / `1h` / `identity_account_cache` |
| `application.cache.role.enabled` / `.ttl` / `.name` | Redis cache of the roles | `false` / `1h` / `identity_role_cache` |
| `application.password.encoder` | `bcrypt` or `argon2` | `bcrypt` |
| `application.password.history.evaluationLimit` / `.maxHistoryAllowedSize` | how many past passwords are refused / kept | `1` / `3` |
| `application.password.policy.minSize` / `.minSpecialSymbol` / `.enablePasswordReusePrevention` | the password policy | `1` / `1` / `true` |
| `application.password.lifeCycle.cron` | when the password lifecycle rules are evaluated (six fields, seconds first) | `0 0 * * * *` |
| `application.login.failedLoginLock.threshold` / `.duration` | consecutive failed logins that lock an account (`0`: no new locks) / for how long | `5` / `1m` |
| `application.ticket.ttl.resetPassword` / `.emailVerification` | how long the links work | `15m` / `24h` |
| `application.events.enableLoggerConsumer` | writes every event to the log, with its username | `false` |
| `application.tenantSetup.adminAccount.email` / `.firstName` / `.lastName` | the first Administrator; empty: the server's default | `admin@email.com` / `Admin` / empty |
| `application.tenantSetup.adminAccount.birthDate` / `.phone` / `.locale` | `yyyy-MM-dd` / quoted, e.g. `"+39 333 1234567"` / a language tag | not set |
| `application.tenantSetup.adminAccount.passwordSecret.name` / `.key` | your Secret with the password; takes over `password` | `""` / `password` |
| `application.tenantSetup.adminAccount.password` | the password, quoted, used without a Secret: kept in the Secret `identity-server-tenant-setup-admin`, and in the Helm release like every value | `secret!` |
| `application.telemetry.otlp.endpoint` | base address of an OpenTelemetry collector, over HTTP (port 4318, not gRPC). Empty: nothing is sent | `""` |
| `application.telemetry.otlp.authorizationSecret.name` / `.key` | the Secret holding the whole value of the header the collector authenticates with. Empty name: no header | `""` / `authorization` |
| `application.telemetry.otlp.authorizationHeader` | the name of that header | `Authorization` |
| `application.telemetry.tracing.samplingProbability` | the share of requests traced, from `0` to `1` | `1.0` |
