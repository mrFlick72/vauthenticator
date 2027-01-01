# The identity server

## Abstract

Accounts belong to the identity server ([root ADR 0006](../../docs/adr/0006-identity-server-owns-accounts-and-checks-passwords.md)). This
server asks it over HTTP, through the three ports of `account/domain`: `AccountHolders` (an account without its
password), `PasswordChecker` (the Password Check of a login) and `AccountFlows` (signup, reset password, email
verification, mandatory password change). The adapters are in `account/adapter/restclient`.

## Configuration

```yaml
identity-server:
  base-url: http://identity-server:9097
  connect-timeout: 2s
  read-timeout: 15s
  max-concurrent-calls: 100
  max-concurrent-slow-calls: 30
```

| Property | Default | |
|---|---|---|
| `identity-server.base-url` | none | The address of the identity server. Required: without it the server does not start. |
| `identity-server.connect-timeout` | `2s` | How long to wait for a connection. |
| `identity-server.read-timeout` | `15s` | How long to wait for an answer. Keep it above 10 s: a signup or a reset password challenge waits on the identity server until its event is published, up to its `messaging.publish-timeout` (`10s`). Checking a password and publishing an event can take longer than 5 s. |
| `identity-server.max-concurrent-calls` | `100` | How many calls may wait for an answer at once. One more is not sent: it is an outage at once (below). Keep it well below `server.tomcat.threads.max` (`200`), so that an identity server that is slow to answer does not hold every thread, and client credentials, JWKS and logouts go on. |
| `identity-server.max-concurrent-slow-calls` | `30` | How many of them may be other than an account lookup: logins, signups, resets and the like, most of which hash a password or publish an event. More than zero and less than `max-concurrent-calls`, or the server does not start: lower both together. |

The two limits keep many logins at once from stopping everybody else. With the default sizes the identity server takes
up to about 5 s for about ten password checks at once, and the rest wait for them: without a limit of their own they
would fill `max-concurrent-calls`, and the lookups of refreshes, `/userinfo`, authorization requests and MFA would be
refused too. Over the limit a login is told at once that the service is unavailable. For more logins at once, give the
identity server more CPU or replicas first, then raise the limit: what waits longer than `read-timeout` is an outage.

Each replica of this server has its own limits, so the identity server can receive both of them times the replicas.

The identity server does not have to be running when this server starts.

The calls carry the passwords people type. Over `http` they are not encrypted: keep them inside a network you trust, or
use an `https` `base-url` or a service mesh, and turn on the NetworkPolicy of the `identity-server` chart.

## How it is asked

- Every request carries the **Internal Token** and, but for a lookup, the browser's IP address, user agent and session
  reference, so that the identity server's events are about the browser.
- Nothing is ever sent twice: a repeated Password Check would count a wrong password twice. Connections are kept and
  reused; redirects are not followed.
- An account is asked for once per username in one HTTP request (`RequestScopedAccountHolders`), and again in the next.
  A proven Password Check gives the account to the rest of its request. Any call that can change an account makes the
  request ask again.
- No username, password, ticket or token is in a URL, a log line or an exception message.

## When it does not answer

Only the answers of the contract are answers. Anything else is an outage
(`IdentityServerUnavailableException`): no connection, no answer in time, too many calls already waiting, another status, an answer that cannot be read
or lacks a field, no signature key for the Internal Token. An outage is never told as a wrong password, code or ticket,
nor as a missing account; it publishes no failure event, uses up no attempt, ticket, code or refresh token, and is not
remembered.

| Request | Answer |
|---|---|
| `POST /login` | `302` to `/login?unavailable`, which shows its own message |
| `POST /oauth2/token` (code and refresh token), `/userinfo`, `/api/**` | `503` with `{"error": "temporarily_unavailable", ...}` |
| `GET /oauth2/authorize`, `GET /mfa-challenge/send`, `POST /mfa-challenge`, `POST /change-password`, `GET /email-verify/{ticket}` | `503` with the error page |
| client credentials, logout, the login page, discovery, JWKS | as usual: they ask nothing about accounts |

There is no `Retry-After`: this server cannot know when the identity server will be back.

After a `503` for lack of an answer in time, a password change, a reset, a signup or a verification may have been done
all the same: only the answer was lost.

The login page shows the message in the place of its login error, so the pages a tenant already has in its document
storage show it too. The text is `errors_login_page.unavailable` in the message files.

## Adding a caller

Let `IdentityServerUnavailableException` go: `IdentityServerUnavailableFilter` answers it. A `catch` of `Exception` or
`RuntimeException` above one of the three ports must let it through first, as `MfaController` and
`ChangePasswordController` do. Ask for the account before anything is counted or used up.
