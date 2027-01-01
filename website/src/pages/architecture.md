---
layout: ../layouts/DocsLayout.astro
title: Architecture
description: The authorization server, identity server, communication server, management UI, and Helm charts form the VAuthenticator ecosystem.
section: Architecture
---

## Authorization server

The Kotlin and Spring Boot application provides the OAuth2 and OpenID Connect endpoints, MFA, and every page an account holder sees: sign-in, signup, password reset and change. It also serves the administration APIs of client applications and keys. Your applications connect to this server for authentication and authorization.

## Identity server

A separate Kotlin and Spring Boot application owns accounts, passwords, roles and groups, in a database of its own. It checks passwords, locks accounts after repeated failures, runs the password lifecycle rules, and serves the administration APIs of all of these. It never gives a password hash to another server: at each sign-in the authorization server sends the password the account holder typed, and gets back whether it is right and the account it belongs to.

Nobody can sign in without the identity server. While it does not answer, the sign-in page asks to try again in a few minutes, and no failed sign-in is counted. Sessions stay open, and applications that use their own credentials still get tokens.

The API the authorization server calls accepts only a token that the authorization server signs for itself, and the Helm chart does not route it from outside the cluster.

[Read the identity server guide](https://github.com/mrFlick72/vauthenticator/blob/main/identity-server/README.md).

## Communication server

A separate Kotlin and Spring Boot application renders and sends every email and SMS. The other servers never ask for a message: they publish on Kafka what happened. The identity server tells, for example, that an account signed up; the authorization server that an MFA code was issued for a phone number. The communication server decides which email or SMS each event calls for, renders it from your template and delivers it over SMTP or AWS SNS. It also serves the email and SMS template APIs, and resends an account's welcome email on request.

Because the servers publish facts rather than instructions, other services can subscribe to the same events later, for example an audit trail. The codes and links in an event travel in a separate part that services may deliver but never store.

Neither waits for the delivery. When the mail or SMS provider is down, the communication server tries again with increasing delays, then sets the event aside. A message whose code or link has expired is dropped instead of delivered late.

[Read the communication server guide](https://github.com/mrFlick72/vauthenticator/blob/main/communication-server/README.md).

## Management UI

A separate React and TypeScript application lets administrators manage clients, accounts, roles, keys, email and SMS templates, and password lifecycle rules. It authenticates through the authorization server, and calls from the browser the APIs of all three servers: clients and keys on the authorization server, accounts, roles and lifecycle rules on the identity server, and templates on the communication server.

## Infrastructure

Persistence uses PostgreSQL: one database for the authorization server, which also stores authorizations, and one for the identity server. Kafka carries the events of both to the communication server, and every installation needs it. Redis supports distributed sessions, optional caching, and failed sign-in counts. Key management can use plain Java cryptography or AWS KMS. Documents and static assets can be loaded from the filesystem or Amazon S3.

## Telemetry

The three servers can send traces, metrics and logs to an OpenTelemetry collector. One trace follows a request across them: a password reset shows from the request, through its queries and Kafka, to the email sent. Traces and metrics never hold secrets or personal data, such as an email address or a reset link. Logs are sent as they are written, and can name a user.

The management UI and the authorization server's pages, such as sign-in and password reset, can report from the browser too: page loads, clicks, API calls and errors, including those that never reach a server. Each page opened is one trace, from the page down to the database queries its calls cause. The pages never send an address, a text or an error message. An optional random id, off by default, links the steps of one login or password reset. An error comes with its positions in the code, and each release has the source maps attached that turn them into source lines.

Nothing is sent until you configure a collector: one for the servers, and a public one for the pages.

[Read the telemetry guide](https://github.com/mrFlick72/vauthenticator/blob/main/platform/docs/telemetry.md).

## Deployment

The repository contains separate Helm charts for the authorization server, the identity server, the communication server, and the management UI. Begin with the [local installation overview](../install/local/), then explore the [Kubernetes guide](../install/kubernetes/).

[View the source repository and architecture documentation](https://github.com/mrFlick72/vauthenticator).
