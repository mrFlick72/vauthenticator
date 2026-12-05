# VAuthenticator Communication Server

Renders and sends the emails and SMS other VAuthenticator servers ask for. The authorization server sends a
Communication Request on Kafka; this server renders it from the tenant's template and delivers it over SMTP or AWS SNS.
It also serves the email and SMS template admin API used by the management UI.

See `docs/communication-requests.md` for the request contract, `CONTEXT.md` for the vocabulary and the root
`docs/adr/0002` for why it is a separate server.

## Configuration

```yaml
spring:
  kafka:
    bootstrap-servers: kafka:9092         # plus TLS and SASL settings for a secured broker
    consumer:
      group-id: vauthenticator-communication  # default
  mail:                                   # the SMTP server
    host: smtp.example.com
    port: 587
  security:
    oauth2:
      resourceserver:
        jwt:                              # the authorization server that issues the admin tokens
          issuer-uri: https://auth.example.com
          jwk-set-uri: https://auth.example.com/oauth2/jwks

communication:
  request-channel: communication-requests  # default
  cors:
    allowed-origins: https://management.example.com  # the management UI, which calls the template API from the browser

document:                                 # where the templates are stored (platform Document storage)
  engine: s3                              # or file-system with fs-base-path
  bucket-name: my-templates-bucket

no-reply:
  email:
    from: no-reply@example.com
    welcomeEMailSubject: "Welcome"
    verificationEMailSubject: "Verify your email"
    resetPasswordEMailSubject: "Reset your password"
    mfaEMailSubject: "Your verification code"

management:
  server:
    port: 8081                            # the actuator, never exposed outside the cluster

messaging:                                # retries before a request goes to communication-requests-dead-letter
  retry:
    max-retries: 5
```

AWS credentials use the same switches as the authorization server (`iamUserAwsCredentialsProvider`,
`iamServiceAccountAwsCredentialsProvider`), falling back to the SDK's default chain; `aws.sns.endpointOverride` and
`aws.s3.endpointOverride` point at LocalStack locally. The region comes from `AWS_REGION`.

## Tenant Setup

For a new tenant, run this server's setup first, then the authorization server's (its first accounts are sent welcome
emails):

```bash
curl -X POST http://<communication-server>:8081/actuator/tenant-setup
```

It saves the Default Template of every Email Type and SMS Type, replacing any template already there.

## Build

From the repo root: `./mvnw package -pl communication-server -am`, then
`docker build -f communication-server/application.Dockerfile communication-server`.
