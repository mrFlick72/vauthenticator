# VAuthenticator Authorization Server

The OAuth2/OIDC authorization server: login, sessions, client apps, tokens, MFA and the pages an account holder sees. Accounts, passwords and roles belong to the identity server (`identity-server/CONTEXT.md`), which it asks.

## Language

### Events

**Challenge Issued**:
The fact that the authorization server handed an account holder something to prove, and how they can prove it: an MFA code for one **MFA Method** on one **MFA Channel**. The identity server issues the challenges that carry a link. It says nothing about how the account holder will hear of it; other servers react to it, for instance by sending an email or an SMS, and the authorization server never learns whether they did.
_Avoid_: mail sent, SMS sent, send challenge (an operation, not a fact)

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

### Accounts

**Account**, **Password Check**, **Account Lock**, **Failed-Login Lock**, **Password Lifecycle Rule**, **Administrator Role** and **Protected Role** are defined in `identity-server/CONTEXT.md`. This server never decides whether a password is right and keeps no copy of an account.

**Internal Token**:
The authorization server's own token for the identity server, which owns the accounts. It is signed by the authorization server for itself, lives one minute, and names no account holder and no client app. Its scope is reserved: no client app can be given it, not even by an **Administrator**, no token issued to a client app carries it, and the authorization server's own APIs refuse the internal token.
_Avoid_: service token, m2m token (a client app's token)

**Unavailable**:
What this server tells when the identity server does not answer: neither a refusal nor a missing account. Nothing is counted or used up, and the person or the client app can try again.
_Avoid_: login error, failed login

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
A device whose code has been confirmed by the account holder, or the account's own email once it is verified: that one is associated without a code, once, when the account's devices are first used. Only associated devices count as a second factor at login.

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
The one-time proof an MFA enrollment hands out and redeems later. It belongs to one account and one device, is used up when redeemed, and cannot be redeemed after its lifetime. The identity server has Tickets of its own, for its links; neither server redeems the other's.
_Avoid_: token (a separate OAuth2 concept)

### Communication

Emails and SMS belong to the communication server, which reacts to this server's events, such as a **Challenge Issued**, by sending them: **Email Type**, **Email Template**, **SMS Type**, **SMS Template**, **Placeholder** and **Default Template** are defined in `communication-server/CONTEXT.md`. This server never asks for a message to be sent and never learns whether one was.

### Pages

**Page**:
One screen the authorization server shows to an account holder in the browser, such as login, the MFA challenge, signup, password reset or an error. It is served from the tenant's storage, not from the authorization server itself.
_Avoid_: view, screen, bundle (the compiled file is how a page is delivered, not what it is)

**Default Page**:
The **Page** that ships with the authorization server for each screen. Like a **Default Template**, it is only a starting point: a tenant gets it through the **Tenant Setup**, and an operator who wants a different page replaces it as a whole rather than editing it.
_Avoid_: built-in page, fallback page

### Tenant

**Tenant Setup**:
The one-time bootstrap that makes a new tenant usable. Every server a tenant uses has its own setup and bootstraps only what it owns: the authorization server's provides the default client apps, the signing keys and the **Default Page** of every **Page**; the identity server's provides the default roles and the first administrator account; the communication server's provides the **Default Template** of every **Email Type** and **SMS Type**. A tenant is set up once each server's setup has run; the order is communication server, identity server, authorization server, since the first administrator account is sent a welcome email. It is meant for a new tenant only: run again, it puts the defaults back, replacing an admin's edits. A tenant that existed before a template was added gets that template from an admin saving it, not from running the setup again.
_Avoid_: tenant init, provisioning

### Roles

**Administrator**:
A caller with unrestricted admin power, acting through an access token: either a client app acting with the **Full-Access Scope**, or an account holder who has the **Administrator Role**. An administrator passes every admin permission check. Someone logged in to the authorization server in a browser, without an access token, is never an administrator, even if their account has the **Administrator Role**. Only an administrator can make someone else an administrator, or stop them being one, whether by giving or taking away an account's **Administrator Role** or a client app's **Full-Access Scope**, and only an administrator can manage an administrator's account: lock or disable it, or give it password lifecycle rules. The account holder's own flows, such as resetting a forgotten password, stay open to every account. The **Tenant Setup** provides the first administrators: a default admin client app, from this server, and a default admin account, from the identity server.
_Avoid_: super user, root (for anything other than the setup-provided administrators)

**Full-Access Scope**:
The client app scope that makes a client app an **Administrator**. It is a scope, not a role: putting its name among an account's roles grants nothing. It is the only scope that only an administrator can give or take away; any client app writer gives the other admin scopes, including ones it does not hold itself.
_Avoid_: admin scope
