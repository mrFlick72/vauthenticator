# VAuthenticator Platform

The starting point of every VAuthenticator application: the mechanisms more than one server needs, never a server's own concepts.

## Language

### Storage

**Document**:
A file a server keeps in the tenant's storage, such as an Email Template, an SMS Template or a file of a Page. Every document belongs to exactly one server: the server that stores it is the only one that reads it, and servers never share documents with each other.
_Avoid_: asset, blob, resource (for the stored file as a whole)

**Document Type**:
The kind of a **Document**, which the server that owns it names and the platform only uses to keep kinds apart. The platform knows no document type of its own.
_Avoid_: category, folder

### Messaging

**Channel**:
A named stream of messages between servers, such as the events the authorization server publishes for any server that wants to react to them. Its contract — what a message on it means and must contain — is kept by the server that publishes it, since today one server publishes each channel and others react to it; the subscribers decide on their own what to do with each message. It is the one thing servers share, and only by name and contract: the platform knows no channel of its own and no message type.
_Avoid_: topic, queue (how a broker keeps a channel, not what it is)

**Permanent Failure**:
A message the consuming server can never handle, however often it is retried, such as one whose template has not been set up or whose destination is invalid. It is set aside at once, without retries, so it never delays the messages behind it; any other failure is retried for a while before the message is set aside.
_Avoid_: poison message, fatal error

**Dead Letter**:
Where a message is set aside when its consuming server gives up on it: a **Permanent Failure** at once, any other failure once its retries run out. It is kept, not handled, and is as sensitive as the channel it came from.
_Avoid_: error queue, DLQ (as a domain term)

### Observability

**Telemetry**:
What a server, or a page in the browser, records about its own work, as traces, metrics and logs, so that the people running it can see what it did and why it was slow or failed. Its traces and metrics, and everything a page records, never say whose request it was, and no server reacts to it: a fact other servers react to is an event published on a **Channel**.
_Avoid_: events, audit trail (a record of who did what)

**Page View**:
One opening of one page in a browser, with everything that happens on it until the browser shows another page: its load, clicks, errors and API calls. Its **Telemetry** is one trace.
_Avoid_: page load (only its beginning), visit (many Page Views)

**Visit**:
What one browser does across our sites within half an hour, such as a login or a password reset from its first page to its last. It ties the **Telemetry** of those steps together without saying whose they are, and exists only where the adopter has turned it on.
_Avoid_: session (the login session, which knows its account), visitor (a person)

**Ingest Key**:
A public value our pages send with their **Telemetry**, so that whoever receives it can refuse senders that do not have it. Anyone who opens a page can read it, so it does not prove who the sender is. The adopter chooses it and can replace it at any time.
_Avoid_: token, secret, API key (they suggest it is confidential)
