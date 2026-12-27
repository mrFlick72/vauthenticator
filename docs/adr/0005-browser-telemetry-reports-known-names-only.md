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
- The browser is reported by name and major version. There is no visitor or session id, and nothing is
  stored, unless the adopter turns on the visit id below.

**The script is loaded next to a page, not built into it.** Tenant Setup copies the Default Pages into the tenant's
storage once and an operator can replace them, so code inside a Page would miss upgraded and customized tenants. The
authorization server serves the script itself and its HTML template loads it. This is an exception to ADR 0004, whose
servers know nothing of telemetry: the authorization server gets the settings and the template lines, nothing more.

**One trace is one Page View** (issue [#518](https://github.com/mrFlick72/vauthenticator/issues/518)). Its root is the
page, and the load, the clicks, the uncaught errors and the API calls of that page are below it. First each of them was a
trace of its own, joined only by the page's name, so what happened on a page had to be pieced together. The root is sent
once the page has loaded: sent when the visitor leaves, it could be lost, and the tree with it. In management-ui, which
changes page without loading a document, a new page name starts a new trace, and a call belongs to the page it started on.

Each frontend has its own sampling rate, 1.0 by default, which keeps or drops a whole Page View. Uncaught errors are sent
whatever the rate; one from a Page View that was dropped is a trace of its own. Calls to
`/api/**`, `/userinfo` and `/oauth2/token` on our servers carry a `traceparent`, and the server follows the browser's
choice; no other call carries it, on our servers or elsewhere. The header makes the browser ask permission first (a CORS
preflight), so the authorization server must answer that for `/oauth2/token` too, as it does for `/userinfo`: otherwise
turning telemetry on breaks the login of management-ui. `/oauth2/authorize` is left out, since the browser reaches it
through cross-origin redirects.

**A frontend outside this repository can use the script too.** Each release has it attached with its checksum, and such a
frontend keeps a copy of the version it chose, as with any dependency. It should not load the script from the
authorization server: the page's own scripts wait for it, so a server that hangs would leave the page blank.

**An adopter can turn on a visit id, off by default and separate from telemetry** (issue
[#511](https://github.com/mrFlick72/vauthenticator/issues/511)). It is a random value in a cookie shared by the
adopter's sites, lasts 30 minutes and is never recorded with an account. It links the steps of one visit, which this ADR
first rejected: without it, redirects and form submissions, most of a login, cannot be tied together. The browser sends
the cookie with them, and the servers' agent extension records it as `session.id`. The one setting is the domain the
sites share, given to both frontends: without it no page makes the cookie, so the servers need no switch. The id is
never passed on, neither by a page's calls nor by a server: these are already in one trace with a record that has it, so
a search for the id finds them. Any consent the cookie needs is the adopter's responsibility.

**An adopter can give the pages an Ingest Key** (issue [#516](https://github.com/mrFlick72/vauthenticator/issues/516)),
empty by default, which the script sends to the collector as `Authorization: Bearer <key>`. A collector, or the gateway
in front of it, can then refuse senders that do not have it. It is public: it is in the HTML of the login page, so it
stops senders that never looked at our pages and nobody else. It is therefore a plain setting named a key, not a token
in a Secret. It is replaced on demand, by accepting the old and the new key together until open pages have been loaded
again.

**Considered options:**
- Failures only. It met the goal with less data and perhaps no SDK. Set aside for traces that start in the browser.
- The charts exposing the collector. Rejected: routing to support for both Ingress and Gateway API, and nothing for an
  installation without the charts.
- The authorization server relaying the data. Rejected: a public, unauthenticated write endpoint on the server that
  handles logins.
- Cleaning URLs of what looks like an email or a ticket. Rejected: a new kind of secret leaks until someone notices.
- A random session id, to follow one visitor across pages. Rejected at first, since it links a
  person's steps through login; now the visit id above, which the adopter has to turn on.
- An id of one login attempt, from a hash of OAuth's `state`. Rejected: it covers login only and needs changes in the
  login code.
- The visit id in `baggage`. Rejected: the agent adds it to every call, so it reached AWS and the adopter's Lambda.
- A copy of the script's source in each frontend. Rejected: a leak fixed in one copy would stay in the other. A copy of a
  released version, above, is not that: the source stays in one place.
- The script as an npm package. Set aside: a registry account and a publishing step, for one frontend outside.
- One trace for each click, with the calls it caused. Rejected: after an `await` a browser cannot tell which click caused
  a call.
- A short-lived signed token from the authorization server instead of the Ingest Key. Rejected: anyone can ask for one
  too, and management-ui could not report that the authorization server is down.
- The access token of management-ui. Rejected: nothing from the pages before a login, and a credential for the admin API
  would reach the collector.
- Replacing the Ingest Key on a schedule. Rejected: who copied it once can copy it again.

**Consequences:** a page left open for an hour is an hour-long trace, and a collector that filters by span name has to
know the root's. With the visit id on, the first request of a visit that starts on one of the authorization server's
pages has no id, sites that do not share a domain have separate visits, and anyone can send a made-up id. The
collector's address is public, so anyone can post false data to it, with the Ingest Key too once they have read it from
a page, and it can hold no secret; limiting that is the adopter's part, as is any privacy notice or consent. The
collector sees the visitor's IP address, as any web server does. A browser's `traceparent` overrides the server's own
sampling rate for that call, so the two rates should be kept equal. OpenTelemetry calls its browser instrumentation
experimental, so an upgrade can break it: a failure of the script or the collector must never affect the page. The
platform gets its first npm module, and management-ui no longer builds from its own folder alone. A call that a
customized Page makes and we do not know shows as `unknown`.
