# VAuthenticator Authorization Server

The OAuth2/OIDC authorization server and the account, password, MFA and role concerns that sit behind it.

## Language

### Events

**System Client**:
The client identity that server-initiated actions (such as scheduled jobs) are attributed to when no real client app is involved. It is not used when a person acts without a client app, such as logging in directly: that action has no client app.
_Avoid_: anonymous client, null client

### Login

**Login Workflow**:
The steps an account holder must pass, after proving their password, before a client app accepts the session: today the MFA challenge (for apps that require it) and the mandatory password change. The workflow is checked on every authorization request, not only right after the password: each **Passed Step** is skipped, every other step is evaluated again. Reaching a step's page does not pass it. Steps run in a fixed order (MFA before password change). A login with no client app asking runs only the steps that do not depend on an app; the others wait for the first authorization request.
_Avoid_: next hop

**Passed Step**:
A **Login Workflow** step the account holder actually completed in this session. It stays passed until the session ends (logout or expiry) or the password is proven again in the session (any new login starts the workflow fresh), and is not evaluated again on later authorization requests. A step that was skipped because it was not required is not passed; it is evaluated again next time.

**Login-Complete**:
A session is login-complete for a client app when every **Login Workflow** step that app requires has been passed. A session that proved the password but is not login-complete for the requesting app is sent back into the workflow instead of being logged into the app. It is judged per app: a session can be login-complete for one app and not for another.
_Avoid_: logged in (when the workflow is not complete), fully authenticated

**Second-Factor-Verified Session**:
A session in which the MFA challenge is a **Passed Step**. It counts for every client app that requires MFA for the rest of the session, so MFA is not presented again; a session that is login-complete only for an app without MFA is not second-factor-verified.
_Avoid_: MFA session, step-up

**Login Event**:
The recorded outcome of one check an account holder goes through while logging in: the password check or the MFA challenge, each either passed or failed (with the reason), together with where the attempt came from (IP address and user agent) and an opaque reference to the session it happened in. The session gets a new reference when the password is proven, so checks before and after that moment do not share one. One login produces one Login Event per check attempted. Reaching **Login-Complete** is not itself a Login Event; consumers such as a login history derive it from the Login Events.
_Avoid_: login audit, auth event (for checks that are not part of a login, such as API token validation)

**Account Lock**:
A locked account cannot log in. A lock is lasting — it comes from signup (until the email is verified), an admin, or the lock **Lifecycle Action**, and stays until an explicit unlock (email verification or an admin) — unless it is a **Failed-Login Lock**.
_Avoid_: disabled (a separate account state)

**Failed-Login Lock**:
An **Account Lock** applied automatically when **Consecutive Failed Logins** reach the configured threshold, which ends on its own once the configured lock duration has passed. Only an unlocked account gets one: failed logins against an already-locked account never turn its lasting lock into one that expires. An explicit unlock ends it at once; an explicit lock of an account that is unlocked is lasting, while re-stating "locked" for an account already under a **Failed-Login Lock** leaves it temporary. A **Lifecycle Action** that locks an account under a **Failed-Login Lock** makes the lock lasting. While it lasts, every login is refused, even with the right password; those attempts are not **Consecutive Failed Logins** and do not extend the lock. It only stops new logins: sessions and tokens issued before it keep working, and a password reset neither lifts it nor is blocked by it.
_Avoid_: block, lockout

**Consecutive Failed Logins**:
The number of wrong passwords given for an account since its last successful password check. It resets to zero when the password is proven, when a **Failed-Login Lock** is applied or ends, or when no failure has occurred for the lock duration. Only the password step counts: a wrong MFA code is not a failed login. Attempts against usernames with no account count for nothing.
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

### MFA

**MFA Device**:
One **MFA Method** on one **MFA Channel**, registered to an account under its own id. Within an account a channel identifies at most one device; a removed device's id is never reused, so enrolling the same channel again yields a new device.
_Avoid_: MFA method (for the device), enrollment (as a noun)

**MFA Method**:
The kind of second factor a device uses: email or SMS.

**MFA Channel**:
The destination codes are sent to: an email address or a phone number.

**Enrolled**:
A device that is registered but whose code has not yet been confirmed. It does not count as a second factor. The account holder can enroll its channel again (same device, new code), for instance after the first code expired; the new attempt replaces the earlier one; a channel whose device is already **Associated** cannot be enrolled again.

**Associated**:
A device whose code has been confirmed by the account holder. Only associated devices count as a second factor at login.

**Association Failure**:
An attempt to confirm an enrolled device that does not make it **Associated**, for one of three reasons: the code is wrong (the same attempt can be retried with another code, up to a limit after which the attempt is no longer valid), the attempt is no longer valid (expired, already used, or its device was revoked meanwhile — the device must be enrolled again), or the device is already associated (nothing is left to confirm).
_Avoid_: invalid ticket (for the wrong-code case)

**Default Device**:
The associated device a challenge goes to when the caller does not name one.

**Revoke**:
The account holder takes a device off their account; it can no longer receive or verify challenges. An account's last associated device cannot be revoked, nor can its **Default Device** until another device is made default; enrolled devices can always be revoked. Revoking a device is distinct from revoking a ticket or a token.
_Avoid_: remove, delete

### Tickets

**Ticket**:
The one-time proof a multi-step flow hands out — an MFA enrollment, a reset-password link, an email-verification link — and redeems later. It belongs to one account and one purpose, works only for that flow, is used up when redeemed, and cannot be redeemed after its lifetime, which depends on the purpose.
_Avoid_: token (a separate OAuth2 concept), link (the ticket is what the link carries)

### Communication

**Communication Request**:
The authorization server asking for one email or SMS of a given **Email Type** or **SMS Type** to be sent to one destination (an email address or a phone number). It carries everything needed to render and deliver it — the destination, the locale and the values of its **Placeholders** — so the sender needs no account data of its own. Rendering and delivery happen elsewhere and later: making the request does not mean the message was delivered, and the authorization server never learns whether it was. A request that carries something with a lifetime — a code, or a link carrying a **Ticket** — is valid only as long as what it carries; past that deadline it is never delivered, so a late code or a dead link never reaches the account holder. The account holder's remedy for a message that never arrives is to ask for it again.
_Avoid_: message (the transport's unit), notification

**Email Type**:
The purpose an email is sent for — welcome, email verification, password reset, or the MFA challenge; each type has exactly one **Email Template**.

**Email Template**:
The admin-editable document an email of a given **Email Type** is rendered from. It is stored and edited as exact text: what an admin saves is what is rendered, character for character.
_Avoid_: email body, mail content

**Placeholder**:
A marked spot in an **Email Template** or **SMS Template** that is filled with per-message values (the account holder's name, a code, a link) when the message is rendered. Placeholder syntax belongs to the rendering engine, which may change; outside rendering, a placeholder is just part of the template's text.

**SMS Type**:
The purpose an SMS is sent for; each type has exactly one **SMS Template**. Today the only type is the MFA challenge; more purposes may be added later.

**SMS Template**:
The admin-editable text an SMS of a given **SMS Type** is rendered from. It mirrors the **Email Template** of an **Email Type**: an SMS whose template has not been set up cannot be sent.
_Avoid_: SMS message (for the template)

**Default Template**:
The **Email Template** or **SMS Template** text that ships with the communication server for each **Email Type** and **SMS Type**. It is only a starting point: a tenant gets it once, through the **Tenant Setup**, and admins change it from there.
_Avoid_: fallback template, built-in template

### Pages

**Page**:
One screen the authorization server shows to an account holder in the browser, such as login, the MFA challenge, signup, password reset or an error. It is served from the tenant's storage, not from the authorization server itself.
_Avoid_: view, screen, bundle (the compiled file is how a page is delivered, not what it is)

**Default Page**:
The **Page** that ships with the authorization server for each screen. Like a **Default Template**, it is only a starting point: a tenant gets it through the **Tenant Setup**, and an operator who wants a different page replaces it as a whole rather than editing it.
_Avoid_: built-in page, fallback page

### Tenant

**Tenant Setup**:
The one-time bootstrap that makes a new tenant usable. Every server a tenant uses has its own setup and bootstraps only what it owns: the authorization server's provides the first administrators, the signing keys and the **Default Page** of every **Page**; the communication server's provides the **Default Template** of every **Email Type** and **SMS Type**. A tenant is set up once each server's setup has run. It is meant for a new tenant only: run again, it puts the defaults back, replacing an admin's edits. A tenant that existed before a template was added gets that template from an admin saving it, not from running the setup again.
_Avoid_: tenant init, provisioning

### Roles

**Administrator**:
A caller with unrestricted admin power, acting through an access token: either a client app acting with the **Full-Access Scope**, or an account holder who has the **Administrator Role**. An administrator passes every admin permission check. Someone logged in to the authorization server in a browser, without an access token, is never an administrator, even if their account has the **Administrator Role**. Only an administrator can make someone else an administrator, or stop them being one, whether by giving or taking away an account's **Administrator Role** or a client app's **Full-Access Scope**, and only an administrator can manage an administrator's account: lock or disable it, or give it password lifecycle rules. The account holder's own flows, such as resetting a forgotten password, stay open to every account. The tenant setup provides the first administrators: a default admin client app and a default admin account.
_Avoid_: super user, root (for anything other than the setup-provided administrators)

**Administrator Role**:
The role that makes an account holder an **Administrator**. It is a **Protected Role** in the default configuration; deleting it would take administration away from every account holder at once.
_Avoid_: admin authority

**Full-Access Scope**:
The client app scope that makes a client app an **Administrator**. It is a scope, not a role: putting its name among an account's roles grants nothing. It is the only scope that only an administrator can give or take away; any client app writer gives the other admin scopes, including ones it does not hold itself.
_Avoid_: admin scope

**Protected Role**:
A role that cannot be deleted because the system depends on it, such as the administrator role. Which roles are protected is set by configuration, not by an admin.
_Avoid_: system role, default role
