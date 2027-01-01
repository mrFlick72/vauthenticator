# VAuthenticator Identity Server

Owns who the account holders are: their accounts, passwords, roles and groups. The authorization server asks it at every login and shows its account holders every page.

## Language

### Accounts

**Account**:
One person known to the tenant, named by their email: their profile, roles, groups, password and state. This server is the only one that keeps it; others ask, and keep no copy.
_Avoid_: user, identity, profile (only a part of it)

**Signup**:
The creation of an **Account** by, or on behalf of, the person it belongs to. It never says which roles or groups the account gets: a new account has the default role only, and stays locked until its email is verified.
_Avoid_: registration, provisioning

**Email Verification**:
The proof that an account holder reads the email of their **Account**, given by following a link that carries a **Ticket**. It enables and unlocks the account.
_Avoid_: activation, email association (an MFA matter of the authorization server)

**Password Check**:
This server's answer to whether a typed password belongs to an **Account** that may log in now. It is the only way another server learns anything about a password. Passing it is not being logged in: the authorization server's **Login Workflow** follows.
_Avoid_: login, authentication

**Challenge Issued**:
The fact that this server handed an account holder a link to prove something, for **Email Verification** or a password reset. It says nothing about how the account holder will hear of it, and this server never learns whether they did.
_Avoid_: mail sent

**Ticket**:
The one-time proof a password-reset or email-verification link carries. It belongs to one **Account** and one purpose, is used up when redeemed, and cannot be redeemed after its lifetime. The authorization server has Tickets of its own, for MFA enrollment.
_Avoid_: token, link (the ticket is what the link carries)

### Events

**System Client**:
The client identity that actions this server starts itself, such as the password lifecycle job, are attributed to, since no client app is involved. It is not used when a person acts without a client app, such as logging in directly: that action has no client app.
_Avoid_: anonymous client, null client

### Locks

**Account Lock**:
A locked account cannot log in. A lock is lasting — it comes from signup (until the email is verified), an admin, or the lock **Lifecycle Action**, and stays until an explicit unlock (email verification or an admin) — unless it is a **Failed-Login Lock**.
_Avoid_: disabled (a separate account state)

**Failed-Login Lock**:
An **Account Lock** applied automatically when **Consecutive Failed Logins** reach the configured threshold, which ends on its own once the configured lock duration has passed. Only an unlocked account gets one: failed logins against an already-locked account never turn its lasting lock into one that expires. An explicit unlock ends it at once; an explicit lock of an account that is unlocked is lasting, while re-stating "locked" for an account already under a **Failed-Login Lock** leaves it temporary. A **Lifecycle Action** that locks an account under a **Failed-Login Lock** makes the lock lasting. While it lasts, every login is refused, even with the right password; those attempts are not **Consecutive Failed Logins** and do not extend the lock. It only stops new logins: sessions and tokens issued before it keep working, and a password reset neither lifts it nor is blocked by it.
_Avoid_: block, lockout

**Consecutive Failed Logins**:
The number of wrong passwords given for an account since its last successful password check. It resets to zero when the password is proven, when a **Failed-Login Lock** is applied or expires, or when no failure has occurred for the lock duration. Only the password step counts: a wrong MFA code is not a failed login. Attempts against usernames with no account count for nothing.
_Avoid_: failed attempts (unqualified)

### Password lifecycle

**Password Lifecycle Rule**:
An admin-assigned timer on an account that applies a **Lifecycle Action** when its **Evaluation Interval** elapses. An account has at most one rule per **Lifecycle Action**; a rule belongs to its account and cannot exist without it.
_Avoid_: password expiry, password policy

**Evaluation Interval**:
The period between two consecutive firings of a **Password Lifecycle Rule**, counted from the rule's registration (or re-registration) for the first firing and from its **Last Evaluation** afterwards. It has a fixed length, expressed in seconds, and is not tied to the password's age.
_Avoid_: password age, expiry

**Last Evaluation**:
The moment a **Password Lifecycle Rule** last fired and applied its **Lifecycle Action**; it anchors the next **Evaluation Interval**.

**Account Pattern**:
A case-insensitive username pattern that selects accounts, where `*` matches any run of characters and everything else is literal; `*` alone selects every account. Registering a rule for an **Account Pattern** gives each account matching at that moment its own **Password Lifecycle Rule**, replacing any rule the account already has for that action; accounts created later are not covered.
_Avoid_: wildcard rule, group rule

**Lifecycle Action**:
What a **Password Lifecycle Rule** does to the account when it fires: force a password reset (recurring — fires every interval), or lock the account (one-shot — fires once, then the rule is spent).

### Roles

**Administrator** and **Full-Access Scope** are defined in `auth-server/CONTEXT.md`; the same rule holds here.

**Administrator Role**:
The role that makes an account holder an **Administrator**. It is a **Protected Role** in the default configuration; deleting it would take administration away from every account holder at once.
_Avoid_: admin authority

**Protected Role**:
A role that cannot be deleted because the system depends on it, such as the administrator role. Which roles are protected is set by configuration, not by an admin.
_Avoid_: system role, default role
