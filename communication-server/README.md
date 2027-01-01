# VAuthenticator Communication Server

Sends the emails and SMS the authorization server's and the identity server's events call for. They publish facts on
Kafka, such as an account signing up or an MFA code being issued; this server reacts to the ones it knows, renders the
message from the tenant's template and delivers it over SMTP or AWS SNS. It also serves the email and SMS template
admin API used by the management UI, and the Welcome Resend.

See `auth-server/docs/authorization-server-events.md` and `identity-server/docs/identity-server-events.md` for the
events contracts, `CONTEXT.md` for the vocabulary, the
root `docs/adr/0002` for why it is a separate server and `docs/adr/0003` for why it reacts to events.

## What it sends

| Event                              | Message                                                      |
|------------------------------------|--------------------------------------------------------------|
| `AccountSignedUp`                  | the `WELCOME` email, to the account's email                  |
| `EmailVerificationChallengeIssued` | the `EMAIL_VERIFICATION` email, with `verificationEMailLink` |
| `ResetPasswordChallengeIssued`     | the `RESET_PASSWORD` email, with `resetPasswordLink`         |
| `MfaChallengeIssued`               | the `MFA` email or SMS, as its MFA Method says, to its MFA Channel, with `mfaCode` |

Every template gets the account holder's values the event carries (`username`, `email`, `firstName`, `lastName`,
`birthDate`, `phone`, `locale`, `enabled`, `authorities`); for an MFA code `email` or `phone` is the MFA Channel. Any
other event is ignored. A message past the deadline of its code or link is dropped; one that can never be delivered
(the template not set up, the destination refused) is set aside at once on the dead letter of its topic
(`authorization-server-events-dead-letter`, `identity-server-events-dead-letter`), any other failure after its retries.
An event delivered twice sends its message twice.

On a broker with ACLs,
its user needs Read and Describe on both events topics, Write and Describe on both dead-letter topics, and Read on
its consumer group (`vauthenticator-communication`). A topic it is refused is logged and asked
for again every 10 seconds (`spring.kafka.listener.auth-exception-retry-interval`); the other topic is still read.
A topic that does not exist, on a broker that lets the user see that, is
waited for and read once it is created.

## Welcome Resend

`PUT /api/sign-up/welcome` with `{"email": "..."}` and a token with the `admin:welcome` scope (or an Administrator's)
sends an account's welcome email again: `204`, or `404` for an unknown account. The request names the account only, so
this server reads its values from `GET /api/admin/accounts/{email}/email` at `communication.identity-server.base-url`,
as the client app `vauthenticator-communication-server` (client
credentials, `admin:account-reader` only), which the authorization server's tenant setup creates. That API gives the email, the names, `enabled` and `authorities` only: a custom welcome
template that uses `birthDate`, `phone` or `locale` renders them blank in a resent welcome.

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
      client:                             # the Welcome Resend, as the client app vauthenticator-communication-server
        registration:
          vauthenticator:
            client-secret: ${AUTHORIZATION_SERVER_CLIENT_SECRET}  # the authorization server's tenant-setup.communication-server.client-secret
        provider:
          vauthenticator:
            token-uri: https://auth.example.com/oauth2/token  # the default: /oauth2/token of the authorization server below

communication:
  event-channel: authorization-server-events  # default
  identity-event-channel: identity-server-events  # default
  authorization-server:
    base-url: https://auth.example.com    # where its token comes from
  identity-server:
    base-url: http://identity-server:8080 # required: where the Welcome Resend reads accounts
  cors:
    allowed-origins: https://management.example.com  # the management UI and every other browser app that calls the API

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

messaging:                                # retries before an event goes to its topic's dead letter
  retry:
    max-retries: 5
```

The keys of the authorization server are kept for up to 5 minutes. After one is deleted there, tokens signed with it may
be accepted for that long: restart every replica of this server to stop that at once.

AWS credentials use the same switches as the authorization server (`iamUserAwsCredentialsProvider`,
`iamServiceAccountAwsCredentialsProvider`), falling back to the SDK's default chain; `aws.sns.endpointOverride` and
`aws.s3.endpointOverride` point at LocalStack locally. The region comes from `AWS_REGION`.

## Telemetry

Traces, metrics and logs can go to an OpenTelemetry collector; nothing is sent by default. An email or SMS belongs to the
trace of the request that caused it. See `platform/docs/telemetry.md`.

## Tenant Setup

For a new tenant, run this server's setup first, then the identity server's (its first Administrator is sent a welcome
email), then the authorization server's:

```bash
curl -X POST http://<communication-server>:8081/actuator/tenant-setup
```

It saves the Default Template of every Email Type and SMS Type, replacing any template already there.

## Build

From the repo root: `./mvnw package -pl communication-server -am`, then
`docker build -f communication-server/application.Dockerfile communication-server`.
