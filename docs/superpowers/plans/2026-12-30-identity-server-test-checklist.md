# Identity server split: test checklist

For the feature branch `485-identity-server-split` (#485), before it goes to `main`.

**Parts:** 1 to 6 on a fresh installation, 7 on an upgraded one, 8 and 9 on both. If time is short, do the checks marked
**[must]**.

**Never use a real installation or its database.** Use a new environment, and for part 7 a copy of a 0.10 database.

Legend: AS = authorization server, IS = identity server, CS = communication server.

**Not proven yet by anyone:** the Helm charts were linted and rendered, never installed in a cluster.

**Do not call `POST /actuator/database-clean-up` on the AS**, here or anywhere, until #534 is done.

## 0. Before you start

The quickest environment is the e2e stack: every server runs in a container, so the firewall of your computer does not
matter. Stop a local AS, IS, CS or management-ui first.

```shell
git switch 485-identity-server-split && git pull
cd e2e && ./run.sh --keep        # builds everything, runs the three tenant setups and the suite, then stays up
docker compose down -v           # when you have finished
```

| | Address |
|---|---|
| management-ui | http://local.management.vauthenticator.com:8085/secure/admin/index (`admin@email.com`, `secret!`) |
| AS | http://local.api.vauthenticator.com:9090, management port 9091 |
| CS | http://local.api.vauthenticator.com:9095, management port 9096 |
| IS | http://local.api.vauthenticator.com:9097, management port 9098 |

To run the AS on your computer instead, follow `auth-server/local/readme.md`. Two things are new there: with `ufw` on, the
containers need to reach port 9090, or every login says that the service is not available; and `management-ui/local/.env`
needs `IDENTITY_BASE_URL`.

An access token for part 5, from the client app `admin`:

```shell
curl -s -u admin:secret -d 'grant_type=client_credentials&scope=admin:full-access' \
  http://local.api.vauthenticator.com:9090/oauth2/token
```


- [ ] CI is green on the last commit of `485-identity-server-split`, e2e included
- [ ] The images you install have the tag `485-identity-server-split`, not `latest`: AS, IS, CS and management-ui
- [ ] AS and IS have two different databases
- [ ] AS and IS have the same `password-encoder.implementation` settings
- [ ] You can read the emails that are sent (MailHog in the local stack, http://localhost:8025)
- [ ] You have two client apps to test with: one with `openid profile email` only, one with the admin scopes you need

## 1. Fresh installation

- [ ] **[must]** All servers start, whichever of AS and IS starts first
- [ ] **[must]** Tenant Setup runs in this order: CS, IS, AS
- [ ] The first administrator receives the emails, verifies the email and logs in to management-ui
- [ ] From outside the cluster, `/internal/password-check` and `/actuator` of the IS cannot be reached
- [ ] The IS answers `/api/roles` with `401` without a token

## 2. What a person does in the browser

- [ ] **[must]** Sign up: the welcome and verification emails arrive **once each**, and their links open the AS
- [ ] Before the email is verified, login is refused
- [ ] **[must]** After verification, login works and the app receives its tokens
- [ ] Sign up again with the same email: refused, and the first account still works
- [ ] A password that breaks the policy is refused, with a clear message
- [ ] **[must]** Forgotten password: the email arrives, the new password works, the old one does not
- [ ] The same reset link used again is refused
- [ ] A reused password is refused, when the history is configured
- [ ] **[must]** Forced password change: with the action set by an admin, the person must choose a new password before reaching
      the app, once only
- [ ] Logout, then login again

## 3. MFA

- [ ] **[must]** App that requires MFA, account just verified: the code arrives by email and login completes
- [ ] A wrong code is refused, then the right one is accepted
- [ ] Add an SMS or authenticator device: the email device is still in the list
- [ ] Remove the email device while another one exists, then log in again: it does **not** come back
- [ ] Change the default device: the next code uses it

## 4. Locks

- [ ] **[must]** Five wrong passwords lock the account, and the right password is refused while the lock lasts (1 minute by default)
- [ ] After that minute the right password works
- [ ] An account locked by an admin stays locked after that minute
- [ ] An admin unlocks an account under a failed-login lock: login works at once
- [ ] A username that does not exist gets the same message as a wrong password

## 5. REST API with an access token

These are on the **IS address** now, with the same path, JSON and scope. An Administrator's token works on all of them.

| Check | Endpoint | Scope |
|---|---|---|
| ☐ **[must]** Change the password of the token's account: the new one works | `PUT /api/accounts/password` | `admin:change-password` |
| ☐ The same with a token that has only `openid`: `403` | `PUT /api/accounts/password` | |
| ☐ **[must]** Ask for a password reset: the email arrives | `PUT /api/reset-password-challenge` | `admin:reset-password` |
| ☐ **[must]** Set the new password with the ticket of that email | `PUT /api/reset-password/{ticket}` | none, the ticket is the proof |
| ☐ The same with a client app's own token, such as the one of part 0: `403` | `PUT /api/accounts/password` | |
| ☐ Sign up: `201`; roles and groups in the request are ignored | `POST /api/accounts` | `admin:signup` |
| ☐ Send the verification email again | `PUT /api/verify-challenge` | `admin:email-verify` |
| ☐ Update the profile of the token's account | `PUT /api/accounts` | |
| ☐ Read an account | `GET /api/admin/accounts/{email}/email` | `admin:account-reader` |
| ☐ Update an account | `PUT /api/admin/accounts` | `admin:account-writer` |
| ☐ List, create and delete roles | `/api/roles` | `admin:role-reader`, `-writer`, `-eraser` |
| ☐ List, create and delete groups, and set their roles | `/api/groups` | `admin:group-reader`, `-writer`, `-eraser` |

These stay on the **AS address**:

- [ ] The old addresses are gone: `GET /api/roles` answers `404`, `PUT /api/accounts` `405`, and `POST /api/accounts` with a
      token `403`
- [ ] The two reset calls above work here too: the login pages use them
- [ ] Client applications, keys, `/api/password` (generates a secret) and `/api/mfa/**` answer as before
- [ ] An ID token used in place of an access token is refused by the IS with `401`

## 6. management-ui and tokens

- [ ] **[must]** Accounts: search, edit, lock, unlock and force a password change
- [ ] **[must]** Give a role to an account: it is in the token after the next login
- [ ] Roles: create, edit, delete
- [ ] Password lifecycle: create a rule and a bulk rule, delete them, and see one fire
- [ ] Client applications: create one and generate its secret
- [ ] Keys and templates pages work as before
- [ ] A person without the administrator role cannot change an administrator's account
- [ ] Access token, ID token and `/userinfo` of the same account have the same claims as on 0.10, groups included
- [ ] Token refresh works, and shows a role changed in the meantime as 0.10 does

## 7. Upgrade from 0.10

Follow `identity-server/docs/upgrade-0.11.md`, 17 steps, on a **copy** of a 0.10 database. 0.11 is not
released yet: where the guide names its tag, charts or images, use this branch, `helm-charts/charts` and the images with the
tag `485-identity-server-split`, which CI pushes. Run no Tenant Setup. Before you start, prepare in it: a normal account, a locked one, one in a group, one with a forced password change, one with MFA devices, one
with a removed email device, and a password lifecycle rule.

- [ ] Note how long both servers are down: this is the downtime of your real upgrade
- [ ] **[must]** `identity-server/upgrade/0.11-copy-accounts.sh` ends with "Copied, with equal counts and checksums in the two databases"
- [ ] **[must]** Existing people log in with their **old password**, with no reset
- [ ] The locked account is still locked, the forced change is still asked, the group is still in the token
- [ ] MFA devices are still there, and the removed email device did not come back
- [ ] The lifecycle rule is in management-ui and fires
- [ ] Everybody logs in once: login sessions do not survive the upgrade
- [ ] A refresh token of 0.10 still works. Exception, as in 0.10: an account in exactly one group has to log in again
- [ ] A verification or reset link sent before the upgrade is refused, and a new one works
- [ ] Running the script a second time is refused and changes nothing
- [ ] **[must]** Going back: before the old tables are dropped, start 0.10 on its own database, and login works
- [ ] After the old tables are dropped (`0.11-drop-old-tables.sql`), everything above still works
- [ ] With the charts: `helm upgrade --reuse-values` over 0.10 stops and says what to do; your values with `-f` work

## 8. When something is down

| Stop | Expected |
|---|---|
| ☐ **[must]** the IS (`docker compose stop identity-server` in `e2e`), then log in | the page says the service is not available, not "wrong password"; login works once it is back (`start`), with no restart |
| ☐ the IS, then refresh a token | `503`; the **same** refresh token works afterwards |
| ☐ the IS, then call `/userinfo` | `503` |
| ☐ the IS, with a forced password change pending | the app is not reached |
| ☐ the IS, then ask for a `client_credentials` token | works |
| ☐ the AS, then call the IS with a token issued before | works, once the IS has already fetched the keys |
| ☐ Redis | the same as 0.10: login answers with an error; it recovers by itself |
| ☐ Kafka or the CS, then log in with a password | works; the emails depend on them |

- [ ] Many logins at once (more than 30 on one AS): some may read that the service is not available, but token refresh and
      `/userinfo` go on
- [ ] The failed attempts made while the IS was down did not lock anyone

## 9. Operations

- [ ] Two replicas of the IS: a lock or a role change made on one is seen by the other at once at login
- [ ] A signing key rotated in the AS: logins go on, and the IS accepts new tokens without a restart
- [ ] The IS has health, metrics, traces and logs, and a login is one trace across AS and IS
- [ ] **[must]** No password, hash, ticket or link in the logs of the three servers after all these tests
- [ ] In the events and logs of a login, the IP address is the person's, not the AS's
- [ ] External Kafka: with only the documented topics and permissions, emails arrive
- [ ] Login time under your usual load is acceptable: each login now has a call between servers

## 10. Decide

- [ ] Every **[must]** passes, and each other failure is fixed or accepted by you
- [ ] The 0.11 upgrade notes were enough to do part 7 without other help
- [ ] You have read the PR from `485-identity-server-split` to `main`

Write down what fails with: the check, the time, the server and the trace id. Each fix is a new PR into the feature branch.
