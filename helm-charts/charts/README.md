# VAuthenticator Chart Values

This document describes the values for the `charts/vauthenticator` Helm chart.

The chart currently renders:

- `application`: the VAuthenticator authorization server
- optional Redis dependency when `in-namespace.redis.enabled=true`
- optional PostgreSQL dependency when `in-namespace.db.enabled=true`; PostgreSQL is
  the only persistence, so a datasource is always required

The management UI is not part of this chart. It is distributed by the separate
`charts/management-ui` chart — see
[`charts/management-ui/README.md`](management-ui/README.md).

## Development Commands

Run these commands from `helm-charts`:

```bash
helm dependency update charts/vauthenticator
helm lint charts/vauthenticator --set ingress.host=localhost --set application.datasource.url=jdbc:postgresql://localhost:5432/
helm template vauthenticator charts/vauthenticator --set ingress.host=localhost --set application.datasource.url=jdbc:postgresql://localhost:5432/
```

## Redis Dependency

```yaml
in-namespace:
  redis:
    enabled: true

redis:
  auth:
    enabled: true
    existingSecret: vauthenticator-redis
    existingSecretPasswordKey: redis-password
  replica:
    replicaCount: 1
```

| Name | Description | Default |
| --- | --- | --- |
| `in-namespace.redis.enabled` | Install the Bitnami Redis dependency in the release namespace. | `true` |
| `redis.*` | Values passed to the Bitnami Redis subchart. | See `values.yaml` |

Redis holds the login sessions, so whoever can write to it can log in as anyone: it asks for a password. The chart
generates it once in the Secret `vauthenticator-redis` and gives it to the authorization server.

**A Secret of your own:** name it in `redis.auth.existingSecret`, with its key, and the chart generates none. Do it with
`helm template` or a GitOps renderer such as Argo CD, where `lookup` sees no cluster and every render would generate a
new password.

**External Redis:** set `in-namespace.redis.enabled: false` and `application.redis.host`, and name the Secret with its
password in `application.redis.passwordSecret`. The connection is not encrypted (no TLS): keep it inside a network you trust.

## PostgreSQL Dependency

PostgreSQL is the only persistence (DynamoDB was removed in 0.10). The chart's
`spring.datasource` block (in the `application` ConfigMap) is always rendered and
requires `application.datasource.url` — rendering fails without it.

```yaml
in-namespace:
  db:
    enabled: true

postgresql:
  primary:
    initdb:
      scriptsConfigMap: vauthenticator-postgres-initdb

application:
  datasource:
    url: jdbc:postgresql://db.local.vauthenticator.com:5432/
    username: postgres
    password: postgres
```

| Name | Description | Default |
| --- | --- | --- |
| `in-namespace.db.enabled` | Install the Bitnami PostgreSQL dependency in the release namespace. | `true` |
| `postgresql.*` | Values passed to the Bitnami PostgreSQL subchart. | See `values.yaml` |
| `postgresql.primary.initdb.scriptsConfigMap` | Name of the ConfigMap the subchart mounts for `initdb` bootstrap scripts. Must match the ConfigMap the chart renders from `files/schema.sql`. | `vauthenticator-postgres-initdb` |
| `application.datasource.url` | JDBC URL for the Spring datasource. Required: rendering fails if unset. | `""` |
| `application.datasource.username` | Spring datasource username. | `""` |
| `application.datasource.password` | Spring datasource password. | `""` |

The chart ships `files/schema.sql`, the SQL schema used to bootstrap a fresh
PostgreSQL database (roles, groups, group-to-role mappings, etc.). It is rendered
into a `vauthenticator-postgres-initdb` ConfigMap and consumed by the PostgreSQL
subchart's `primary.initdb.scriptsConfigMap` on first startup.

## Kafka

The authorization server publishes its events on Kafka; the communication server, installed by the
`communication-server` chart, sends an email or SMS for the ones it knows (root `docs/adr/0003`). The identity server,
installed by the `identity-server` chart, publishes its own. By default this chart runs a
single-node Kafka in the namespace, on the official `apache/kafka` image, secured by default:

- clients reach only the `CLIENT` listener (port 9092), over TLS with a CA and certificate the chart generates, and
  authenticate with SASL PLAIN; the broker's own controller and inter-broker listeners bind to localhost only
- one user per server (`authserver`, `communicationserver`, `identityserver`) plus `admin`, with generated passwords
  in the Secret `vauthenticator-kafka-users`, one `<username>-password` key each
- ACLs: `authserver` writes `authorization-server-events` and `identityserver` writes `identity-server-events`;
  `communicationserver` may read both in the `vauthenticator-communication` group and write their `-dead-letter`
  topics (it does not subscribe to the identity server's yet);
  nothing else is allowed, and topics are never created on first use
- a post-install/post-upgrade Job creates the four topics (short retention: events carry codes and links) and the ACLs

```yaml
in-namespace:
  kafka:
    enabled: true
kafka:
  bootstrapServers: ""          # empty: the in-namespace Kafka
  eventChannel: authorization-server-events
  identityEventChannel: identity-server-events
  communicationServerGroup: vauthenticator-communication
  users:
    secretName: ""              # empty: vauthenticator-kafka-users
    authServer:
      username: authserver
    communicationServer:
      username: communicationserver
    identityServer:
      username: identityserver
  tls:
    caSecretName: ""            # empty: vauthenticator-kafka-tls
  inNamespace:
    image:
      repository: apache/kafka
      tag: "4.0.0"
    heapOpts: "-Xmx512m -Xms512m"
    persistence:
      size: 8Gi
    tls:
      validityDays: 3650
    topics:
      partitions: 3
      eventRetentionMs: 3600000       # 1h
      deadLetterRetentionMs: 86400000 # 24h
```

**Install order:** install this chart first, then the `communication-server` chart in the same namespace: it reads
`vauthenticator-kafka-users` (its password) and `vauthenticator-kafka-tls` (`ca.crt`) and connects to
`vauthenticator-kafka:9092`. The `identity-server` chart reads the same two Secrets. On a new tenant, run the
communication server's Tenant Setup before this chart's.

**Generated values survive upgrades:** the passwords, the CA and certificate and the Kafka cluster id are generated
once and read back with `lookup` on every upgrade. `lookup` sees no cluster under `helm template` or a GitOps
renderer such as Argo CD, which would then generate new ones on every render: there, create the Secrets
`vauthenticator-kafka-users`, `vauthenticator-kafka-tls` (`ca.crt`, `tls.crt`, `tls.key`) and
`vauthenticator-kafka-cluster` (`cluster-id`) yourself, or use an external Kafka.

**External Kafka:** set `in-namespace.kafka.enabled: false`, `kafka.bootstrapServers`, and point
`kafka.users.secretName` and `kafka.tls.caSecretName` at Secrets with the same keys. The broker must offer SASL PLAIN
over TLS on that address and grant the same ACLs; create yourself the `authorization-server-events` topic and its
dead letter, and only if you install the identity server, `identity-server-events` and its dead letter.

## AWS

```yaml
aws:
  region: xxxxxxxxx
  iamUser:
    accessKey: xxxxxxxxx
    secretKey: xxxxxxxxx
    enabled: false
  eks:
    serviceAccount:
      enabled: false
      iamRole:
        arn: arn:aws:iam::ACCOUNT_ID:role/IAM_ROLE_NAME
```

| Name | Description | Default |
| --- | --- | --- |
| `aws.region` | AWS region. | `xxxxxxxxx` |
| `aws.iamUser.enabled` | Use explicit AWS access key and secret key environment variables. Useful outside EKS. | `false` |
| `aws.iamUser.accessKey` | AWS access key when `aws.iamUser.enabled=true`. | `xxxxxxxxx` |
| `aws.iamUser.secretKey` | AWS secret key when `aws.iamUser.enabled=true`. | `xxxxxxxxx` |
| `aws.eks.serviceAccount.enabled` | Use a Kubernetes service account intended for EKS IAM role integration. | `false` |
| `aws.eks.serviceAccount.iamRole.arn` | IAM role ARN used by the service account template. | `arn:aws:iam::ACCOUNT_ID:role/IAM_ROLE_NAME` |

## Common Workload Values

These groups apply to the `application` workload.

### KEDA

```yaml
keda:
  enabled: false
  spec:
    minReplicaCount: 1
    maxReplicaCount: 1
    pollingInterval: 1
    cooldownPeriod: 300
  prometheus:
    serverAddress: ""
    metricName: ""
    threshold: ""
    query: ""
```

| Name | Description | Default |
| --- | --- | --- |
| `*.keda.enabled` | Render a KEDA `ScaledObject`. | `false` |
| `*.keda.spec.minReplicaCount` | Minimum replica count. | `1` |
| `*.keda.spec.maxReplicaCount` | Maximum replica count. | `1` |
| `*.keda.spec.pollingInterval` | Metric polling interval. | `1` |
| `*.keda.spec.cooldownPeriod` | Cooldown period after scaling. | `300` |
| `*.keda.prometheus.*` | Prometheus trigger settings. | empty |

### Pod, Service, Ingress, Image, Resources

```yaml
pod:
  probes:
    liveness:
      initialDelaySeconds: 10
      periodSeconds: 30
    rediness:
      initialDelaySeconds: 10
      periodSeconds: 30
  preStopSleepSeconds: 5
  terminationGracePeriodSeconds: 45
  dnsConfig:
    ndots: "1"

service:
  type: ClusterIP

ingress:
  host: "*"
  annotations: {}
  tls: {}
  enabled: true
  class: nginx

resources:
  requests:
    cpu: "256m"
    memory: "256Mi"
  limits:
    cpu: "512m"
    memory: "512Mi"

replicaCount: 1

image:
  repository: mrflick72/vauthenticator-k8s
  pullPolicy: Always
  tag: "latest"

lables: {}
selectorLabels:
  app: vauthenticator
podAnnotations: {}
```

| Name | Description | Default |
| --- | --- | --- |
| `*.pod.probes.liveness.*` | Liveness probe timing. | `10`, `30` |
| `*.pod.probes.rediness.*` | Readiness probe timing. The value name is currently spelled `rediness` in the chart API. | `10`, `30` |
| `*.pod.preStopSleepSeconds` | How long a pod that is being replaced keeps serving before it is told to stop, so that the gateway or ingress stops sending it requests first. Needs Kubernetes 1.30 or later: set `0`, which turns it off, on an older one. | `5` |
| `*.pod.terminationGracePeriodSeconds` | How long Kubernetes waits before it kills a pod that is stopping: the sleep above plus the up to 30 seconds the server takes to finish the requests in progress. | `45` |
| `*.pod.dnsConfig.ndots` | Pod DNS `ndots` option. Kept low so external hostnames (e.g. AWS service endpoints) resolve as absolute names instead of first being tried against inherited search domains, which can misresolve on networks whose upstream resolver answers unknown names under its search domain instead of returning NXDOMAIN. | `"1"` |
| `*.service.type` | Kubernetes service type. | `ClusterIP` |
| `*.ingress.host` | Ingress host. | `"*"` |
| `*.ingress.annotations` | Extra ingress annotations. | `{}` |
| `*.ingress.tls` | Ingress TLS block. | `{}` |
| `*.ingress.class` | Ingress class annotation value. | `nginx` |
| `*.ingress.enabled` | Present in defaults, but current templates always render Ingress resources. | `true` |
| `*.resources` | Container resource requests and limits. | See `values.yaml` |
| `*.replicaCount` | Deployment replica count. | `1` |
| `*.image.repository` | Container image repository. | workload-specific |
| `*.image.pullPolicy` | Container image pull policy. | `Always` |
| `*.image.tag` | Container image tag. | `latest` |
| `*.lables` | Extra pod labels. The value name is currently spelled `lables` in the chart API. | `{}` |
| `*.selectorLabels` | Selector labels used by Deployment and Service. Change with care. | workload-specific |
| `*.podAnnotations` | Extra pod annotations. | `{}` |

## Gateway API (Gateway + HTTPRoute)

Alternative to `ingress.enabled` for routing to the `application` workload via the
Kubernetes Gateway API. `gateway.enabled` renders a `Gateway` resource named after
the release; `httpRoute.enabled` renders an `HTTPRoute` bound to that `Gateway` via
`parentRefs`. Enable both together. `ingress.enabled` and `httpRoute.enabled` are
mutually exclusive — the chart fails to render if both are `true`.

To attach the `HTTPRoute` to a `Gateway` that already exists in the cluster (for example
a shared Traefik gateway), leave `gateway.enabled` `false` and list it in
`httpRoute.parentRefs`:

```yaml
httpRoute:
  enabled: true
  parentRefs:
    - name: traefik-gateway
      namespace: traefik
  hostnames:
    - auth.example.com
  rules:
    - matches:
        - path:
            type: PathPrefix
            value: /
```

```yaml
gateway:
  enabled: false

httpRoute:
  enabled: false
  gatewayClassName: traefik
  gatewayPort: 8443
  parentRefs: []
  hostnames: []
  tls: []
  annotations: {}
  rules: []
```

| Name | Description | Default |
| --- | --- | --- |
| `gateway.enabled` | Render the `Gateway` resource. | `false` |
| `httpRoute.enabled` | Render the `HTTPRoute` resource. Fails if `ingress.enabled` is also `true`. | `false` |
| `httpRoute.gatewayClassName` | `Gateway` spec `gatewayClassName`. | `traefik` |
| `httpRoute.gatewayPort` | Listener port on the `Gateway`. | `8443` |
| `httpRoute.parentRefs` | `Gateway`s the `HTTPRoute` attaches to, as `HTTPRoute` `parentRefs` entries. Empty means the `Gateway` rendered by `gateway.enabled`. | `[]` |
| `httpRoute.hostnames` | Hostnames for both the `Gateway` HTTPS listener and the `HTTPRoute`. | `[]` |
| `httpRoute.tls` | `certificateRefs` list (`- secretName: ...`) for the `Gateway`'s TLS listener. | `[]` |
| `httpRoute.annotations` | Extra `HTTPRoute` annotations. | `{}` |
| `httpRoute.rules` | `HTTPRoute` rule `matches` list; `backendRefs` is always the `application` Service on `application.server.port`. | `[]` |

## Authorization Server

```yaml
application:
  sessionTimeout: 24h
  profiles: kms
  masterKey: ACCOUNT_KMS_KEY
  baseUrl: http://application-example-host.com
  backChannelBaseUrl: http://vauthenticator:8080
  server:
    port: 8080
  redis:
    database: 0
    host: vauthenticator-redis-master.auth.svc.cluster.local
    passwordSecret:
      name: ""
      key: redis-password
```

| Name | Description | Default |
| --- | --- | --- |
| `application.sessionTimeout` | How long a login session lasts without activity, as a Spring duration. Sessions are in Redis: they are shared by the replicas and outlive a restart. | `24h` |
| `application.profiles` | Active Spring profiles: `kms` for AWS KMS key management, empty for plain-Java key management. | `kms` |
| `application.masterKey` | Master key identifier used by key management configuration. | `ACCOUNT_KMS_KEY` |
| `application.baseUrl` | Public authorization server base URL. | `http://application-example-host.com` |
| `application.backChannelBaseUrl` | Internal service URL used for back-channel calls. | `http://vauthenticator:8080` |
| `application.server.port` | Application container port. | `8080` |
| `application.redis.database` | Redis database index. | `0` |
| `application.redis.host` | Redis host. This host is also used by the current management UI template. | `vauthenticator-redis-master.auth.svc.cluster.local` |
| `application.redis.passwordSecret.name` / `.key` | The Secret with the password of an external Redis. Empty name: the in-namespace Redis's password, or none when it has none. | `""` / `redis-password` |

### Application AWS Endpoint Overrides

```yaml
application:
  aws:
    s3:
      endpointOverride:
    kms:
      endpointOverride:
    lambda:
      endpointOverride:
```

Use these values for LocalStack or non-default AWS endpoints.

### Lambda Token Enhancement

```yaml
application:
  lambda:
    aws:
      enabled: false
      functionName: vauthenticator-token-enhancer
      functionResultCacheTtl: 10s
```

| Name | Description | Default |
| --- | --- | --- |
| `application.lambda.aws.enabled` | Enable AWS Lambda-based token customization. | `false` |
| `application.lambda.aws.functionName` | Lambda function name invoked for token enhancement. | `vauthenticator-token-enhancer` |
| `application.lambda.aws.functionResultCacheTtl` | Cache TTL for Lambda invocation results, as a Spring duration. | `10s` |

### Password Policy

```yaml
application:
  password:
    history:
      evaluationLimit: 1
      maxHistoryAllowedSize: 3
    generatorCriteria:
      upperCaseCharactersSize: 2
      lowerCaseCharactersSize: 2
      specialCharactersSize: 2
      numberCharactersSize: 2
    policy:
      minSize: 1
      minSpecialSymbol: 1
      enablePasswordReusePrevention: true
    lifeCycle:
      cron: "0 0 * * * *"
```

| Key | Description | Default |
| --- | --- | --- |
| `application.password.lifeCycle.cron` | Spring cron expression (six fields, seconds first) for the password lifecycle job. | `"0 0 * * * *"` |

### Tenant Setup

`POST /actuator/tenant-setup` (management port 8081, not exposed by the Service) creates the first Administrator, the
management UI client app (`vauthenticator-management-ui`) and the communication server's client app
(`vauthenticator-communication-server`, which reads accounts for the Welcome Resend). Set them here to fit the installation; an empty value
is not rendered and the server's local default applies (`auth-server/docs/management.md`).

```yaml
application:
  tenantSetup:
    adminAccount:
      email: ops@acme.io
      firstName: Ops
      lastName: Team
      passwordSecret:
        name: vauthenticator-admin
        key: password
    managementUi:
      redirectUri: https://management.acme.io/callback
      allowedOrigin: https://management.acme.io
      postLogoutRedirectUri: https://management.acme.io/secure/admin/index
      logoutUri: https://management.acme.io/logout
```

| Key | Description | Default (empty) |
| --- | --- | --- |
| `application.tenantSetup.adminAccount.email` | The first Administrator's email, also its username. | `admin@email.com` |
| `application.tenantSetup.adminAccount.firstName` | First name. | `Admin` |
| `application.tenantSetup.adminAccount.lastName` | Last name. | empty |
| `application.tenantSetup.adminAccount.birthDate` | Birth date, `yyyy-MM-dd`. | not set |
| `application.tenantSetup.adminAccount.phone` | Phone, quoted, e.g. `"+39 333 1234567"`; an unquoted number fails the render. | not set |
| `application.tenantSetup.adminAccount.locale` | A language tag, e.g. `it-IT`. | not set |
| `application.tenantSetup.adminAccount.passwordSecret.name` | The Secret holding the password, created before installing; the Deployment passes it as `TENANT_SETUP_ADMIN_ACCOUNT_PASSWORD`, which the ConfigMap sets as `tenant-setup.admin-account.password`. Takes over `password`. | `secret!` |
| `application.tenantSetup.adminAccount.password` | The password, quoted, used when no Secret is named: the chart keeps it in its own Secret `<chart name>-tenant-setup-admin` (`vauthenticator-tenant-setup-admin`), never in the ConfigMap. It is still stored in the Helm release, like every value. | `secret!` |
| `application.tenantSetup.adminAccount.passwordSecret.key` | The key of the password in that Secret; empty means `password`. | `password` |
| `application.tenantSetup.managementUi.redirectUri` | The management UI's OAuth2 callback. | `http://local.management.vauthenticator.com:8085/callback` |
| `application.tenantSetup.managementUi.allowedOrigin` | The management UI's origin, for CORS. | `http://local.management.vauthenticator.com:8085` |
| `application.tenantSetup.managementUi.postLogoutRedirectUri` | Where the management UI lands after logout. | `http://local.management.vauthenticator.com:8085/secure/admin/index` |
| `application.tenantSetup.managementUi.logoutUri` | The management UI's logout URI. | `http://local.management.vauthenticator.com:8085/logout` |
| `application.tenantSetup.communicationServer.clientSecret.name` | The Secret holding the secret of `vauthenticator-communication-server`, created before installing; empty: the chart's own `vauthenticator-communication-server-client`, generated once and kept on upgrade (under `helm template` or Argo CD create it yourself, like the Kafka Secrets). The `communication-server` chart reads the same Secret. | `vauthenticator-communication-server-client` |
| `application.tenantSetup.communicationServer.clientSecret.key` | Its key in that Secret. | `client-secret` |

Each value falls back on its own default: an email with neither a password Secret nor a `password` creates that
account with `secret!`, and the install notes warn about it.
When you name a Secret, create it before installing, or the pod does not start:

```shell
kubectl -n <namespace> create secret generic vauthenticator-admin --from-literal=password='<password>'
```

The password policy applies to it, as on signup. Do not use `${` in it: Spring resolves `${...}` in the value as a
placeholder, so the account would get a different password. A birth date, phone or locale that does not parse stops the server at
startup, naming the property. Then, on a new tenant, after the communication server's Tenant Setup:

```shell
kubectl -n <namespace> port-forward deploy/vauthenticator 8081:8081
curl -X POST http://localhost:8081/actuator/tenant-setup
```

### Roles and Caches

```yaml
application:
  role:
    protectedFromDelete: ROLE_USER,VAUTHENTICATOR_ADMIN
  cache:
    account:
      enabled: false
      ttl: 1h
      name: account_cache
    role:
      enabled: false
      ttl: 1h
      name: role_cache
    clientApplication:
      enabled: false
      ttl: 1h
      name: client_application_cache
```

| Name | Description | Default |
| --- | --- | --- |
| `application.role.protectedFromDelete` | Comma-separated roles that cannot be deleted. | `ROLE_USER,VAUTHENTICATOR_ADMIN` |
| `application.cache.account.enabled` | Read accounts through a Redis cache. Every account write evicts it. | `false` |
| `application.cache.account.ttl` | Account cache TTL, as a Spring duration. | `1h` |
| `application.cache.account.name` | Account cache region name. | `account_cache` |
| `application.cache.role.enabled` | Read roles through a Redis cache. | `false` |
| `application.cache.role.ttl` | Role cache TTL, as a Spring duration. | `1h` |
| `application.cache.role.name` | Role cache region name. | `role_cache` |
| `application.cache.clientApplication.enabled` | Read client applications through a Redis cache. | `false` |
| `application.cache.clientApplication.ttl` | Client application cache TTL, as a Spring duration. | `1h` |
| `application.cache.clientApplication.name` | Client application cache region name. | `client_application_cache` |

### Failed-Login Lock

After `threshold` consecutive failed logins an account is locked for `duration`; the lock ends on its own at the next login attempt after that time. The failure count is kept in Redis. A threshold of `0` applies no new locks, but existing ones still expire. See `auth-server/docs/failed-login-lock.md`.

```yaml
application:
  login:
    failedLoginLock:
      threshold: 5
      duration: 1m
```

| Key | Description | Default |
| --- | --- | --- |
| `application.login.failedLoginLock.threshold` | Consecutive failed logins that lock the account; `0` turns new locks off. | `5` |
| `application.login.failedLoginLock.duration` | How long the lock lasts, and how long an idle failure count is kept, as a Spring duration. | `1m` |

### Tickets

A ticket is the one-time proof behind MFA enrollment, reset-password links and email-verification links. It is deleted when redeemed and cannot be redeemed after its TTL.

```yaml
application:
  ticket:
    ttl:
      mfaEnrollment: 5m
      resetPassword: 15m
      emailVerification: 24h
```

| Key | Description | Default |
| --- | --- | --- |
| `application.ticket.ttl.mfaEnrollment` | How long an MFA enrollment ticket can be associated, as a Spring duration. | `5m` |
| `application.ticket.ttl.resetPassword` | How long a reset-password link works, as a Spring duration. | `15m` |
| `application.ticket.ttl.emailVerification` | How long an email-verification link works, as a Spring duration. | `24h` |

### Telemetry

The server sends its traces, metrics and logs to an OpenTelemetry collector over OTLP/HTTP, once it has an address:

```yaml
application:
  telemetry:
    otlp:
      endpoint: http://otel-collector.observability:4318
      authorizationHeader: Authorization
      authorizationSecret:
        name: ""
        key: authorization
    tracing:
      samplingProbability: 1.0
```

| Key | Description | Default |
| --- | --- | --- |
| `application.telemetry.otlp.endpoint` | base address of an OpenTelemetry collector, over HTTP (port 4318, not gRPC); `/v1/traces`, `/v1/metrics` and `/v1/logs` are added. Empty: nothing is sent | `""` |
| `application.telemetry.otlp.authorizationSecret.name` / `.key` | the Secret holding the whole value of the header the collector authenticates with, e.g. `Bearer <token>`. Empty name: no header | `""` / `authorization` |
| `application.telemetry.otlp.authorizationHeader` | the name of that header | `Authorization` |
| `application.telemetry.tracing.samplingProbability` | the share of requests traced, from `0` to `1`. A request that arrives with a `traceparent` header follows its caller's choice | `1.0` |

Set the same values in the `communication-server` chart, so a trace goes on from a request to the email or SMS it causes, and in the `identity-server` chart if you install it.

An endpoint switches on the OpenTelemetry agent of the image. A pod then takes about twice as long to start, and more memory: the startup probe waits up to 5 minutes. Under the default limits both servers fit, but give them more if they are busy.

The agent decodes the header's value like a URL: in the Secret, write `+` as `%2B`, `%` as `%25` and `,` as `%2C`.

Traces hold no secrets and no personal data; the logs are sent as they are written, and can name a user (`platform/docs/telemetry.md`). `/actuator/prometheus` stays available, without its `lettuce_*` metrics while the agent is on.

#### From the browser

The server's pages can report page loads, clicks, API calls and uncaught errors from the visitor's browser, to a collector with a public address:

| Key | Description | Default |
| --- | --- | --- |
| `application.browserTelemetry.collectorUrl` | public base address of the collector; `/v1/traces` is added. It must allow the server's address (CORS). Empty: off | `""` |
| `application.browserTelemetry.samplingRate` | the share of traces sent, from `0` to `1`; uncaught errors are always sent. Keep it equal to `application.telemetry.tracing.samplingProbability` | `1.0` |
| `application.browserTelemetry.visitDomain` | turns on the visit id, which links the steps of a login or a password reset: the domain management-ui and the authorization server share, e.g. `example.com`, the same in both charts. Traces have the id as `session.id`. It sets the cookie `vauthenticator_visit` for 30 minutes; any consent is yours to ask. Needs `collectorUrl`. Empty: off | `""` |
| `application.browserTelemetry.ingestKey` | the Ingest Key, sent to the collector as `Authorization: Bearer <key>`, so that it can refuse other senders. Letters, digits, `-` and `_`. Not a secret: anyone who opens a page can read it. Empty: not sent | `""` |

The `management-ui` chart has the same values for its own pages. `platform/docs/telemetry.md` has what is sent, and what to put in front of a public collector.

### Documents, MFA, Assets, Events

```yaml
application:
  documentRepository:
    engine: s3
    bucketName: test
    fsBasePath: dist
    documentType:
      staticAsset:
        cacheName:
        cacheTtl: 1m
    fileSystem:
      existingClaim: ""
  mfa:
    otp:
      otpLength: 6
      otpTimeToLiveInSeconds: 30
  assetServer:
    onS3:
      bundleVersion: ""
    baseUrl: http://localhost:8080
  events:
    enableLoggerConsumer: false
```

With `documentRepository.engine: file-system`, the chart mounts a volume at `documentRepository.fsBasePath`, which must then be an absolute path (the chart fails to render otherwise). The container runs as a non-root user that cannot create directories outside a mounted volume, and `POST /actuator/tenant-setup` writes the Default Pages there. The email and SMS templates are the communication server's, in its own storage (`communication-server/README.md`).

| Key | Description | Default |
| --- | --- | --- |
| `application.documentRepository.fileSystem.existingClaim` | PersistentVolumeClaim mounted at `fsBasePath` for the file-system engine. Empty means an `emptyDir`: documents are lost when the pod is replaced, and every replica has its own copy. | `""` |
