# VAuthenticator Communication Server

Renders and sends the emails and SMS other servers ask for, from templates the tenant's admins edit.

## Language

### Requests

**Communication Request**:
Another server, today the authorization server, asking for one email or SMS of a given **Email Type** or **SMS Type** to be sent to one destination (an email address or a phone number). It carries everything needed to render and deliver it — the destination, the values of its **Placeholders** and, reserved for localized templates, a locale — so this server needs no account data of its own. Rendering and delivery happen here and later: making the request does not mean the message was delivered, and the server that asked never learns whether it was. A request that carries something with a lifetime — a code, or a link carrying a one-time proof — is valid only as long as what it carries; past that deadline it is never delivered, so a late code or a dead link never reaches the account holder. The account holder's remedy for a message that never arrives is to ask for it again.
_Avoid_: message (the transport's unit), notification

**Undeliverable Request**:
A **Communication Request** that can never be delivered, however often it is tried: it is not a valid request, its template is not set up, or its destination is refused as invalid. It is set aside at once rather than retried. Any other failure — the mail server or SMS provider down or busy — is retried for a while.
_Avoid_: bounced (a delivery report this server never receives)

### Templates

**Email Type**:
The purpose an email is sent for — welcome, email verification, password reset, or the MFA challenge; each type has exactly one **Email Template**, a subject and the **Placeholders** a request of that type must carry.

**Email Template**:
The admin-editable document an email of a given **Email Type** is rendered from. It is stored and edited as exact text: what an admin saves is what is rendered, character for character.
_Avoid_: email body, mail content

**Placeholder**:
A marked spot in an **Email Template** or **SMS Template** that is filled with a value of the **Communication Request** (the account holder's name, a code, a link) when the message is rendered; the destination is always available as one. Placeholder syntax belongs to the rendering engine, which may change; outside rendering, a placeholder is just part of the template's text.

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
