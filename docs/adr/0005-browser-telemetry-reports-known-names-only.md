# The frontends report telemetry from the browser through one shared script, using known names only

For issue [#499](https://github.com/mrFlick72/vauthenticator/issues/499). Extends ADR 0004 to the browser.

A failure that never reaches a server, such as a crash in a page, a blocked call or a dropped connection, is recorded
nowhere. The decision is **management-ui and the authorization server's Pages load one telemetry script, kept in the
platform, which sends page loads, clicks, API calls and uncaught errors to an address the adopter provides**. Without
an address nothing is loaded or sent.

**ADR 0004's rule holds: a span says what kind of operation ran, never whose it was.** In the browser no framework
supplies the route, and our URLs can hold a Ticket, an email or an authorization code. So:

- A page is reported by its name and an API call by a pattern from the frontend's own list; anything else is `unknown`,
  and no other part of a URL is sent. A test fails the build when a frontend makes a call its list does not have.
- An error is reported as its type and code positions, without its message, which can quote a response. Each release
  publishes the source maps that turn the positions back into source lines, and each record carries the version.
- A click is reported as the kind of element, without its text or value.
- The browser is reported by name and major version. There is no visitor or session id, and nothing is stored.

**The script is loaded next to a page, not built into it.** Tenant Setup copies the Default Pages into the tenant's
storage once and an operator can replace them, so code inside a Page would miss upgraded and customized tenants. The
authorization server serves the script itself and its HTML template loads it. This is an exception to ADR 0004, whose
servers know nothing of telemetry: the authorization server gets the settings and the template lines, nothing more.

Each frontend has its own sampling rate, 1.0 by default. Uncaught errors are sent whatever the rate. Calls to
`/api/**`, `/userinfo` and `/oauth2/token` on our servers carry a `traceparent`, and the server follows the browser's
choice; no other call carries it, on our servers or elsewhere. The header makes the browser ask permission first (a CORS
preflight), so the authorization server must answer that for `/oauth2/token` too, as it does for `/userinfo`: otherwise
turning telemetry on breaks the login of management-ui. `/oauth2/authorize` is left out, since the browser reaches it
through cross-origin redirects.

**Considered options:**
- Failures only. It met the goal with less data and perhaps no SDK. Set aside for traces that start in the browser.
- The charts exposing the collector. Rejected: routing to support for both Ingress and Gateway API, and nothing for an
  installation without the charts.
- The authorization server relaying the data. Rejected: a public, unauthenticated write endpoint on the server that
  handles logins.
- Cleaning URLs of what looks like an email or a ticket. Rejected: a new kind of secret leaks until someone notices.
- A random session id, to follow one visitor across pages. Rejected: it links a person's steps through login.
- A copy of the script in each frontend. Rejected: a leak fixed in one copy would stay in the other.

**Consequences:** the address is public, so anyone can post false data to it and it can hold no secret; limiting that is
the adopter's part, as is any privacy notice or consent. The collector sees the visitor's IP address, as any web server
does. A browser's `traceparent` overrides the server's own sampling rate for that call, so the two rates should be kept
equal. OpenTelemetry calls its browser instrumentation experimental, so an upgrade can break it: a failure of the script
or the collector must never affect the page. The platform gets its first npm module, and management-ui no longer builds
from its own folder alone. A call that a customized Page makes and we do not know shows as `unknown`.
