# VAuthenticator Communication Server Chart

Deploys the communication server (`communication-server/` in this repository): it reacts to the authorization
server's and the identity server's events on Kafka with the emails and SMS they call for, rendered from the tenant's
templates and delivered over SMTP or AWS SNS, and serves the template admin API the management UI calls and the Welcome
Resend (root `docs/adr/0002`, `docs/adr/0003`).

## Install order

1. the `vauthenticator` chart, which runs Kafka (by default) and creates its Secrets, the client secret of
   `vauthenticator-communication-server` included
2. this chart, in the same namespace
3. the `identity-server` chart, in the same namespace
4. on a new tenant, this server's Tenant Setup, then the identity server's, then the authorization server's: the first
   Administrator is sent a welcome email, which needs the templates in place

```bash
helm install communication charts/communication-server \
  --set application.documentRepository.bucketName=my-templates-bucket \
  --set application.cors.allowedOrigins[0]=https://management.example.com \
  --set ingress.host=communication.example.com

kubectl port-forward deploy/communication-server 8081:8081
curl -X POST http://localhost:8081/actuator/tenant-setup
```

## Kafka

By default it connects to the `vauthenticator` release's Kafka, as the user `communicationserver`:

```yaml
kafka:
  bootstrapServers: vauthenticator-kafka:9092
  eventChannel: authorization-server-events
  identityEventChannel: identity-server-events
  consumerGroup: vauthenticator-communication
  username: communicationserver
  passwordSecret:
    name: vauthenticator-kafka-users
    key: communicationserver-password
  caSecret:
    name: vauthenticator-kafka-tls
    key: ca.crt
```

The connection is always SASL PLAIN over TLS, trusting `ca.crt`. The names match the `vauthenticator` chart's
defaults; change them together with its `kafka.*` values, or point them at an external Kafka.

It subscribes to both topics: on an external Kafka its user needs Read and
Describe on both, Write and Describe on their `-dead-letter` topics, and Read on the `consumerGroup`. A topic it is
refused is logged and asked for again every 10 seconds; the other one is still read.

## Values

| Key | Description | Default |
| --- | --- | --- |
| `image.repository` / `image.tag` | the communication server image | `mrflick72/vauthenticator-communication-k8s` / `latest` |
| `service.port` | the API port the Service and Ingress expose; the management port (8081, with the Tenant Setup) is never exposed | `8080` |
| `ingress.*`, `gateway.*`, `httpRoute.*` | public routing for the template API, as in the other charts; `ingress.enabled` and `httpRoute.enabled` are exclusive | Ingress on |
| `application.authServer.jwkSetUri` | the authorization server's JWKS, inside the cluster: the API accepts only its JWTs | `http://vauthenticator:8080/oauth2/jwks` |
| `application.authServer.baseUrl` | the authorization server inside the cluster: the Welcome Resend gets a token at `/oauth2/token` | `http://vauthenticator:8080` |
| `application.identityServer.baseUrl` | where the Welcome Resend reads accounts, inside the cluster: the `identity-server` chart's Service by default | `http://identity-server:8080` |
| `application.authServer.clientSecret.name` / `.key` | the Secret holding the secret of the client app `vauthenticator-communication-server`: the `vauthenticator` release's by default | `vauthenticator-communication-server-client` / `client-secret` |
| `application.cors.allowedOrigins` | browser origins allowed to call the template API: the management UI's, and those of every other browser app that calls it. The allowed origins of the client apps do not count here | `[]` |
| `application.documentRepository.engine` | `s3` or `file-system` | `s3` |
| `application.documentRepository.bucketName` | required with `s3`: the templates' own bucket, not the authorization server's | `""` |
| `application.documentRepository.fsBasePath` / `fileSystem.existingClaim` | with `file-system`: an absolute mount path, and a PVC to keep the templates (empty: an `emptyDir`) | `/var/lib/vauthenticator-communication/documents` / `""` |
| `application.emailProvider.*` | the SMTP server (Spring Mail) | `localhost:587` |
| `application.email.*` | the sender address and the subject of each Email Type (`no-reply.email.*`) | empty |
| `application.messaging.retry.*` | retries before an event is set aside on its topic's `-dead-letter` | 5, 1s to 10s |
| `application.telemetry.otlp.endpoint` | base address of an OpenTelemetry collector, over HTTP (port 4318, not gRPC); `/v1/traces`, `/v1/metrics` and `/v1/logs` are added. Empty: nothing is sent | `""` |
| `application.telemetry.otlp.authorizationSecret.name` / `.key` | the Secret holding the whole value of the header the collector authenticates with, e.g. `Bearer <token>`. Empty name: no header | `""` / `authorization` |
| `application.telemetry.otlp.authorizationHeader` | the name of that header | `Authorization` |
| `application.telemetry.tracing.samplingProbability` | the share of requests traced, from `0` to `1`. A request that arrives with a `traceparent` header follows its caller's choice | `1.0` |
| `application.aws.s3.endpointOverride` / `sns.endpointOverride` | LocalStack or non-default AWS endpoints | empty |
| `pod.preStopSleepSeconds` | how long a pod that is being replaced keeps serving before it is told to stop, so that the gateway or ingress stops sending it requests first. Needs Kubernetes 1.30 or later: set `0`, which turns it off, on an older one. | `5` |
| `pod.terminationGracePeriodSeconds` | how long Kubernetes waits before it kills a pod that is stopping: the sleep above plus the up to 30 seconds the server takes to finish the requests in progress. | `45` |
| `aws.region`, `aws.iamUser.*`, `aws.eks.serviceAccount.*` | AWS credentials, as in the `vauthenticator` chart (SNS for SMS, S3 for templates) | — |

## Upgrading from 0.10

The email and SMS templates move out of the authorization server's storage: copy its `email/` and `sms/` folders
into this server's bucket (or file-system path) as they are, and move the `vauthenticator` chart's
`application.emailProvider` and `application.email` values here.
