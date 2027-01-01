# management-ui Chart Values

This document describes the values for the `charts/management-ui` Helm chart.

The chart deploys the VAuthenticator management UI (a static React SPA) as a `ClusterIP`
Service and Deployment, with an optional Ingress and an optional Gateway API `HTTPRoute`
for external access. The image is built from the `management-ui` project's `Dockerfile`:
an nginx container serving the built SPA, plus a `GET /config.json` static file generated
at container start from this chart's `application.*` values (see "Application
Configuration" below). See `management-ui/AGENTS.md` and
`management-ui/docker/default.conf.template` for the serving contract this chart
configures.

## Development Commands

Run these commands from `helm-charts`:

```bash
helm lint charts/management-ui \
  --set application.idpBaseUrl=http://localhost:9090 \
  --set application.clientApplicationId=vauthenticator-management-ui \
  --set application.redirectUri=http://localhost:8085/callback \
  --set application.apiBaseUrl=http://localhost:9090/api \
  --set application.communicationBaseUrl=http://localhost:9095 \
  --set application.identityBaseUrl=http://localhost:9097
helm template management-ui charts/management-ui \
  --set application.idpBaseUrl=http://localhost:9090 \
  --set application.clientApplicationId=vauthenticator-management-ui \
  --set application.redirectUri=http://localhost:8085/callback \
  --set application.apiBaseUrl=http://localhost:9090/api \
  --set application.communicationBaseUrl=http://localhost:9095 \
  --set application.identityBaseUrl=http://localhost:9097
```

## Image, Service, Resources

```yaml
image:
  repository: mrflick72/vauthenticator-management-ui-k8s
  pullPolicy: Always
  tag: "latest"

service:
  type: ClusterIP
  port: 80

resources:
  requests:
    cpu: "50m"
    memory: "32Mi"
  limits:
    cpu: "100m"
    memory: "64Mi"

replicaCount: 1
```

| Name | Description | Default |
| --- | --- | --- |
| `image.repository` | Container image repository. | `mrflick72/vauthenticator-management-ui-k8s` |
| `image.pullPolicy` | Container image pull policy. | `Always` |
| `image.tag` | Container image tag. | `latest` |
| `service.type` | Kubernetes service type. | `ClusterIP` |
| `service.port` | Service and container port (nginx listens on 80). | `80` |
| `resources` | Container resource requests and limits. | See `values.yaml` |
| `replicaCount` | Deployment replica count. | `1` |
| `pod.probes.liveness.*` / `pod.probes.readiness.*` | Probe timing. Both probes call `GET /logout.html` since a static server has no dedicated health endpoint; any built SPA entry point that returns `200` works. | `5`, `30` |
| `pod.preStopSleepSeconds` | How long a pod that is being replaced keeps serving before it is told to stop, so that the gateway or ingress stops sending it requests first. Needs Kubernetes 1.30 or later: set `0`, which turns it off, on an older one. | `5` |
| `labels` | Extra pod labels. | `{}` |
| `selectorLabels` | Selector labels used by Deployment and Service. Change with care. | `app: vauthenticator-management-ui` |
| `podAnnotations` | Extra pod annotations. | `{}` |
| `imagePullSecrets` | Image pull secrets. | `[]` |

## Ingress

```yaml
ingress:
  host: "*"
  annotations: {}
  tls: {}
  enabled: true
  class: nginx
```

| Name | Description | Default |
| --- | --- | --- |
| `ingress.enabled` | Render an Ingress resource. | `true` |
| `ingress.host` | Ingress host. | `"*"` |
| `ingress.annotations` | Extra ingress annotations. | `{}` |
| `ingress.tls` | Ingress TLS block. | `{}` |
| `ingress.class` | Ingress class annotation value. | `nginx` |

The rendered Ingress always routes path `/` to this Service.

## Gateway API (Gateway + HTTPRoute)

Alternative to `ingress.enabled` for routing to this Service via the Kubernetes Gateway
API, mirroring the pattern used by the `vauthenticator` chart's `application` workload.
`gateway.enabled` renders a `Gateway` resource named after the release; `httpRoute.enabled`
renders an `HTTPRoute` bound to that `Gateway` via `parentRefs`. Enable both together.
`ingress.enabled` and `httpRoute.enabled` are mutually exclusive — the chart fails to
render if both are `true`.

```yaml
gateway:
  enabled: false

httpRoute:
  enabled: false
  gatewayClassName: nginx
  gatewayPort: 443
  hostnames: []
  tls: []
  annotations: {}
  rules: []
```

| Name | Description | Default |
| --- | --- | --- |
| `gateway.enabled` | Render the `Gateway` resource. | `false` |
| `httpRoute.enabled` | Render the `HTTPRoute` resource. Fails if `ingress.enabled` is also `true`. | `false` |
| `httpRoute.gatewayClassName` | `Gateway` spec `gatewayClassName`. | `nginx` |
| `httpRoute.gatewayPort` | Listener port on the `Gateway`. | `443` |
| `httpRoute.hostnames` | Hostnames for both the `Gateway` HTTPS listener and the `HTTPRoute`. | `[]` |
| `httpRoute.tls` | `certificateRefs` list (`- secretName: ...`) for the `Gateway`'s TLS listener. | `[]` |
| `httpRoute.annotations` | Extra `HTTPRoute` annotations. | `{}` |
| `httpRoute.rules` | `HTTPRoute` rule `matches` list; `backendRefs` is always this Service on `service.port`. No default rule is rendered when empty — set this explicitly when `httpRoute.enabled=true`. | `[]` |

## Application Configuration

```yaml
application:
  idpBaseUrl: http://application-example-host.com
  clientApplicationId: vauthenticator-management-ui
  redirectUri: http://management-ui-example-host.com/callback
  apiBaseUrl: http://application-example-host.com/api
  communicationBaseUrl: http://communication-example-host.com
  identityBaseUrl: http://identity-example-host.com
  browserTelemetry:
    collectorUrl: ""
    samplingRate: 1.0
    visitDomain: ""
    ingestKey: ""
```

| Name | Environment variable | Description | Default |
| --- | --- | --- | --- |
| `application.idpBaseUrl` | `IDP_BASE_URL` | Base URL of the authorization server. | placeholder |
| `application.clientApplicationId` | `CLIENT_APPLICATION_ID` | OAuth2 client ID the SPA authenticates as. | placeholder |
| `application.redirectUri` | `REDIRECT_URI` | OAuth2 authorization code redirect URI, must match the client app's registered callback. | placeholder |
| `application.apiBaseUrl` | `API_BASE_URL` | Base URL the admin SPA calls for management API requests. | placeholder |
| `application.communicationBaseUrl` | `COMMUNICATION_BASE_URL` | Base URL of the communication server, which serves the email and SMS template API; it must allow the SPA's origin (`communication.cors.allowed-origins`). | placeholder |
| `application.identityBaseUrl` | `IDENTITY_BASE_URL` | **Required**: public base URL of the identity server, which serves accounts, roles and password lifecycle rules; it must allow the SPA's origin (`application.cors.allowedOrigins` in the `identity-server` chart). A release from before the identity server has no value for it: set it when you upgrade, and pass all your other values again too (your values file with `-f`): `helm upgrade` with only `--set` of this one puts the others back to the examples. | `""` |
| `application.browserTelemetry.collectorUrl` | `TELEMETRY_COLLECTOR_URL` | Public base address of an OpenTelemetry collector the pages report to from the browser (`platform/docs/telemetry.md`); it must allow the SPA's origin (CORS). Empty: off. | `""` |
| `application.browserTelemetry.samplingRate` | `TELEMETRY_SAMPLING_RATE` | Share of traces sent, from `0` to `1`. Uncaught errors are always sent. | `1.0` |
| `application.browserTelemetry.visitDomain` | `TELEMETRY_VISIT_DOMAIN` | Turns on the visit id, which links the steps of a login or a password reset: the domain management-ui and the authorization server share, e.g. `example.com`, the same in both charts. Traces have the id as `session.id`. It sets the cookie `vauthenticator_visit` for 30 minutes; any consent is yours to ask. Needs `collectorUrl`. Empty: off. | `""` |
| `application.browserTelemetry.ingestKey` | `TELEMETRY_INGEST_KEY` | The Ingest Key, sent to the collector as `Authorization: Bearer <key>`, so that it can refuse other senders. Letters, digits, `-` and `_`; the container does not start with others. Not a secret: anyone who opens a page can read it. Empty: not sent. | `""` |

This chart renders these into a `ConfigMap` (`templates/configmap.yaml`), wired into the
Deployment via `envFrom`. The first six are required by the ConfigMap template (`required`
fails `helm template`/`helm install` with a clear error instead of deploying a pod that
serves broken config).

nginx's entrypoint script (`management-ui/docker/40-generate-app-config.sh`) reads these
env vars at container start and renders `management-ui/docker/config.json.template` into
`/usr/share/nginx/html/config.json`, served at `GET /config.json` with
`Cache-Control: no-store`.
