# Communication Requests: the request Channel contract

The communication server owns the Channel other servers send Communication Requests to (root `docs/adr/0002`,
platform glossary: a Channel belongs to the server that consumes it). Any server may send to it by following this
contract. JSON examples a producer's contract test can mirror are in
`src/test/resources/communication-requests/`.

## The Channel

- Name: `communication-requests` (`communication.request-channel`), a Kafka topic of the same name
- Message key: the request `id`
- Payload: one JSON object, UTF-8

## The request

| Field          | Required | Meaning                                                                                       |
|----------------|----------|-----------------------------------------------------------------------------------------------|
| `id`           | yes      | unique per request; logs and the dead letter name the request by it                           |
| `kind`         | yes      | `EMAIL` or `SMS`                                                                              |
| `type`         | yes      | an Email Type or an SMS Type (below)                                                          |
| `destination`  | yes      | the email address or the phone number                                                        |
| `placeholders` | per type | name to JSON value (string, boolean, number, or a list of them); every value the template may use |
| `validUntil`   | no       | ISO-8601 instant; past it the request is dropped, never delivered                             |
| `locale`       | no       | reserved for localized templates; accepted and not used yet                                  |

Unknown fields are ignored, so a producer may send a newer contract's fields without breaking this server.

## Types and their placeholders

The destination is available to a template as `email` for an email and `phone` for an SMS, unless the request
sends its own value under that name. The authorization server sends the account holder's values with every
request, as the templates had them before the split: `username`, `email`, `firstName`, `lastName`, `birthDate`
(ISO-8601 date, or empty), `phone` (or empty), `enabled` (boolean) and `authorities` (list of strings), then the
type's own values. For an MFA challenge `email` or `phone` is the MFA channel the code goes to.

| Kind    | Type                 | Required placeholders   | Default Template uses                                   |
|---------|----------------------|-------------------------|---------------------------------------------------------|
| `EMAIL` | `WELCOME`            | —                       | `firstName`, `lastName`, `email`                        |
| `EMAIL` | `EMAIL_VERIFICATION` | `verificationEMailLink` | `firstName`, `lastName`, `verificationEMailLink`        |
| `EMAIL` | `RESET_PASSWORD`     | `resetPasswordLink`     | `firstName`, `lastName`, `resetPasswordLink`            |
| `EMAIL` | `MFA`                | `mfaCode`               | `firstName`, `lastName`, `mfaCode`                      |
| `SMS`   | `MFA`                | `mfaCode`               | `mfaCode`                                               |

A required placeholder that is missing, null or a blank string makes the request undeliverable. A JSON `null` is
no value: the placeholder is left out.

## What happens to a request

- Delivered: the template of its type is rendered with its placeholders and sent; the sender address and the subject
  come from this server's `no-reply.email.*` configuration
- Past `validUntil`: dropped and logged as expired, never delivered and not a dead letter
- Undeliverable (not a valid request, the template not set up, the destination refused as invalid): set aside on
  `communication-requests-dead-letter` at once
- Any other failure (the mail server or SNS down or throttling): retried with backoff (`messaging.retry.*`), then set
  aside on `communication-requests-dead-letter`

The sender never learns the outcome. Logs name a request by `id` and type only: destinations and placeholder values
carry secrets (codes, links carrying tickets) and are never logged. The dead-letter topic holds the same secrets as
the request topic and needs the same ACLs and short retention.
