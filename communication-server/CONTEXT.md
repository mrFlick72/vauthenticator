# VAuthenticator Communication Server

Renders and sends the emails and SMS the authorization server's and the identity server's events call for, from templates the tenant's admins edit.

## Language

### Events

**Published Event**:
A fact the authorization server or the identity server published, such as an account signing up or a **Challenge Issued** (`auth-server/CONTEXT.md`). This server reacts to the events it knows by sending one email or SMS, of the **Email Type** or **SMS Type** the event's kind calls for, and ignores every other event: they are published for any server, not for this one. An event carries everything needed to render and deliver its message, so this server needs no account data of its own; its secret part — a code, or a link carrying a one-time proof — may only be delivered, never stored or written anywhere. The publisher never learns whether the message was delivered. An event whose secret has a lifetime is acted on only within it; past that deadline its message is never delivered, so a late code or a dead link never reaches the account holder, whose remedy is to ask again.
_Avoid_: Authorization Server Event (both servers publish), Communication Request (retired: no server asks this server for a message any more), notification

**Undeliverable Event**:
A **Published Event** whose message can never be delivered, however often it is tried: the event is not valid, its template is not set up, or its destination is refused as invalid. It is set aside at once rather than retried. Any other failure — the mail server or SMS provider down or busy — is retried for a while.
_Avoid_: bounced (a delivery report this server never receives), undeliverable request

**Welcome Resend**:
An authorized client asking this server to send an account's welcome email again, naming the account only by its email. Unlike an event, it does not carry the account's values: this server reads them from the identity server (from the authorization server while accounts are still there), as a client of its own.

### Templates

**Email Type**:
The purpose an email is sent for — welcome, email verification, password reset, or the MFA challenge; each type has exactly one **Email Template**, a subject and the **Placeholders** an event that calls for it must provide.

**Email Template**:
The admin-editable document an email of a given **Email Type** is rendered from. It is stored and edited as exact text: what an admin saves is what is rendered, character for character.
_Avoid_: email body, mail content

**Placeholder**:
A marked spot in an **Email Template** or **SMS Template** that is filled with a value of the **Published Event** (the account holder's name, a code, a link) when the message is rendered; the destination is always available as one. Placeholder syntax belongs to the rendering engine, which may change; outside rendering, a placeholder is just part of the template's text.

**SMS Type**:
The purpose an SMS is sent for; each type has exactly one **SMS Template**. Today the only type is the MFA challenge; more purposes may be added later.

**SMS Template**:
The admin-editable text an SMS of a given **SMS Type** is rendered from. It mirrors the **Email Template** of an **Email Type**: an SMS whose template has not been set up cannot be sent.
_Avoid_: SMS message (for the template)

**Default Template**:
The **Email Template** or **SMS Template** text that ships with the communication server for each **Email Type** and **SMS Type**. It is only a starting point: a tenant gets it once, through this server's **Tenant Setup**, and admins change it from there.
_Avoid_: fallback template, built-in template

### Tenant

**Tenant Setup**:
This server's part of the one-time bootstrap of a new tenant: it saves the **Default Template** of every **Email Type** and **SMS Type**. It runs before the authorization server's setup, whose first accounts are sent welcome emails. Run again, it puts the defaults back, replacing an admin's edits.
_Avoid_: tenant init, provisioning
