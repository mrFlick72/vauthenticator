# The identity server owns accounts and checks passwords; the authorization server asks it on every login

For issue [#485](https://github.com/mrFlick72/vauthenticator/issues/485).

Amends ADR 0003 (who publishes the account events, where the Welcome Resend reads the account) and, for what moves,
`auth-server/docs/adr` 0011, 0012, 0014, 0015, 0016, 0017 and 0018: their rules stand, their owner or trigger changes.

Accounts leave the authorization server for a new **identity server** (`identity-server/`), built on the platform
(ADR 0001). The decision is **the identity server is the only owner of accounts and the only one that can say whether a
password is right; the authorization server asks it synchronously, keeps no copy, and stays the only server an account
holder's browser sees**. ADR 0002 rejected a synchronous call on the login path for emails, which can be late; here the
answer is needed before the login can go on, and a copy could accept a locked account or a changed password.

| Identity server | Authorization server |
|---|---|
| accounts, signup, email verification | every page, the session, the Login Workflow |
| password check, policy, history, reset, change, lifecycle | client apps, their secrets, `/api/password` that generates them |
| Failed-Login Lock and its count | Login Events |
| roles, groups, who may manage an account | who may give a client app the Full-Access Scope |
| reset-password and email-verification Tickets | MFA whole: devices, codes, keys, MFA-enrollment Tickets |
| admin API of the above, JWT only | signature keys, tokens, userinfo, logout |

**The password check.** The authorization server sends the typed password and gets the account without its hash, or a
refusal. The hash never leaves the identity server, its cache included. The call carries the client app and the request
context (IP, user agent, session reference) of the login, since the identity server only sees the authorization server's
own request. A locked account is refused without counting the attempt, and an unknown username cannot be told from a wrong
password, by answer or by time.

**Always live.** After login the authorization server reads the account at most once per request and never stores it.
"Not found" is an answer; anything else that is not an answer is an error. So during an outage of the identity server
logins, authorization requests, user tokens, refreshes and userinfo fail as temporarily unavailable: never as bad
credentials, never by skipping a mandatory password change or issuing a token without its groups. Issued access tokens
and `client_credentials` keep working. Neither server needs the other to start.

**The internal token.** The authorization server signs, in process, a short-lived JWT for its own calls. The internal
operations have their own paths and their own check: the exact internal scope in the `scope` claim and the identity
server as audience. The check does not go through the admin permission check, so an Administrator does not pass it, nor a
role with the scope's name. No client app can hold the internal scope: it is refused when a client app is saved and when a
token is issued, and tests fail if either refusal, or the check on an internal path, is missing.

**Pages.** Browser calls stay on the authorization server, which checks the client app of the session and then calls the
identity server; the identity server has only an API. Links in emails point to the authorization server. The mandatory
password change is one operation of the identity server: the new password and the cleared mandatory action are saved together.

**Signup** carries no roles or groups, whoever calls it: a new account gets the default role only.

**Email verification and MFA.** Verifying an email only changes the account. The authorization server associates a
verified email as an MFA Device whenever it is about to use the account's devices (listing, challenge, enrollment,
association), once per account and email: a device the account holder revoked afterwards does not come back.

**Events.** The identity server publishes `AccountSignedUp`, `EmailVerificationChallengeIssued` and
`ResetPasswordChallengeIssued` on its own Channel, `identity-server-events`, and keeps its contract;
`MfaChallengeIssued` stays on `authorization-server-events`. The communication server subscribes to both.

**Packaging.** The identity server has several domains, so it is split by domain (`account`, `password`, `role`,
`ticket`), each with its own `domain`, `adapter` and, where it has endpoints, `api`; an architecture test checks that
dependencies point inward. Code is aligned as it moves. The authorization server changes only where the split touches it.

**Data.** The identity server has its own database. The upgrade copies the account, role, group, password history and
lifecycle tables once, with both servers stopped, and ships whole in 0.11.

**Considered options:**
- The authorization server keeps passwords and only profiles and roles move. Rejected: signup, reset and admin locks
  would each span two servers.
- A copy of accounts in the authorization server, fed by events, or a cache cleared by them. Rejected: stale locks,
  passwords and groups, and the hashes in two places.
- MFA in the identity server. Not now: it stays whole in the authorization server, so no key moves.
- An ordinary client app for the internal calls. Rejected: any client app writer could give its scope to another app
  (`auth-server/docs/adr/0019`), and the authorization server would ask itself for a token.
- Pages on the identity server. Rejected: a second public server with its own pages, and no session to tell the client app.
- A shared database, or a release that runs with accounts in either place. Rejected: nothing would keep the boundary, or
  throwaway code.
- One Channel written by both servers. Rejected: two servers would keep one contract.

**Consequences:**
- The identity server is a required component, and as critical to login as the authorization server.
- Upgrade: copy the tables; configure the same `password-encoder.implementation`, or the copied hashes stop matching;
  delete the old account cache; once the copy is checked, drop the old tables, or the authorization server still has the
  hashes. Tickets are not copied: account holders ask for a new reset link, and operators issue new verification links
  (`PUT /api/verify-challenge`, which needs a token) for accounts not verified yet.
- Clients of the account, role, group and password-lifecycle API, management-ui included, call the identity server's
  address, with the same paths and scopes. It has no client apps to take CORS origins from, so they are configured.
- API clients that sent roles or groups at signup have them ignored. Roles can be given afterwards; no admin API puts an
  account in a group yet.
- The communication server takes its token from the authorization server and reads the account from the identity server.
- Each server has its own Tenant Setup: communication server, identity server, authorization server, in this order.
- The rule that every writer checks administration is enforced in both servers, each for what it owns.
