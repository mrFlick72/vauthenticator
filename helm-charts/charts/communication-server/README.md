# VAuthenticator Communication Server Chart

Deploys the communication server (`communication-server/` in this repository): it receives the authorization
server's Communication Requests on Kafka, renders them from the tenant's email and SMS templates and delivers them
over SMTP or AWS SNS, and serves the template admin API the management UI calls (root `docs/adr/0002`).

## Install order

1. the `vauthenticator` chart, which runs Kafka (by default) and creates its Secrets
2. this chart, in the same namespace
3. on a new tenant, this server's Tenant Setup, then the authorization server's: the first accounts are sent
   welcome emails, which need the templates in place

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
  requestChannel: communication-requests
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

## Values

| Key | Description | Default |
| --- | --- | --- |
| `image.repository` / `image.tag` | the communication server image | `mrflick72/vauthenticator-communication-k8s` / `latest` |
| `service.port` | the API port the Service and Ingress expose; the management port (8081, with the Tenant Setup) is never exposed | `8080` |
| `ingress.*`, `gateway.*`, `httpRoute.*` | public routing for the template API, as in the other charts; `ingress.enabled` and `httpRoute.enabled` are exclusive | Ingress on |
| `application.authServer.jwkSetUri` | the authorization server's JWKS, inside the cluster: the template API accepts only its JWTs | `http://vauthenticator:8080/oauth2/jwks` |
| `application.cors.allowedOrigins` | browser origins allowed to call the template API: the management UI's | `[]` |
| `application.documentRepository.engine` | `s3` or `file-system` | `s3` |
| `application.documentRepository.bucketName` | required with `s3`: the templates' own bucket, not the authorization server's | `""` |
| `application.documentRepository.fsBasePath` / `fileSystem.existingClaim` | with `file-system`: an absolute mount path, and a PVC to keep the templates (empty: an `emptyDir`) | `/var/lib/vauthenticator-communication/documents` / `""` |
| `application.emailProvider.*` | the SMTP server (Spring Mail) | `localhost:587` |
| `application.email.*` | the sender address and the subject of each Email Type (`no-reply.email.*`) | empty |
| `application.messaging.retry.*` | retries before a request is set aside on `<requestChannel>-dead-letter` | 5, 1s to 10s |
| `application.aws.s3.endpointOverride` / `sns.endpointOverride` | LocalStack or non-default AWS endpoints | empty |
| `aws.region`, `aws.iamUser.*`, `aws.eks.serviceAccount.*` | AWS credentials, as in the `vauthenticator` chart (SNS for SMS, S3 for templates) | — |

## Upgrading from 0.10

The email and SMS templates move out of the authorization server's storage: copy its `email/` and `sms/` folders
into this server's bucket (or file-system path) as they are, and move the `vauthenticator` chart's
`application.emailProvider` and `application.email` values here.
