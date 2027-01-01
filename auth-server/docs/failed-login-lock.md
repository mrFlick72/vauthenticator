# Failed-Login Lock

## Abstract

When an account's **Consecutive Failed Logins** reach a configured threshold, VAuthenticator locks the account with a
**Failed-Login Lock**: an account lock that ends on its own once the configured duration has passed. The domain
vocabulary is defined in [CONTEXT.md](../CONTEXT.md), and the design decision in
[ADR 0011](adr/0011-failed-login-lock-reuses-account-lock.md).

The lock end is stored on the PostgreSQL `ACCOUNT` row. With the account cache enabled, applying and lifting the lock
evict the cached account ([ADR 0012](adr/0012-postgresql-only-persistence-with-evict-on-write-caches.md)).

### What counts

- Only wrong passwords on the login form count. A wrong MFA code or a failed password change does not.
- The count is per account (username) and consecutive: a successful login resets it, and so do applying or ending a
  lock and a period of one lock duration without a failure.
- Usernames with no account count for nothing.
- While the account is locked every login is refused, even with the right password, with the same generic login error
  as any failed login. Those attempts are not counted and do not extend the lock.

### How the lock ends

The lock reuses the account's locked flag, marked as temporary by a lock end (`lockedUntil`) stored on the account.
There is no scheduler: at the first login attempt after the lock end, the account is unlocked before the password is
checked. Only an account that is unlocked gets a Failed-Login Lock, so locks set by signup (email verification), by an
admin, or by the `ACCOUNT_LOCK` password lifecycle action never expire on their own. Applying and lifting the lock are
conditional updates on the `ACCOUNT` row, so applying a lock never overwrites an admin or lifecycle lock, and only one
of several logins after expiry releases the lock and publishes the release. Other account updates, such as an admin
save or a password reset or change, still save the whole account and the last write wins, so one that races a lock
being applied can erase it.

- **Admin save** (`PUT /api/admin/accounts`): only a change of `accountLocked` is an explicit lock or unlock. Saving
  `accountLocked: true` for an account under a Failed-Login Lock keeps it temporary; saving `false` ends it at once.
- **Password lifecycle**: the `ACCOUNT_LOCK` action firing on an account under a Failed-Login Lock makes the lock
  lasting.
- **Not affected**: sessions and tokens issued before the lock keep working; password reset neither lifts the lock nor
  is blocked by it.

`GET /api/admin/accounts/{email}/email` returns `lockedUntil` (an ISO-8601 instant, or `null` for a lasting lock or no
lock).

### Events

- `FailedLoginLockAppliedEvent`: payload (`FailedLoginLockApplied`) is the lock end. Published when the lock is
  applied.
- `FailedLoginLockReleasedEvent`: payload (`FailedLoginLockRelease`) is the reason (`EXPIRED` or `ADMIN_UNLOCK`) and
  the lock end. Published when the lock actually ends. An expired lock is released at the next login attempt, so the
  event time can be later than the lock end, and no event is published if nobody tries to log in again.

A login with no client app (a direct `/login`) publishes its events with no client app (`ClientAppId.empty()`), not
the System Client, which stands for actions the server starts itself
([ADR 0016](adr/0016-events-carry-request-context-captured-centrally-with-a-hashed-session-id.md)).

## Components

| Component | Role |
|---|---|
| `IdentityAuthenticationProvider` | Asks the `PasswordChecker` port once per login on the login form, and turns its refusal into the matching Spring exception. MFA and the password change do not go through it, so they count for nothing. |
| `RestClientPasswordChecker` | Answers the port by asking the identity server ([identity-server.md](identity-server.md)), which now counts and locks by the same rules. |
| `LocalPasswordChecker` | No longer used by the login, as the components below it that count. The Password Check on this server's tables: loads the account, releases an expired lock, checks the account's state and the password, and tells `FailedLoginLock` of a wrong or a proven password. |
| `FailedLoginLock` | The domain rules: count a failed login, apply the lock at the threshold, reset the count when the password is proven, release an expired lock. |
| `ConsecutiveFailedLogins` | Port for the failure count. `RedisConsecutiveFailedLogins` increments it and renews its expiry in one Lua script. |
| `FailedLoginLockRepository` | Port for applying and lifting the lock as conditional updates. `JdbcFailedLoginLockRepository` runs them as `UPDATE ... WHERE` statements on the `ACCOUNT` row. |
| `AccountUpdateAdminAction` | The admin save: applies the lock rules for `accountLocked` and publishes `ADMIN_UNLOCK`. |

## Sequence diagrams

Every adapter appears only as the port it implements (`«interface»`). Stores are marked `(database)` and `(Redis)`. The
diagrams are Mermaid, so GitHub renders them in place. "Spring Security" stands for the form login filter, the
`IdentityAuthenticationProvider` that asks for the check, and the `ProviderManager` that publishes the authentication
events once it is answered.

### 1. A wrong password below the threshold

The failure is counted; nothing else changes.

```mermaid
sequenceDiagram
    actor Browser
    participant Spring as Form login<br/>(Spring Security)
    participant Check as LocalPasswordChecker
    participant Lock as FailedLoginLock
    participant AccountRepo as «interface»<br/>AccountRepository
    participant Counter as «interface»<br/>ConsecutiveFailedLogins
    participant AccountDB as Account store<br/>(database)
    participant Redis as Failure counts<br/>(Redis)

    Browser->>Spring: POST /login (username, wrong password)
    Spring->>Check: check(username, password, client app)
    Check->>AccountRepo: accountFor(username)
    AccountRepo->>AccountDB: read account
    Check->>Check: not locked, the password does not match
    Check->>Lock: failedLogin(username, client app)
    Lock->>AccountRepo: accountFor(username)
    Note right of Lock: no account, or already locked:<br/>stop here, nothing is counted
    Lock->>Counter: increment(username, duration)
    Counter->>Redis: INCR + PEXPIRE (one Lua script)
    Counter-->>Lock: 3 (below the threshold)
    Check-->>Spring: refused, BAD_CREDENTIALS
    Note over Spring: AuthenticationFailureBadCredentialsEvent
    Spring-->>Browser: redirect to /login?error
```

### 2. A wrong password reaches the threshold

The count is reset and the lock is applied only if the account is still unlocked.

```mermaid
sequenceDiagram
    actor Browser
    participant Spring as Form login<br/>(Spring Security)
    participant Check as LocalPasswordChecker
    participant Lock as FailedLoginLock
    participant Counter as «interface»<br/>ConsecutiveFailedLogins
    participant LockRepo as «interface»<br/>FailedLoginLockRepository
    participant Events as EventsDispatcher
    participant AccountDB as Account store<br/>(database)
    participant Redis as Failure counts<br/>(Redis)

    Browser->>Spring: POST /login (username, wrong password)
    Spring->>Check: check(username, password, client app)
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
    Check-->>Spring: refused, BAD_CREDENTIALS
    Note over Spring: AuthenticationFailureBadCredentialsEvent
    Spring-->>Browser: redirect to /login?error
```

### 3. A login while the lock lasts

A locked account is refused whatever the password, so the attempt is neither counted nor extends the lock.

```mermaid
sequenceDiagram
    actor Browser
    participant Spring as Form login<br/>(Spring Security)
    participant Check as LocalPasswordChecker
    participant Lock as FailedLoginLock
    participant AccountRepo as «interface»<br/>AccountRepository
    participant AccountDB as Account store<br/>(database)

    Browser->>Spring: POST /login (username, any password)
    Spring->>Check: check(username, password, client app)
    Check->>AccountRepo: accountFor(username)
    AccountRepo->>AccountDB: read account
    Note right of Check: locked, lockedUntil in the future
    Check->>Lock: releaseIfExpired(account, client app)
    Lock-->>Check: account unchanged (not expired yet)
    Check-->>Spring: refused, LOCKED: nothing is counted
    Note over Spring: AuthenticationFailureLockedEvent
    Spring-->>Browser: redirect to /login?error (the same generic error)
```

### 4. The first login after the lock end

The lock is lifted before the password is checked; the login then goes on as usual (1, 2 or 5).

```mermaid
sequenceDiagram
    actor Browser
    participant Spring as Form login<br/>(Spring Security)
    participant Check as LocalPasswordChecker
    participant Lock as FailedLoginLock
    participant AccountRepo as «interface»<br/>AccountRepository
    participant LockRepo as «interface»<br/>FailedLoginLockRepository
    participant Counter as «interface»<br/>ConsecutiveFailedLogins
    participant Events as EventsDispatcher
    participant AccountDB as Account store<br/>(database)
    participant Redis as Failure counts<br/>(Redis)

    Browser->>Spring: POST /login (username, password)
    Spring->>Check: check(username, password, client app)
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
    Check-->>Spring: proven or refused
```

### 5. A correct password resets the count

```mermaid
sequenceDiagram
    actor Browser
    participant Spring as Form login<br/>(Spring Security)
    participant Check as LocalPasswordChecker
    participant Lock as FailedLoginLock
    participant Counter as «interface»<br/>ConsecutiveFailedLogins
    participant Engine as LoginWorkflowEngine
    participant Redis as Failure counts<br/>(Redis)

    Browser->>Spring: POST /login (username, correct password)
    Spring->>Check: check(username, password, client app)
    Note over Check: the account is unlocked (or was just released, as in 4)<br/>and the password matches
    Check->>Lock: passwordProven(username)
    Lock->>Counter: reset(username)
    Counter->>Redis: DEL
    Check-->>Spring: proven, with the account
    Note over Spring: AuthenticationSuccessEvent
    Spring->>Engine: onAuthenticationSuccess
    Note right of Engine: the login workflow goes on (MFA, password change),<br/>see login-workflow.md
```

### 6. An admin saves an account under a Failed-Login Lock

The admin always sends the whole account; only a change of `accountLocked` is an explicit lock or unlock.

```mermaid
sequenceDiagram
    actor Admin as Admin client
    participant EP as AdminApiAccountEndPoint
    participant PV as PermissionValidator
    participant Action as AccountUpdateAdminAction
    participant AccountRepo as «interface»<br/>AccountRepository
    participant Events as EventsDispatcher
    participant AccountDB as Account store<br/>(database)

    Admin->>EP: PUT /api/admin/accounts<br/>{email, accountLocked, ...}<br/>Bearer JWT
    EP->>PV: validate(authentication, admin:account-writer)
    Note right of PV: JWT only (ADR 0007):<br/>no JWT → 401, missing scope → 403
    EP->>Action: execute(request, admin client app)
    Action->>AccountRepo: accountFor(email)
    AccountRepo->>AccountDB: read account
    alt accountLocked: false (unlock)
        Action->>AccountRepo: save(account.unlock() + other fields)
        AccountRepo->>AccountDB: write account (locked_until = NULL)
        Action->>Events: FailedLoginLockReleasedEvent(ADMIN_UNLOCK, lockedUntil)
    else accountLocked: true (unchanged)
        Action->>AccountRepo: save(account + other fields)
        AccountRepo->>AccountDB: write account (locked_until kept: still temporary)
    end
    EP-->>Admin: 204 No Content
```

Locking an unlocked account from the admin API (`accountLocked` changing to `true`) is a lasting lock (`lock()`, no
lock end). The `ACCOUNT_LOCK` password lifecycle action firing on an account under a Failed-Login Lock also makes the
lock lasting, by clearing its end.

## Configuration

```yaml
login:
  failed-login-lock:
    threshold: 5    # consecutive failed logins that lock the account; 0 turns the feature off
    duration: 1m    # how long the lock lasts, and how long an idle failure count is kept
```

Both have the defaults shown, so the feature is on without any configuration. With a threshold of `0` no new locks
are applied, but existing ones still expire.

The failure count is kept in Redis under the key `consecutive_failed_logins_<username>`.

## Upgrading

The `ACCOUNT` table has a new nullable column. There is no migration tool, so existing PostgreSQL databases need:

```sql
ALTER TABLE ACCOUNT ADD COLUMN locked_until TIMESTAMP WITH TIME ZONE;
```
