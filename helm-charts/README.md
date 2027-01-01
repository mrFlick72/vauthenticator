# VAuthenticator Helm Charts

This directory contains the Helm chart repository assets for the VAuthenticator ecosystem.

Four charts are published from this directory:

- `charts/vauthenticator`: VAuthenticator authorization server (`application`), a single-node Kafka
  secured by default, and optional in-namespace Redis and PostgreSQL dependencies from Bitnami
- `charts/communication-server`: the communication server, which sends the emails and SMS the events of the
  authorization server and of the identity server call for. Install it after `vauthenticator`, in the same namespace
- `charts/identity-server`: the identity server, which owns accounts, passwords, roles and groups: nobody can log in
  without it. Install it after `vauthenticator`, in the same namespace
- `charts/management-ui`: the standalone management UI static React SPA, served by nginx

## Usage

Helm must be installed to use the charts. Once Helm is available, add the chart repository:

```bash
helm repo add vauthenticator https://mrflick72.github.io/vauthenticator
helm repo update
helm search repo vauthenticator
```

For local chart development from this repository:

```bash
cd helm-charts
helm dependency update charts/vauthenticator
helm lint charts/vauthenticator --set ingress.host=localhost
helm template vauthenticator charts/vauthenticator --set ingress.host=localhost

helm lint charts/communication-server --set application.documentRepository.bucketName=templates
helm template communication charts/communication-server --set application.documentRepository.bucketName=templates

identity_values=(
  --set application.datasource.url=jdbc:postgresql://localhost:5432/identity
  --set application.datasource.credentialsSecret.name=identity-database
  --set application.authorizationServer.baseUrl=http://vauthenticator:8080
  --set application.frontChannelBaseUrl=http://localhost
  --set 'application.cors.allowedOrigins[0]=http://localhost'
  --set ingress.host=identity.localhost
)
helm lint charts/identity-server "${identity_values[@]}"
helm template identity charts/identity-server "${identity_values[@]}"

helm lint charts/management-ui \
  --set application.idpBaseUrl=http://localhost \
  --set application.clientApplicationId=vauthenticator-management-ui \
  --set application.redirectUri=http://localhost/callback \
  --set application.apiBaseUrl=http://localhost/api \
  --set application.communicationBaseUrl=http://localhost:9095 \
  --set application.identityBaseUrl=http://localhost:9097
helm template management-ui charts/management-ui \
  --set application.idpBaseUrl=http://localhost \
  --set application.clientApplicationId=vauthenticator-management-ui \
  --set application.redirectUri=http://localhost/callback \
  --set application.apiBaseUrl=http://localhost/api \
  --set application.communicationBaseUrl=http://localhost:9095 \
  --set application.identityBaseUrl=http://localhost:9097
```

## Redis

The chart can install Redis in the same namespace when `in-namespace.redis.enabled=true`. The dependency is the Bitnami Redis chart. For advanced Redis settings, refer to the Bitnami chart documentation:

- https://github.com/bitnami/charts/tree/main/bitnami/redis

## Kafka

The authorization server, the communication server and the identity server need Kafka. The `vauthenticator` chart runs one by default; see [charts/README.md](charts/README.md#kafka) for its settings and for using your own.

## Documentation

Detailed chart values are documented in [charts/README.md](charts/README.md) (vauthenticator),
[charts/communication-server/README.md](charts/communication-server/README.md) (communication-server),
[charts/identity-server/README.md](charts/identity-server/README.md) (identity-server)
and [charts/management-ui/README.md](charts/management-ui/README.md) (management-ui).
