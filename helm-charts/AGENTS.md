# VAuthenticator Helm Chart Agent Guide

## Purpose

`helm-charts` contains the Helm packaging for deploying VAuthenticator workloads to Kubernetes.

Use this guide for any work under `helm-charts`. Per the repo root instructions, this file takes precedence over the monorepo-level `AGENTS.md` for this subtree.

The relevant skill if available for this project is: $helm-chart-patterns

## Stack

- Helm 3 application chart
- Kubernetes manifests rendered from Go templates
- Optional Bitnami Redis dependency controlled by `in-namespace.redis.enabled`
- Optional KEDA `ScaledObject` resource for `application`

## Repository Layout

This directory holds four charts: `vauthenticator`, `communication-server` and `identity-server` are installed
together (the last two read the Kafka Secrets the first creates), `management-ui` is independent.

- `README.md`: chart repository usage
- `charts/README.md`: values and chart configuration documentation for `charts/vauthenticator`
- `charts/vauthenticator/Chart.yaml`: chart metadata and dependencies
- `charts/vauthenticator/values.yaml`: default values
- `charts/vauthenticator/templates`: rendered Kubernetes resources, including the workload `ConfigMap` in `configmap.yaml` and the `Deployment` in `deployment.yaml`
- `charts/management-ui/Chart.yaml`, `charts/management-ui/values.yaml`, `charts/management-ui/templates`: the `management-ui` chart
- `charts/management-ui/README.md`: values and chart configuration documentation for `charts/management-ui`
- `charts/communication-server/Chart.yaml`, `values.yaml`, `templates`, `README.md`: the communication server
- `charts/identity-server/Chart.yaml`, `values.yaml`, `templates`, `README.md`: the identity server

## Workloads

`charts/vauthenticator` renders:

- `application`: the VAuthenticator authorization server
- optional in-namespace Redis and PostgreSQL subcharts
- optional in-namespace Kafka (`in-namespace.kafka.enabled`, default on): our own templates on the official
  `apache/kafka` image (`templates/kafka*.yaml`, `_kafka.tpl`), not a subchart: a single KRaft node secured by default
  (TLS + SASL PLAIN + ACLs, root `docs/adr/0002`) and a hook Job that creates the topics and ACLs

`charts/communication-server` renders the communication server (Deployment, API-only Service, optional
Ingress/HTTPRoute, IRSA service account). It connects to the vauthenticator release's Kafka by the fixed names
`vauthenticator-kafka`, `vauthenticator-kafka-users` and `vauthenticator-kafka-tls`: install it after that release, in the same namespace.

`charts/identity-server` renders the identity server (Deployment, API-only Service, optional Ingress/HTTPRoute that
route `/api` only and nothing else, optional NetworkPolicy). It connects to the same Kafka by the same fixed names, and
by default to the vauthenticator release's Redis (Secret `vauthenticator-redis`); its database is the operator's.

`charts/management-ui` renders the management UI static React SPA (Deployment + ClusterIP
Service + optional Ingress/HTTPRoute — see `charts/management-ui/README.md`). The image is an
nginx container built from the `management-ui` project's `Dockerfile`. Runtime config is not
proxied to a separate service: the chart's `application.*` values are rendered into a
`ConfigMap` and wired into the Deployment via `envFrom`, and nginx's entrypoint script
envsubst's them into a static `/config.json` at container start (see
`management-ui/docker/40-generate-app-config.sh` and `management-ui/docker/default.conf.template`).

## Build And Validation Commands

From `helm-charts`:

- `helm dependency update charts/vauthenticator`
- `helm lint charts/vauthenticator --set ingress.host=localhost --set application.datasource.url=jdbc:postgresql://localhost:5432/`
- `helm template vauthenticator charts/vauthenticator --set ingress.host=localhost --set application.datasource.url=jdbc:postgresql://localhost:5432/`
- `helm lint charts/management-ui --set application.idpBaseUrl=http://localhost --set application.clientApplicationId=vauthenticator-management-ui --set application.redirectUri=http://localhost/callback --set application.apiBaseUrl=http://localhost/api --set application.communicationBaseUrl=http://communication.localhost --set application.identityBaseUrl=http://identity.localhost`
- `helm template management-ui charts/management-ui --set application.idpBaseUrl=http://localhost --set application.clientApplicationId=vauthenticator-management-ui --set application.redirectUri=http://localhost/callback --set application.apiBaseUrl=http://localhost/api --set application.communicationBaseUrl=http://communication.localhost --set application.identityBaseUrl=http://identity.localhost`
- `helm lint charts/communication-server --set application.documentRepository.bucketName=templates`
- `helm lint charts/identity-server` with its required values (`README.md`)

Lint and template do not exercise TLS, SASL or ACLs: a Kafka change is verified by installing both charts in a cluster
(kind works), running the Tenant Setups and checking a welcome email arrives and an unauthorized principal is refused.

## Conventions For Changes

- Keep `values.yaml`, templates, and `charts/README.md` in sync whenever a value is added, renamed, or removed.
- Do not bump `Chart.yaml` `version` or `appVersion` by hand: `.github/workflows/release.yml` sets every chart to the release version.
- Release notes, including chart upgrade notes, go in the general changelog (`changelog/<version>.md` at the repo root), in the same PR as the change (root `AGENTS.md`).
- Do not put secrets directly in default values; document secret integration or value overrides instead.
- `application.telemetry` and the `OTEL_*` variables it renders are the same in the `vauthenticator`,
  `communication-server` and `identity-server` charts: change them together. `vauthenticator` and `identity-server`
  also set `SPRING_AUTOCONFIGURE_EXCLUDE` for Lettuce, because those servers use Redis and Spring Boot's own Redis
  observation would take the place of the agent's.
- `application.identityServer.baseUrl` of the `vauthenticator` and `communication-server` charts defaults to the
  `identity-server` chart's Service, `http://identity-server:8080`: change the three together. Its default is in the
  templates too, for `helm upgrade --reuse-values`.
- `charts/vauthenticator/files/schema.sql` is a copy of `auth-server/src/main/resources/data/schema.sql`: change both.
- `application.browserTelemetry` is the same in the `vauthenticator` and `management-ui` charts: change both together.
- Generated secrets (Kafka passwords, CA, cluster id, Redis password) are read back with `lookup` so they survive `helm upgrade`; a new
  cluster id would make the broker refuse its data, a new CA would break every client. Keep that when touching them.
- The Kafka Secret and Service names are a contract with the communication-server and identity-server charts: change
  them together.
- Template-only changes to the broker must restart it: its checksum hashes the rendered ConfigMap
  (`vauthenticator.kafka.config`). Numbers Kafka reads as LONG go through `int64` (Helm prints large numbers as floats).
- Preserve existing value names unless the migration is explicitly requested. Some keys, such as `lables`, are misspelled but part of the current chart API.
- Use helpers from `_helpers.tpl` for names, labels, and selector labels.
- Quote strings that may be parsed ambiguously by YAML, and use `toYaml` plus `nindent` for nested maps.
- Validate rendered manifests with `helm lint` and, when changing templates, `helm template`.
- The default ingress host is `*`, except in `identity-server`, where a host is required; pass explicit host values
  when linting or rendering locally.

## Files Worth Reading First

- `charts/vauthenticator/values.yaml`
- `charts/vauthenticator/templates/deployment.yaml`
- `charts/vauthenticator/templates/configmap.yaml`
- `charts/vauthenticator/templates/_helpers.tpl`
- `charts/README.md`
