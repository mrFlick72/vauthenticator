---
layout: ../layouts/DocsLayout.astro
title: Architecture
description: The authorization server, communication server, management UI, and Helm charts form the VAuthenticator ecosystem.
section: Architecture
---

## Authorization server

The Kotlin and Spring Boot application provides OAuth2 and OpenID Connect endpoints, sign-in pages, account lifecycle flows, MFA, and administration APIs. Your applications connect to this server for authentication and authorization.

## Communication server

A separate Kotlin and Spring Boot application renders and sends every email and SMS. The authorization server publishes a request on Kafka, such as "send this MFA code to this phone number"; the communication server renders it from your template and delivers it over SMTP or AWS SNS. It also serves the email and SMS template APIs.

The authorization server does not wait for the delivery. When the mail or SMS provider is down, the communication server tries again with increasing delays, then sets the request aside. A request whose code or link has expired is dropped instead of delivered late.

[Read the communication server guide](https://github.com/mrFlick72/vauthenticator/blob/main/communication-server/README.md).

## Management UI

A separate React and TypeScript application lets administrators manage clients, accounts, roles, keys, email and SMS templates, and password lifecycle rules. It authenticates through the authorization server, and calls its management APIs and the template APIs of the communication server.

## Infrastructure

Persistence uses PostgreSQL, which also stores authorizations. Kafka carries the email and SMS requests between the two servers, and every installation needs it. Redis supports distributed sessions, optional caching, and failed sign-in counts. Key management can use plain Java cryptography or AWS KMS. Documents and static assets can be loaded from the filesystem or Amazon S3.

## Deployment

The repository contains separate Helm charts for the authorization server, the communication server, and the management UI. Begin with the [local installation overview](../install/local/), then explore the [Kubernetes guide](../install/kubernetes/).

[View the source repository and architecture documentation](https://github.com/mrFlick72/vauthenticator).
