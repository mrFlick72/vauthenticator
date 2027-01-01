# Profile

VAuthenticator always stores its data in PostgreSQL and uses Redis for sessions, allowed origins and the
optional client application cache. DynamoDB support was removed in 0.10 ([ADR 0012](adr/0012-postgresql-only-persistence-with-evict-on-write-caches.md));
there is no migration from a DynamoDB deployment.

The only Spring profile left is about key management. Use ```spring.profiles.active``` with

- ```kms``` to use AWS KMS
- omitting ```kms``` to use plain java security api

in case of plain java security implementation the follow configuration is required:


```yaml
key:
  master-key:
    storage:
      content:
        key : value
        key2 : value2
```

## Datasource

The PostgreSQL datasource is always required:

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/
    username: postgres
    password: postgres
```

## Cache

Client applications can be read through a Redis cache. It is off unless enabled:

```yaml
vauthenticator:
  cache:
    client-application:
      enabled: true
      ttl: 1h
      name: client_application_cache
```

Every write to a client application evicts it from the cache. The caches of accounts and roles are the identity server's.
