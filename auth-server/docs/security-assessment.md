# VAuthenticator — Security Assessment & Remediation Tracker

> Status: **IN PROGRESS — dependency CVEs patched (2026-08-28), design/config findings still open.**
> Date of review: 2026-06-09
> Reviewed branch: `helm-chart-revamp`
> Scope: `auth-server` (Spring Boot 4.0.6 / Kotlin 2.3.21 / Java 25), plus `helm-charts` runtime config.
> Spec basis: `auth-server/AGENTS.md`.

This is a working document. Each finding has a stable ID (`VA-SEC-NN`), a severity, concrete
file references, impact, a recommended fix, and a checkbox to track remediation. Pick up future
work from the **Suggested remediation order** section at the bottom.

At the time of this review the framework stack was current, so the findings below are about
**design and configuration gaps**, not stale-dependency CVEs. That assumption has since been
disproven for at least one dependency: see the **2026-08-28 update** under VA-SEC-12. GitHub's
Dependabot alerts (`https://github.com/mrFlick72/vauthenticator/security`) are now the source of
truth for dependency-CVE status; this doc covers design/config only, plus cross-references where
a dependency CVE sharpens a design finding.

**2026-08-28** — issue [#349](https://github.com/mrFlick72/vauthenticator/issues/349) / PR
[#350](https://github.com/mrFlick72/vauthenticator/pull/350) patched the following Dependabot
alerts across the monorepo (not itemized as VA-SEC findings since they're plain version bumps,
not design gaps): `com.hubspot.jinjava:jinjava` 2.8.1→2.8.3 (CVE-2026-25526, critical — see
VA-SEC-12), `org.bouncycastle:bcpkix-jdk18on` 1.81→1.84 (medium — see VA-SEC-04), plus 14 npm
alerts in `auth-server/src/main/frontend` and 8 in `management-ui/src` (webpack, @babel/core,
fast-uri, lodash, minimatch, nanoid, picomatch, postcss, serialize-javascript, yaml, ajv,
react-router/react-router-dom).

---

## Methodology — what was reviewed

- Both Spring Security filter chains: `config/WebSecurityConfig.kt`, `config/AuthorizationServerConfig.kt`.
- Every `/api/**` controller and its authorization story (scope rules vs. in-controller `PermissionValidator`).
- OAuth2/OIDC client adaptation and token settings: `oauth2/registeredclient/ClientAppRegisteredClientRepository.kt`.
- MFA enrollment / challenge / verification: `mfa/**`.
- Key management crypto (non-KMS path): `keys/adapter/java/**`.
- Password reset / change / policy: `password/**`, `ticket/**`.
- Runtime configuration: `src/main/resources/application.yml`, `local/application.yml`,
  `helm-charts/charts/vauthenticator/templates/vauthenticator.yaml`.
- Verified absence of method security: no `@EnableMethodSecurity` / `@PreAuthorize` / `@Secured` anywhere.

---

## Finding summary

| ID | Severity | Title |
|----|----------|-------|
| VA-SEC-01 | **Critical** | Admin account / role / group APIs have no authorization (privilege escalation) |
| VA-SEC-02 | **Critical** | Actuator endpoints unauthenticated (tenant-setup, database-clean-up, shutdown, env, heapdump) |
| VA-SEC-03 | **High** | No anti-automation: login + MFA OTP + reset are brute-forceable |
| VA-SEC-04 | **High** | Signing keys & MFA secrets wrapped with AES/ECB, unauthenticated (non-KMS) |
| VA-SEC-05 | **High** | OAuth2 consent always bypassed; refresh tokens reused, not rotated |
| VA-SEC-06 | **Medium** | Signup trusts caller-supplied `authorities`/`groups` |
| VA-SEC-07 | **Medium** | Fail-open authorization in the session/client validation path |
| VA-SEC-08 | **Medium** | Clickjacking protection disabled globally; no CSP |
| VA-SEC-09 | **Medium** | Weak/insecure shipped defaults (Security TRACE logging, minSize=1, committed sample key, `println`) |
| VA-SEC-10 | **Low** | CORS fragility (credentialed + `allowedHeaders:*` + `*` default origin) |
| VA-SEC-11 | **Low** | Missing cookie/transport hardening (Secure/SameSite/channel) |
| VA-SEC-12 | **Low** | Jinjava email templates = privileged code execution surface (document & gate) |
| VA-SEC-13 | **Low** | Possible flag-mapping bug: `accountNonLocked` decoded from `credentialsNonExpired` |
| VA-SEC-14 | **Medium** | `WebSecurityConfig` scope rule for email-template read never matches; falls back to authenticated-only |
| VA-SEC-15 | **Medium** | `admin:account-writer` can self-grant `VAUTHENTICATOR_ADMIN` via caller-supplied `authorities`; `admin:client-app-writer` can take over or grant the Full-Access Scope |
| VA-SEC-16 | **Low** | `WebSecurityConfig` `/api/accounts` `permitAll()` matcher had no HTTP-method qualifier, covering self-service `PUT` too |
| VA-SEC-17 | **High** | Self-service `PUT /api/accounts` took `username`, `groups` and mandatory action from the request body |
| VA-SEC-18 | **Medium** | `PUT /api/reset-password/{ticket}` redeemed tickets issued for any flow, including MFA enrolment |
| VA-SEC-19 | **High** | MFA verification (login and association) fails open on an unknown, foreign or missing device |

---

## CRITICAL

### VA-SEC-01 — Admin account / role / group APIs have no authorization
- [x] Fixed
- [x] Tests added

**2026-09-05 update — Role/Group portion fixed:** `RoleEndPoint` and
`GroupEndPoint` now call `permissionValidator.validate(principal, Scopes.from(...))` with new
`admin:role-{reader,writer,eraser}` / `admin:group-{reader,writer,eraser}` scopes (3-tier, matching
`ClientApplicationEndPoint`'s convention; see issue
[#362](https://github.com/mrFlick72/vauthenticator/issues/362), ADR
`docs/adr/0001-role-group-admin-scope-authorization.md`).

**2026-09-05 update — Account portion fixed:** `AdminApiAccountEndPoint` now calls
`permissionValidator.validate(principal, Scopes.from(...))` with new flat 2-tier
`admin:account-reader` (`GET /api/admin/accounts/{email}/email`) / `admin:account-writer`
(`PUT /api/admin/accounts`) scopes — 2-tier rather than 3-tier since this controller has no delete
endpoint (see issue [#364](https://github.com/mrFlick72/vauthenticator/issues/364), ADR
`docs/adr/0002-admin-account-scope-authorization.md`). This closes VA-SEC-01, but note
`admin:account-writer` can still be used to self-grant `VAUTHENTICATOR_ADMIN` via the `authorities`
field on the request — that narrower risk is deliberately deferred and tracked separately as
**VA-SEC-15**.

**Where:**
- `account/api/AdminApiAccountEndPoint.kt:14` (`GET /api/admin/accounts/{email}/email`), `:21` (`PUT /api/admin/accounts`)
- `account/domain/AccountUpdateAdminAction.kt:13` (writes `authorities`, `enabled`, `accountNonLocked` from request body)
- `role/api/RoleEndPoint.kt:15` (`GET /api/roles`), `:19` (`PUT /api/roles`), `:25` (`DELETE`)
- `role/api/GroupEndPoint.kt:11` (`GET /api/groups`), `:17`, `:23`, `:29` (`PUT /api/groups/{id}/roles`)
- `config/WebSecurityConfig.kt:141` — catch-all `.requestMatchers("/api/**").authenticated()`

**Problem:** These controllers neither call `permissionValidator` nor have a scope rule in
`WebSecurityConfig`. There is no method security in the codebase. So they resolve to the
catch-all rule requiring only a **valid token** — any authenticated principal qualifies,
including a normal end-user's `openid` access token.

**Impact (vertical privilege escalation / account takeover):**
- `PUT /api/admin/accounts` with `{"email":"me@x","accountLocked":false,"enabled":true,"authorities":["VAUTHENTICATOR_ADMIN","admin:full-access"]}`
  grants admin to any account.
- `GET /api/admin/accounts/{email}/email` enumerates accounts and discloses their authorities + lock/enabled state.
- `PUT /api/roles` / `PUT /api/groups/{id}/roles` define and bind authorities.
- `GET /api/roles` / `GET /api/groups` disclose the full role/group and permission structure to any
  authenticated principal — lower severity than the writes above, but still no authorization check.

**Why it's a likely oversight:** the correct pattern already exists — `ClientApplicationEndPoint`,
`MfaEnrolmentAssociationEndPoint`, `EMailVerificationEndPoint`, `AccountEndPoint` (signup),
`RestPasswordEndPoint` all call `permissionValidator.validate(principal, Scopes.from(...))`.
These three were missed.

**2026-09-06 update — `KeyEndPoint` migrated to the same in-controller pattern:** `KeyEndPoint`
(`/api/keys*`) was never part of this finding (it already had working `WebSecurityConfig`
`hasAnyAuthority(...)` rules), but it was the last admin controller relying solely on filter-chain
config instead of `permissionValidator.validate(...)`. Issue [#367](https://github.com/mrFlick72/vauthenticator/issues/367)
migrated it for testability (unit-testable authorization without a full Spring Security filter
chain) and consistency; see ADR `docs/adr/0003-key-endpoint-scope-authorization.md`. No scope or
behavior changes — `admin:key-reader`/`admin:key-editor` are unchanged.

**2026-10-16 update — last `WebSecurityConfig` scope rules removed (#369, #340, PR #388):**
`PasswordGeneratorEndPoint` (`POST /api/password`, `admin:generate-password`) and
`ChangePasswordEndPoint` (`PUT /api/accounts/password`, `admin:change-password`) now validate
in-controller, and their `hasAnyAuthority(...)` rules are gone. `GET /api/mfa/enrollment` now
requires `mfa:enrollment` (JWT, or the session's client app). `WebSecurityConfig` no longer holds
any `/api` scope rule, only `permitAll()` for anonymous paths and the `/api/**` `.authenticated()`
catch-all. See ADR `docs/adr/0007-jwt-only-api-authentication-per-controller.md`.

**Fix:**
- Add explicit scope/role rules in `WebSecurityConfig` for `/api/admin/**`, `/api/roles/**`,
  `/api/groups/**` (e.g. require `ADMIN_FULL_ACCESS` or a dedicated account-admin scope + `VAUTHENTICATOR_ADMIN`).
- Add in-controller `permissionValidator.validate(...)` to match the rest of the codebase.
- Consider `@EnableMethodSecurity` + `@PreAuthorize` as defense-in-depth so a future missed
  route fails closed rather than open.

---

### VA-SEC-02 — Actuator endpoints unauthenticated
- [ ] Fixed
- [ ] Tests added

**Where:**
- `local/application.yml:70-78` and **production** `helm-charts/charts/vauthenticator/templates/vauthenticator.yaml:149-162`:
  `management.endpoints.web.exposure.include: "*"`, `endpoint.shutdown.enabled: true`, `health.show-details: ALWAYS`, on a separate management port (9091 local / 8081 prod).
- `management/init/TenantSetUpEndPoint.kt` (`@Endpoint(id="tenant-setup")`, `@WriteOperation`)
- `management/cleanup/DatabaseTtlEntryCleanJobEndPoint.kt` (`@Endpoint(id="database-clean-up")`)
- No `SecurityFilterChain` covers the management context. Both app chains use `securityMatcher(...)`
  scoped to app paths, so nothing matches `/actuator/**`; a separate management port is not covered
  by the app's `HttpSecurity`.

**Impact:**
- `POST /actuator/tenant-setup` re-runs account/client/key bootstrap → can recreate default admin creds/clients.
- `POST /actuator/database-clean-up`, `POST /actuator/shutdown` → data loss / DoS.
- `/actuator/env`, `/actuator/heapdump`, `/actuator/configprops` → leak master key, DB/AWS creds.

Only mitigated if the management port is strictly network-isolated; the shipped config gives no in-app defense.

**Fix:**
- Dedicated `SecurityFilterChain` using `EndpointRequest.toAnyEndpoint()` requiring an admin authority on the management context.
- Restrict `exposure.include` to `health,info,prometheus`.
- Authenticate/authorize `tenant-setup` / `database-clean-up` / `shutdown` explicitly (or convert the
  state-changing ones to authenticated admin APIs rather than open actuator write operations).

---

## HIGH

### VA-SEC-03 — No anti-automation (brute force)
- [ ] Fixed
- [ ] Tests added

**Where:**
- No failed-login counter / lockout anywhere (`accountNonLocked` is only set by signup/verify/admin, never by a failure handler).
- MFA OTP: `mfa/domain/OtpMfa.kt:37-66` (`TaimosOtpMfa`), config `local/application.yml:18-21` → 6 digits, **600s** TTL, 600000 ms variance window, no attempt cap.
- Failure handlers `config/WebSecurityConfig.kt:218-230` just redirect; they don't throttle.

**Impact:** A first-factor holder can brute-force the 6-digit OTP within its 10-minute validity.
Password login is likewise unthrottled.

**Fix:** per-account + per-IP throttling and lockout on `/login`, `/mfa-challenge`, `/api/mfa/*`,
and reset endpoints; shorten OTP TTL to 30–120s; cap OTP verification attempts per challenge.

**2026-10-26 update — partially addressed (#211, ADR 0011):** the password step of `/login` now has a per-account
lockout: after `login.failed-login-lock.threshold` (default 5) consecutive wrong passwords the account gets a
Failed-Login Lock for `login.failed-login-lock.duration` (default 1m), see `docs/failed-login-lock.md`. Still open:
per-IP throttling, the MFA OTP (TTL and attempt cap), `/api/mfa/*` and the reset endpoints, so the finding stays open.

**2026-10-30 update — partially addressed (#339, ADR 0013, ADR 0014):** `POST /api/mfa/associate` checks at most five
codes per enrollment ticket, counted before each check so parallel requests cannot exceed it; enrolling the channel
again replaces the device's pending tickets instead of adding a fresh count beside them. Tickets now expire on read,
an MFA enrollment ticket after `ticket.ttl.mfa-enrollment` (default 5m). Still open: per-IP throttling, the login OTP
at `/mfa-challenge` (TTL and attempt cap) and the reset endpoints, so the finding stays open.

---

### VA-SEC-04 — AES/ECB unauthenticated key wrapping (non-KMS)
- [ ] Fixed
- [ ] Tests added

**Where:** `keys/adapter/java/JavaSecurityCryptographicOperations.kt:39` and `:48` —
`Cipher.getInstance("AES")` resolves to `AES/ECB/PKCS5Padding`. Wraps RSA private signing keys and TOTP secrets at rest.

**Impact:** ECB is deterministic, has no IV and no integrity (CWE-327). Tamperable, leaks structure.

**Fix:** `AES/GCM/NoPadding` with a random 96-bit IV stored with the ciphertext (and a versioned
format for migration), or use the KMS profile in production. Plan a re-encryption/migration path for existing stored keys.

**2026-08-28 update:** `org.bouncycastle:bcpkix-jdk18on` was bumped 1.81→1.84 in PR #350
(Dependabot #54, broken/risky cryptographic algorithm). That's an orthogonal library-level CVE
fix in a dependency that sits in this same non-KMS crypto path — it does not fix the AES/ECB
design issue documented above, which is still open.

---

### VA-SEC-05 — Consent always bypassed; refresh tokens reused
- [ ] Fixed
- [ ] Tests added

**Where:** `oauth2/registeredclient/ClientAppRegisteredClientRepository.kt:86`
(`requireAuthorizationConsent(false)` hardcoded — stored `autoApprove` ignored) and `:94`
(`reuseRefreshTokens(true)`).

**Impact:** No consent screen is ever shown, even for public/third-party clients. A leaked refresh
token stays replayable for its whole lifetime.

**Fix:** honor `autoApprove` (default to requiring consent for non-first-party clients); enable
refresh-token rotation, especially for public PKCE clients.

---

### VA-SEC-17 — Self-service account update trusted identity fields from the request body
- [x] Fixed
- [x] Tests added

**Where:** `account/domain/SaveAccount.kt` (before #393). The account to update was looked up by the
JWT identity (`principal.name`), but the saved account was built from the request body with only some
fields overridden from the stored one: `username`, `groups` and `mandatoryAction` came from the body.
`JdbcAccountRepository.save` upserts on `username` and rewrites that username's roles and groups;
the DynamoDB save is a full `putItem` keyed on `user_name`.

**Impact:** any user with a valid JWT for any client (the endpoint has no scope check by design)
could overwrite another account identified by the body `email` with their own password hash and roles,
add arbitrary groups to their own account, or clear a pending mandatory action such as a forced
password reset. A body without `email` upserted a row with an empty username instead of updating the
caller's account.

**Fix (#393):** `SaveAccount` starts from the stored account and only copies the profile fields
(first/last name, birth date, phone, locale) from the body. A body `email` that does not match the JWT
identity is rejected (`AccountOwnershipException` → `403`). The endpoint stays JWT-only without a scope.

### VA-SEC-19 — MFA verification (login and association) fails open on an unknown, foreign or missing device
- [x] Fixed
- [x] Tests added

**Where:** `mfa/domain/MfaVerifier.kt`: the `verifyAssociatedMfaChallengeFor` overloads (called from
`mfa/web/MfaController.kt` `POST /mfa-challenge`) and `verifyMfaChallengeToBeAssociatedFor` (called from
`MfaMethodsEnrollmentAssociation` for `POST /api/mfa/associate`). Found 2026-10-17 while grilling issue #338
(MFA device revocation). Confirmed by unit tests that failed before the fix.

**Impact:** `POST /mfa-challenge` treats "no exception" as success. The verifier returns without
throwing when `mfa-device-id` matches no device (`findBy(deviceId)` is `null`), when it names another
account's device (`findBy(deviceId)` is not scoped to the user, and the follow-up lookup by
`(userName, EMAIL_MFA_METHOD, channel)` is `null`), and when no `mfa-device-id` is sent and the account
has no default device (`getDefaultDevice(...) ?: return`). A user past the first factor can likely
skip the second factor by sending an arbitrary `mfa-device-id`. The lookup also hard-codes
`EMAIL_MFA_METHOD`.

Association has the same shape: when the ticket's `mfaDeviceId` no longer resolves,
`verifyMfaChallengeToBeAssociatedFor` returns without checking the code and `associate` then `save`s the
channel as associated with a new device id and key, so the channel is associated without proof of
possession. Before #338 no device row was ever deleted, so this needed an id that no longer resolves; device
revocation (#338) would make it reachable with any outstanding enrolment ticket.

**Fix:** `OtpMfaVerifier` resolves the device once by id (the given one, or the account's default) and
throws `MfaDeviceNotFoundException` when it is missing or belongs to another account, or when the account
has no default device. It then verifies the code with the device's own MFA Method and channel, so SMS
devices are no longer looked up as email. `MfaMethodsEnrollmentAssociation` rejects a ticket
(`InvalidTicketException`) whose device no longer exists or is no longer the device named in the ticket,
on both the code and the self-association path.

Associating a device now also makes it the Default Device when the account has none (before, only the
email-verification self-association set a default, so a device associated through `POST /api/mfa/associate`
on an account with an unverified email left it without one).

**Operational note:** an account that reaches an `mfa:always` login with no Default Device now fails the MFA
step instead of skipping it. Accounts that already have associated devices but no default stay in that state
until the holder calls `PUT /api/mfa/device` or associates another device; find them before deploying
(`database` profile:
`SELECT user_name FROM MFA_ACCOUNT_METHODS GROUP BY user_name HAVING bool_or(associated::boolean) AND NOT bool_or(default_mfa_method)`).

---

## MEDIUM

### VA-SEC-18 — Reset-password redeemed tickets of any flow
- [x] Fixed
- [x] Tests added

**Where:** `password/domain/resetpassword/ResetAccountPassword.kt` (before #393). Tickets of every flow
share one store, and `resetPasswordFromMailChallenge` loaded the ticket by id without checking which flow
issued it. `POST /api/mfa/enrollment` returns its ticket to the caller.

**Impact:** a client holding an MFA enrolment ticket for an account (scope `mfa:enrollment`) could redeem
it at `PUT /api/reset-password/{ticket}` and set that account's password.

**Fix (#393, ADR 0008):** reset-password tickets carry `purpose=resetPassword` in the ticket context and
`ResetAccountPassword` rejects any other ticket (`InvalidTicketException`). Tickets issued before the fix
have no purpose and are rejected.

### VA-SEC-06 — Signup trusts caller-supplied authorities
- [x] Fixed
- [x] Tests added

**Where:** `account/api/AccountEndPoint.kt:98` (`SignUpAccountConverter` maps
`representation.authorities`/`groups` onto the new account). Requires `admin:signup` scope.

**Impact:** A client with only `admin:signup` can mint an account carrying `VAUTHENTICATOR_ADMIN` /
`admin:full-access`, breaking separation between "create users" and "grant admin".

**Reference pattern:** the self-service `PUT /api/accounts` path keeps the stored authorities, groups and
identity and only takes profile fields from the body (`account/domain/SaveAccount.kt`, after VA-SEC-17).
Signup should do likewise — strip or whitelist authorities on creation.

**Partly mitigated (#365, ADR 0017):** signup checks administration before creating the account,
so a signup that carries `VAUTHENTICATOR_ADMIN` from a caller that is not an Administrator now
gets `403`. Signup still takes other caller-supplied roles and groups, so this
finding stays open.

**Fixed (#485, root ADR 0006):** a signup no longer sets roles or groups: both are ignored, and the
new account gets the default role.

---

### VA-SEC-07 — Fail-open authorization in session/client path
- [x] Fixed
- [x] Tests added

**Where:** `role/domain/PermissionValidator.kt:55` (`clientAppScopesValidation`) —
`clientApplicationRepository.findOne(clientAppId)?.let { if (!hasEnoughScopes) throw }`. If the client
doesn't resolve, the `?.let` is skipped and **no exception is thrown**, so authorization passes.
(Also note the `//todo to add scope validation for the admin:full-access scope` at `:17`.)

**Fix:** fail closed — throw when the client cannot be loaded.

**2026-10-16 — more callers reach this path (#386, ADR 0007):** `POST /api/accounts` (signup) and
`PUT /api/reset-password-challenge` now treat any non-JWT authentication, including a logged-in
session user, as "no bearer token" and authorize it through the session's client application.
Before #386 a logged-in session user got a `500` on these endpoints; now they go through this
fail-open code. `PUT /api/mfa/challenge` already did this for session callers. `GET /api/mfa/enrollment`
(#340), which had no permission check at all, now goes through the same session check
(`mfa:enrollment` on the session's client app) for the login MFA page. The fix above is
unchanged, but it now covers more traffic.

**2026-10-17 — fixed (#393, ADR 0008):** `clientAppScopesValidation` throws
`ClientApplicationNotResolvedException` (→ `403`) when the session has no client app or it
cannot be loaded, instead of authorizing. A missing session client app previously surfaced as an
unmapped `ClientApplicationNotFound` (`500`); it is now `403` as well.

---

### VA-SEC-08 — Clickjacking disabled globally; no CSP
- [ ] Fixed
- [ ] Tests added

**Where:** `config/WebSecurityConfig.kt:65` and `config/AuthorizationServerConfig.kt:148` —
`http.headers { it.frameOptions { it.disable() } }`. Login, MFA, consent, change-password pages are fully framable.

**Fix:** use `SAMEORIGIN` (sufficient for the OIDC `check_session_iframe`) instead of `disable()`;
add a `Content-Security-Policy` with `frame-ancestors` for the HTML pages.

---

### VA-SEC-09 — Weak/insecure shipped defaults
- [ ] Fixed
- [ ] Tests added

**Where:**
- `src/main/resources/application.yml:5-7` — `org.springframework.security.*: TRACE` as a packaged default (can log tokens/credentials).
- `local/application.yml:88-91` — password policy `minSize: 1`, `minSpecialSymbol: 1`.
- `local/application.yml:27` — sample master key committed in repo.
- `oauth2/clientapp/api/ClientApplicationEndPoint.kt:90-91` and `oidc/sessionmanagement/AuthorizeSessionState.kt:49` — `println(...)` diagnostics.

**Fix:** sane logging default (INFO/WARN), stronger baseline password policy, document the sample key
as dev-only (and ensure prod uses KMS or a secret-managed key), replace `println` with a logger.

---

### VA-SEC-14 — Email-template read scope rule never matches its endpoint
- [x] Fixed
- [x] Tests added

**2026-09-06 update — Fixed:** `EMailEndPoint` now calls
`permissionValidator.validate(principal, Scopes.from(...))` in both `getMailTemplate()` (requires
`admin:email-template-reader`) and `saveMailTemplate()` (requires `admin:email-template-writer`),
matching the in-controller pattern used everywhere else (see ADR
`docs/adr/0004-email-template-endpoint-scope-authorization.md`). Rather than patching the dead
`WebSecurityConfig` GET pattern to `/api/email-template/**` as originally suggested below, both
`WebSecurityConfig` rules for `/api/email-template*` were deleted outright — enforcement no longer
depends on a filter-chain pattern staying in sync with the controller's mapping. Issue
[#368](https://github.com/mrFlick72/vauthenticator/issues/368). A regression test
(`retrieving a mail template fails for insufficient scope`) pins the fix: it asserts 403 for a
principal without `admin:email-template-reader`, which is exactly the request VA-SEC-14 describes
as previously succeeding.

**Where:**
- `config/WebSecurityConfig.kt:115-120` — `.requestMatchers(HttpMethod.GET, "/api/email-template").hasAnyAuthority(Scope.MAIL_TEMPLATE_READER.content, ...)`.
- `communication/api/EMailEndPoint.kt:15` — the actual mapping is `GET /api/email-template/{emailType}`.

**Problem:** `PathPatternRequestMatcher` (used throughout `WebSecurityConfig`, see the import at
`:31`) requires an exact match for a pattern with no wildcard. `/api/email-template` never matches
a request to `/api/email-template/{emailType}`, so this rule is dead code — the GET falls through
to the catch-all `.requestMatchers("/api/**").authenticated()` instead. The sibling `PUT
/api/email-template` rule (`:122-127`) is unaffected, since that mapping has no path variable and
matches exactly.

**Impact:** Any authenticated principal (any valid token, any scope) can read any email template
via `GET /api/email-template/{emailType}`, not only callers holding `MAIL_TEMPLATE_READER` /
`ADMIN_FULL_ACCESS` / the admin role as intended. Information disclosure of internal communication
templates, not a privilege-escalation path.

**Fix:** change the matcher to `"/api/email-template/**"` (or `/api/email-template/{emailType}`)
so it actually covers the mapped path; add a test asserting a token with only `openid` gets 403 on
this route.

---

### VA-SEC-15 — Administration could be granted, removed or taken over by callers that are not Administrators

- [x] Fixed
- [x] Tests added

**Where (before #365):**
- `account/domain/AccountUpdateAdminAction.kt` — `execute()` copied `request.authorities` onto the
  stored account unconditionally; `PUT /api/admin/accounts` needs only `admin:account-writer`.
- `oauth2/clientapp/api/ClientApplicationEndPoint.kt` — `PUT /api/client-applications/{id}` stored
  the request's `scopes`, `PATCH .../client-secret` set any secret and `DELETE` removed any app, with
  only `admin:client-app-writer` / `admin:client-app-eraser`.

**Problem:** the `VAUTHENTICATOR_ADMIN` role on a token passes every scope check, and so does the
`admin:full-access` scope. The granular writer scopes could grant either one with no separate gate,
the same shape as **VA-SEC-06**.

**Impact:**
- Any caller holding `admin:account-writer` could give itself or any account `VAUTHENTICATOR_ADMIN`,
  or take it away from every Administrator.
- Any caller holding `admin:client-app-writer` could give a client app `admin:full-access`. It could
  also take over the default `admin` client app with its scopes left untouched, by setting a secret of
  its choice through `PATCH .../client-secret` or `PUT` with `storePassword`, then acting as `admin`
  through `client_credentials`.
- `admin:client-app-eraser` could delete it.

**Fix (#365, ADR 0017):**
- Only an Administrator can make someone an Administrator, or stop them being one. An Administrator
  is a JWT with `admin:full-access` or `VAUTHENTICATOR_ADMIN` (`JwtAuthenticationToken.isAdministrator()`);
  a browser session never is.
- Every use case that writes accounts or client apps checks before writing:
  - `AccountAdministration` rejects a `save`/`create` that adds or removes the role;
  - `ClientApplicationAdministration` rejects any `save`/`delete` of an app that has, or would get,
    the scope.
- `AdministrationArchitectureTest` fails the build if a writer skips the check.
- A rejection is `AdministrationRequiredException` → `403`, with nothing saved.
- Tenant setup is the single exemption, wired on `TenantSetUpAdministration` in `TenantInitConfig`.

**Related:** #428 (ADR 0018) extends the fix: only an Administrator manages an Administrator
account, so the granular scopes can no longer lock, disable or schedule lifecycle rules on one.
#429 (ADR 0019) keeps the granular `admin:*` scopes out of the rule: `admin:client-app-writer` grants
them to any client app that is not an Administrator, so it must be given only to trusted client apps. Keep
`VAUTHENTICATOR_ADMIN` in `vauthenticator.role.protected-from-delete` (the default).

---

## LOW / hygiene

### VA-SEC-10 — CORS fragility
- [ ] Fixed

`web/cors/DynamicCorsConfigurationSource.kt` sets `allowCredentials = true` with `allowedHeaders = ["*"]`;
clients are persisted with `AllowedOrigins.empty()` = `setOf("*")` (`oauth2/clientapp/domain/ClientApplication.kt:253`).
Exact-match resolution means it isn't directly exploitable today, but "*" in a credentialed config is a
footgun. Store explicit origins; avoid "*".

### VA-SEC-11 — Cookie/transport hardening
- [ ] Fixed

No `Secure`/`SameSite` cookie config or `requiresChannel().requiresSecure()` in code; relies on the
ingress. Set session cookie flags explicitly and consider HSTS.

### VA-SEC-12 — Jinjava templates are privileged code
- [ ] Documented / gated

`communication/adapter/JinJavaTemplateResolver.kt:8` renders admin-written email templates with account
data in context. Treat `admin:email-template-writer` as a code-execution-equivalent grant; document and
tightly control it (and consider Jinjava sandbox settings).

**2026-08-28 update — severity re-scored from Low to reflect a live CVE, not just a hypothetical
design risk:** Dependabot alert #23 (critical, CVE-2026-25526) found that Jinjava's sandbox itself
was bypassable via `ForTag` property access and `ObjectMapper`-based class instantiation, allowing
arbitrary Java class instantiation and filesystem reads regardless of app-level gating. This was
independent confirmation that the sandbox this finding relies on ("consider Jinjava sandbox
settings") could not be trusted below version 2.8.3. Fixed in PR #350 by bumping
`com.hubspot.jinjava:jinjava` 2.8.1→2.8.3. The **design-level ask in this finding — documenting and
tightly gating `admin:email-template-writer`, and revisiting Jinjava sandbox configuration now that
the underlying sandbox bug is patched — is still open.**

**2026-10-22 update (#290):** SMS templates (`PUT /api/sms-template`) are rendered by the same
`JinJavaTemplateResolver`, so `admin:sms-template-writer` is the same code-execution-equivalent grant
as `admin:email-template-writer` and falls under this finding.

### VA-SEC-13 — Possible flag-mapping bug
- [ ] Verified / fixed

`account/domain/Account.kt:148` decodes `accountNonLocked = it["credentialsNonExpired"] as Boolean`.
Verify this path; conflating the two flags could mis-lock/unlock accounts.

### VA-SEC-16 — `/api/accounts` `permitAll()` matcher covered `PUT` too
- [x] Fixed

**Where:** `config/WebSecurityConfig.kt:100` — `.requestMatchers("/api/accounts").permitAll()` had
no `HttpMethod` qualifier, so it matched both `POST /api/accounts` (signup — intentionally
pre-auth, per `Scope.SIGN_UP` checked in-controller) and `PUT /api/accounts` (self-service update,
`AccountEndPoint.kt:53`).

**Problem:** `PUT /api/accounts` was never actually reachable anonymously in practice, but only
because its controller method declares a non-nullable `principal: JwtAuthenticationToken`
parameter — an unauthenticated call fails at Spring's argument-binding boundary, not because any
explicit authorization rule rejected it. Same shape as VA-SEC-14: a `WebSecurityConfig` rule that
doesn't do what a reader would assume from the config alone.

**Fix:** scoped the matcher to `HttpMethod.POST, "/api/accounts"` so only signup is `permitAll()`;
`PUT /api/accounts` now falls through to the catch-all `.requestMatchers("/api/**").authenticated()`,
making the requirement explicit instead of implicit. Found and fixed alongside #364.

**2026-10-16 update (#386, ADR 0007):** the non-nullable `JwtAuthenticationToken` binding described
above is gone. `PUT /api/accounts` now binds `Authentication?` and calls
`PermissionValidator.jwtAuthenticationOf(...)`, so a caller without a bearer JWT, including a
logged-in session user, gets an explicit `401` instead of failing at argument binding (which gave
session callers a `500`).

---

## Suggested remediation order

1. **VA-SEC-01** and **VA-SEC-02** — drop-everything; reachable with no special preconditions, both look like oversights.
2. **VA-SEC-03** (brute force) and **VA-SEC-05** (consent/refresh) — core IdP correctness.
3. **VA-SEC-04** (AES-GCM) — needs a migration plan for already-stored keys.
4. **VA-SEC-06**, **VA-SEC-07**, **VA-SEC-14**, **VA-SEC-15** — small, high-value access-control fixes.
5. **VA-SEC-08**, **VA-SEC-09** — headers + defaults hardening.
6. Low/hygiene batch (**VA-SEC-10..13**).

## Notes / caveats for whoever picks this up

- No prod application.yml exists in-repo besides the Helm configmap; confirm real deployments don't override the
  insecure actuator exposure before downgrading VA-SEC-02 severity.
- Verify network isolation of the management port (8081/9091) in the actual cluster — it changes blast radius, not the fix.
- When fixing VA-SEC-01, mirror the existing `permissionValidator` pattern and add characterization tests in
  `src/test/kotlin/com/vauthenticator/server` next to the matching domain.
- Tests: `./mvnw test -pl auth-server -am` from the repo root. Security-related tests live under the same domain package names.
- Dependency CVEs (Jinjava, BouncyCastle, npm packages in both `auth-server/src/main/frontend`
  and `management-ui/src`) are tracked via GitHub Dependabot alerts, not as VA-SEC findings in
  this doc — see issue [#349](https://github.com/mrFlick72/vauthenticator/issues/349) / PR
  [#350](https://github.com/mrFlick72/vauthenticator/pull/350) for the 2026-08-28 sweep. Re-check
  `https://github.com/mrFlick72/vauthenticator/security/dependabot` periodically; VA-SEC-12 shows
  a dependency CVE can invalidate this doc's "framework stack is current" assumption for a
  specific library even when the overall stack is recent.
- **2026-09-07 — `WelcomeEMailEndPoint` dead session-param cleanup (not a VA-SEC finding):** while
  fixing VA-SEC-14, noticed `WelcomeEMailEndPoint.welcome()` called the 3-arg
  `PermissionValidator.validate(principal, session, scopes)` overload even though its `principal`
  parameter is a non-nullable `JwtAuthenticationToken` — same shape as **VA-SEC-16** (a rule/param
  that looks meaningful but can never actually fire, because an unauthenticated call already fails
  at Spring's argument-binding boundary before it matters). Unlike `AccountEndPoint.signUp`
  (nullable principal, genuinely reachable pre-auth, where the session-based client-app fallback is
  load-bearing), this endpoint had no real use for it. Not a vulnerability — already fail-closed via
  the non-null binding — just misleading/unnecessary code. Fixed by switching to the 2-arg
  `validate(principal, scopes)` and dropping the unused `HttpSession` parameter, matching
  `KeyEndPoint`/`EMailEndPoint`/`AdminApiAccountEndPoint`. See issue
  [#374](https://github.com/mrFlick72/vauthenticator/issues/374) / PR
  [#373](https://github.com/mrFlick72/vauthenticator/pull/373).
  *Later update:* the "fail-closed via the non-null binding" reasoning no longer applies. ADR 0006
  (#370) moved this endpoint to an explicit `401` for non-JWT callers, and ADR 0007 (#386) did the
  same for every JWT-only `/api/**` handler.
