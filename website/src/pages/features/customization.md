---
layout: ../../layouts/DocsLayout.astro
title: Customization & infrastructure
description: Adapt token claims and select infrastructure options for your environment.
section: Features · Your environment
---

## Token customization

An optional AWS Lambda integration can enrich JWT access token and ID token claims. The Lambda receives account information and authorization context, and returns the claims to add.

For example, your integration can add application-specific claims based on the account's roles and the requesting client.

[Read the Lambda integration reference](https://github.com/mrFlick72/vauthenticator/blob/main/auth-server/docs/lambda.md).

## Pages and templates

The sign-in, MFA, signup, password reset and change, email verification and error pages ship in the authorization server as default pages, and the email and SMS templates ship in the communication server as default templates. Each of the two has its own document store, on Amazon S3 or the filesystem. On a new installation, each one's tenant setup saves its defaults there, and the server uses them from there.

- **Templates:** an administrator edits the email and SMS templates from the management UI or the template APIs.
- **Pages:** an operator replaces a page by uploading their own version to the authorization server's document store, at the same path.

Running a tenant setup again would put the defaults back over your changes, so it is for new installations only.

Read the tenant setup reference of the [authorization server](https://github.com/mrFlick72/vauthenticator/blob/main/auth-server/docs/management.md#tenant-setup) and of the [communication server](https://github.com/mrFlick72/vauthenticator/blob/main/communication-server/README.md#tenant-setup).

## Infrastructure choices

- **Persistence:** PostgreSQL, with a database for the authorization server and one for the identity server.
- **Key management:** AWS KMS with the `kms` profile, or plain Java cryptography with master-key configuration.
- **Documents and assets:** filesystem or Amazon S3 storage.
- **Email and SMS delivery:** SMTP for emails and AWS SNS for SMS, through the communication server.
- **Messaging:** Kafka, required, from the authorization server and the identity server to the communication server. The Helm chart runs a secured single-node broker by default, or you can use your own.
- **Telemetry:** optional. Traces, metrics and logs can go to your OpenTelemetry collector; metrics are also available to Prometheus.
- **Sessions, cache, and failed sign-in counts:** Redis. Authorizations are stored in PostgreSQL.

These options let you choose a PostgreSQL-based installation or an installation integrated with AWS services. Each option requires its corresponding configuration and dependencies.

[Read the server profile documentation](https://github.com/mrFlick72/vauthenticator/blob/main/auth-server/docs/profiles.md).
