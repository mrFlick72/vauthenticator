# Failed-Login Lock

## Abstract

When an account's **Consecutive Failed Logins** reach a configured threshold, the identity server locks the account with
a **Failed-Login Lock**: an account lock that ends on its own once the configured duration has passed. The domain
vocabulary is defined in [CONTEXT.md](../CONTEXT.md), and the design decision in
[ADR 0011](../../auth-server/docs/adr/0011-failed-login-lock-reuses-account-lock.md) of the authorization server, which
had the lock until 0.10.

The login page is the authorization server's. At each login it asks this server for a **Password Check**
(`POST /internal/password-check`), and this server counts, locks and releases.

The lock end is stored on the `ACCOUNT` row. With the account cache enabled, applying and lifting the lock evict the
cached account
([ADR 0012](../../auth-server/docs/adr/0012-postgresql-only-persistence-with-evict-on-write-caches.md)); the Password
Check itself never reads the cache.

### What counts

- Only wrong passwords on the login form count. A wrong MFA code or a failed password change does not.
- The count is per account (username) and consecutive: a successful login resets it, and so do applying the
  Failed-Login Lock, its expiry, and a period of one lock duration without a failure. Another lock, or an unlock by an
  admin, does not.
- Usernames with no account count for nothing.
- A login refused for the state of the account (locked, disabled, expired) is not counted, whatever the password. Neither
  is the right password of an account whose credentials have expired, which does not reset the count either.
- While the account is locked every login is refused, even with the right password, and the login page shows the same
  generic error as for any failed login. Those attempts do not extend the lock.
- When the identity server does not answer, nothing is counted
  ([identity-server.md](../../auth-server/docs/identity-server.md)).

### How the lock ends

The lock reuses the account's locked flag, marked as temporary by a lock end (`lockedUntil`) stored on the account.
There is no scheduler: at the first login attempt after the lock end, the account is unlocked before the password is
judged. Only an account that is unlocked gets a Failed-Login Lock, so locks set by signup (email verification), by an
admin, or by the `ACCOUNT_LOCK` password lifecycle action never expire on their own.

Applying and lifting the lock are conditional updates on the `ACCOUNT` row, so applying a lock never overwrites an admin
or lifecycle lock, and only one of several logins after expiry releases the lock and raises the event. The other changes
of an account start from the stored row, which they hold locked until they have written it, and a new password is written
on its own: neither undoes a lock applied meanwhile.

- **Admin save** (`PUT /api/admin/accounts`): only a change of `accountLocked` is an explicit lock or unlock. Saving
  `accountLocked: true` for an account under a Failed-Login Lock keeps it temporary; saving `false` ends it at once.
- **Email verification**: following a verification link unlocks the account, so it ends the lock too, without a
  `FailedLoginLockReleasedEvent`.
- **Password lifecycle**: the `ACCOUNT_LOCK` action firing on an account under a Failed-Login Lock makes the lock
  lasting ([password-lifecycle.md](password-lifecycle.md)).
- **Not affected**: sessions and tokens issued before the lock keep working; password reset neither lifts the lock nor
  is blocked by it.

`GET /api/admin/accounts/{email}/email` returns `lockedUntil` (an ISO-8601 instant, or `null` for a lasting lock or no
lock).

### Events

Both are raised inside the server, with the IP address, user agent and session reference of the request that caused
them: the browser's login, as the authorization server hands it on, or the admin's call. They are not published on Kafka;
the event logger writes them when it is on (`event.consumer.enable.logger-event-consumer`).

- `FailedLoginLockAppliedEvent`: payload (`FailedLoginLockApplied`) is the lock end. Raised when the lock is applied.
- `FailedLoginLockReleasedEvent`: payload (`FailedLoginLockRelease`) is the reason (`EXPIRED` or `ADMIN_UNLOCK`) and
  the lock end. Raised when the lock ends in one of these two ways. An expired lock is released at the next login
  attempt, so the event time can be later than the lock end, and there is no event if nobody tries to log in again.

A login with no client app (a direct `/login`) raises its events with no client app, not with the **System Client**,
which stands for actions the server starts itself
([ADR 0016](../../auth-server/docs/adr/0016-events-carry-request-context-captured-centrally-with-a-hashed-session-id.md)).

## Components

On the authorization server:

| Component | Role |
|---|---|
| `IdentityAuthenticationProvider` | Asks for the Password Check once per login on the login form, through the `PasswordChecker` port, and turns a refusal into the matching Spring exception. MFA and the password change do not go through it, so they count for nothing. |
| `RestClientPasswordChecker` | Answers the port by asking the identity server ([identity-server.md](../../auth-server/docs/identity-server.md)). |

On the identity server, in `password`, but for the admin save, which is in `account`:

| Component | Role |
|---|---|
| `InternalPasswordEndPoint` | `POST /internal/password-check`: answers `PROVEN` with the account, or `REFUSED` with the reason. |
| `CheckPassword` | The Password Check: reads the account, releases an expired lock, matches the password, and tells `FailedLoginLock` of a wrong or a proven one. |
| `FailedLoginLock` | The domain rules: count a failed login, apply the lock at the threshold, reset the count when the password is proven, release an expired lock. |
| `ConsecutiveFailedLogins` | Port for the failure count. `RedisConsecutiveFailedLogins` increments it and renews its expiry in one Lua script. |
| `FailedLoginLockRepository` | Port for applying and lifting the lock as conditional updates. `JdbcFailedLoginLockRepository` runs them as `UPDATE ... WHERE` statements on the `ACCOUNT` row. |
| `UpdateAccountAsAdmin` | The admin save: applies the lock rules for `accountLocked` and raises the `ADMIN_UNLOCK` event. |

## Sequence diagrams

Every adapter appears only as the port it implements (`«interface»`). Stores are marked `(database)` and `(Redis)`. The
diagrams are Mermaid, so GitHub renders them in place. "Login" stands for the authorization server: the form login
filter, the `IdentityAuthenticationProvider` that asks for the check, and the `ProviderManager` that publishes the
authentication events once it is answered. Everything to its right is the identity server; `InternalPasswordEndPoint`,
which only translates the request and the answer, is left out.

### 1. A wrong password below the threshold

The failure is counted; nothing else changes.

```mermaid
sequenceDiagram
    actor Browser
    participant Login as Login<br/>(authorization server)
    participant Check as CheckPassword
    participant Lock as FailedLoginLock
    participant AccountRepo as «interface»<br/>AccountRepository
    participant Counter as «interface»<br/>ConsecutiveFailedLogins
    participant AccountDB as Account store<br/>(database)
    participant Redis as Failure counts<br/>(Redis)

    Browser->>Login: POST /login (username, wrong password)
    Login->>Check: POST /internal/password-check<br/>(username, password, client app, request context)
    Check->>AccountRepo: accountFor(username)
    AccountRepo->>AccountDB: read account
    Check->>Check: not locked, the password does not match
    Check->>Lock: failedLogin(username, client app)
    Lock->>AccountRepo: accountFor(username)
    AccountRepo->>AccountDB: read account
    Note right of Lock: no account, or already locked:<br/>stop here, nothing is counted
    Lock->>Counter: increment(username, duration)
    Counter->>Redis: INCR + PEXPIRE (one Lua script)
    Counter-->>Lock: 3 (below the threshold)
    Check-->>Login: REFUSED, BAD_CREDENTIALS
    Note over Login: AuthenticationFailureBadCredentialsEvent
    Login-->>Browser: redirect to /login?error
```

### 2. A wrong password reaches the threshold

The count is reset and the lock is applied only if the account is still unlocked.

```mermaid
sequenceDiagram
    actor Browser
    participant Login as Login<br/>(authorization server)
    participant Check as CheckPassword
    participant Lock as FailedLoginLock
    participant Counter as «interface»<br/>ConsecutiveFailedLogins
    participant LockRepo as «interface»<br/>FailedLoginLockRepository
    participant Events as EventsDispatcher
    participant AccountDB as Account store<br/>(database)
    participant Redis as Failure counts<br/>(Redis)

    Browser->>Login: POST /login (username, wrong password)
    Login->>Check: POST /internal/password-check
    Note over Check: as in 1: the account is unlocked,<br/>the password does not match
    Check->>Lock: failedLogin(username, client app)
    Lock->>Counter: increment(username, duration)
    Counter->>Redis: INCR + PEXPIRE
    Counter-->>Lock: 5 (reaches or passes the threshold)
    Lock->>Counter: reset(username)
    Counter->>Redis: DEL
    Lock->>LockRepo: lockUntilIfUnlocked(username, now + duration)
    LockRepo->>AccountDB: UPDATE ACCOUNT SET account_non_locked = false, locked_until = ?<br/>WHERE username = ? AND account_non_locked = true
    alt one row updated
        LockRepo-->>Lock: true
        Lock->>Events: FailedLoginLockAppliedEvent(lockedUntil)
    else locked meanwhile (admin, lifecycle, another login)
        LockRepo-->>Lock: false
        Note right of Lock: no event, the existing lock is kept
    end
    Check-->>Login: REFUSED, BAD_CREDENTIALS
    Note over Login: AuthenticationFailureBadCredentialsEvent
    Login-->>Browser: redirect to /login?error
```

### 3. A login while the lock lasts

A locked account is refused whatever the password, so the attempt is neither counted nor extends the lock.

```mermaid
sequenceDiagram
    actor Browser
    participant Login as Login<br/>(authorization server)
    participant Check as CheckPassword
    participant Lock as FailedLoginLock
    participant AccountRepo as «interface»<br/>AccountRepository
    participant AccountDB as Account store<br/>(database)

    Browser->>Login: POST /login (username, any password)
    Login->>Check: POST /internal/password-check
    Check->>AccountRepo: accountFor(username)
    AccountRepo->>AccountDB: read account
    Note right of Check: locked, lockedUntil in the future
    Check->>Lock: releaseIfExpired(account, client app)
    Lock-->>Check: account unchanged (not expired yet)
    Check-->>Login: REFUSED, LOCKED: nothing is counted
    Note over Login: AuthenticationFailureLockedEvent
    Login-->>Browser: redirect to /login?error (the same generic error)
```

### 4. The first login after the lock end

The lock is lifted before the password is judged; the login then goes on as usual (1, 2 or 5).

```mermaid
sequenceDiagram
    actor Browser
    participant Login as Login<br/>(authorization server)
    participant Check as CheckPassword
    participant Lock as FailedLoginLock
    participant AccountRepo as «interface»<br/>AccountRepository
    participant LockRepo as «interface»<br/>FailedLoginLockRepository
    participant Counter as «interface»<br/>ConsecutiveFailedLogins
    participant Events as EventsDispatcher
    participant AccountDB as Account store<br/>(database)
    participant Redis as Failure counts<br/>(Redis)

    Browser->>Login: POST /login (username, password)
    Login->>Check: POST /internal/password-check
    Check->>AccountRepo: accountFor(username)
    AccountRepo->>AccountDB: read account
    Note right of Check: locked, lockedUntil in the past
    Check->>Lock: releaseIfExpired(account, client app)
    Lock->>LockRepo: releaseIfLockedUntil(username, lockedUntil)
    LockRepo->>AccountDB: UPDATE ACCOUNT SET account_non_locked = true, locked_until = NULL<br/>WHERE username = ? AND account_non_locked = false AND locked_until = ?
    alt one row updated
        LockRepo-->>Lock: true
        Lock->>Counter: reset(username)
        Counter->>Redis: DEL
        Lock->>Events: FailedLoginLockReleasedEvent(EXPIRED, lockedUntil)
        Lock-->>Check: account, unlocked
    else another login released it first, or the lock changed meanwhile
        LockRepo-->>Lock: false
        Lock->>AccountRepo: accountFor(username)
        AccountRepo->>AccountDB: read account
        Lock-->>Check: the stored account decides (no event)
    end
    Check->>Check: the account's state, then the password
    Check-->>Login: PROVEN or REFUSED
```

### 5. A correct password resets the count

```mermaid
sequenceDiagram
    actor Browser
    participant Login as Login<br/>(authorization server)
    participant Engine as LoginWorkflowEngine<br/>(authorization server)
    participant Check as CheckPassword
    participant Lock as FailedLoginLock
    participant Counter as «interface»<br/>ConsecutiveFailedLogins
    participant Redis as Failure counts<br/>(Redis)

    Browser->>Login: POST /login (username, correct password)
    Login->>Check: POST /internal/password-check
    Note over Check: the account is unlocked (or was just released, as in 4)<br/>and the password matches
    Check->>Lock: passwordProven(username)
    Lock->>Counter: reset(username)
    Counter->>Redis: DEL
    Check-->>Login: PROVEN, with the account
    Note over Login: AuthenticationSuccessEvent
    Login->>Engine: onAuthenticationSuccess
    Note right of Engine: the login workflow goes on (MFA, password change),<br/>see auth-server/docs/login-workflow.md
```

### 6. An admin saves an account under a Failed-Login Lock

The admin always sends the whole account; only a change of `accountLocked` is an explicit lock or unlock.

```mermaid
sequenceDiagram
    actor Admin as Admin client
    participant EP as AdminApiAccountEndPoint
    participant Permissions as ApiPermissions
    participant Save as UpdateAccountAsAdmin
    participant AccountRepo as «interface»<br/>AccountRepository
    participant Events as EventsDispatcher
    participant AccountDB as Account store<br/>(database)

    Admin->>EP: PUT /api/admin/accounts<br/>{email, accountLocked, ...}<br/>Bearer JWT
    EP->>Permissions: validate(authentication, admin:account-writer)
    Note right of Permissions: no JWT → 401, missing scope → 403
    EP->>Save: execute(request, admin client app)
    Save->>AccountRepo: update(email, change)
    AccountRepo->>AccountDB: read account (SELECT … FOR UPDATE)
    alt accountLocked: false (unlock)
        AccountRepo->>AccountDB: write account (locked_until = NULL)
        Save->>Events: FailedLoginLockReleasedEvent(ADMIN_UNLOCK, lockedUntil)
    else accountLocked: true (unchanged)
        AccountRepo->>AccountDB: write account (locked_until kept: still temporary)
    end
    EP-->>Admin: 204 No Content
```

Locking an unlocked account from the admin API (`accountLocked` changing to `true`) is a lasting lock, with no lock end.

## Configuration

On the identity server; in its chart `application.login.failedLoginLock`:

```yaml
login:
  failed-login-lock:
    threshold: 5    # consecutive failed logins that lock the account; 0 or less turns the feature off
    duration: 1m    # how long the lock lasts, and how long an idle failure count is kept
```

Both have the defaults shown, so the feature is on without any configuration. With a threshold of `0` no new locks
are applied, but existing ones still expire.

The failure count is kept in Redis under the key `identity:consecutive_failed_logins_<username>`.
