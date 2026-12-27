# Browser telemetry

The script that reports page loads, clicks, API calls and uncaught errors from the pages of VAuthenticator to an
OpenTelemetry collector. Root `docs/adr/0005` has the decisions. The authorization server's pages and management-ui load it.

```html
<script defer src="/vauthenticator-telemetry.js" data-telemetry='{"collector": "https://collector.example.com", ...}'></script>
```

Put it before the page's own scripts, or it misses their first calls and errors. The settings are JSON:

| Setting | Value |
| --- | --- |
| `collector` | public base address of the collector; the script adds `/v1/traces`. Empty means off |
| `service` | the frontend's name |
| `version` | the release, which finds the source maps for an error's positions |
| `samplingRate` | share of traces to send, 0 to 1, default 1. Uncaught errors are always sent |
| `visitDomain` | the domain our sites share: turns on the visit id, a random value kept in the cookie `vauthenticator_visit` for 30 minutes and sent as `session.id` on every span. Empty, the default, means off |
| `ingestKey` | the Ingest Key, sent as `Authorization: Bearer <key>` so that the collector can refuse other senders. Letters, digits, `-` and `_`. It is public, since it is in the page. Empty, the default, sends no header |
| `page` | the page's name, or an object from path pattern to name: `{"/reset-password/{ticket}": "reset password"}` |
| `servers` | base addresses of our servers; `/` is the one that served the page |
| `calls` | path patterns of the calls the frontend makes to them: `["/api/roles/{roleId}"]` |

A page or call without a pattern is reported as `unknown`. A wrong setting turns telemetry off, with a warning in the
console.

## What it sends

One trace for each Page View: `page <page>` is the root, and every other span of that page is directly below it. A call goes
on in the server. The root is sent once the page has loaded, or when it is left before that. In a frontend that changes page
without loading a document, another page name starts another trace, and a call belongs to the page it started on.
The sampling rate keeps or drops a whole Page View; an uncaught error of a dropped one is sent as a trace of its own.

| Span | Attributes, besides `page.name` |
| --- | --- |
| `page <page>` | |
| `load <page>` | |
| `<method> <pattern>` | `http.request.method`, `url.template`, `http.response.status_code`, `error.type` |
| `click` | `element`, the tag name |
| `uncaught error` | `error.type`, and `code.stacktrace` as `file:line:column` lines |

A call that got no answer has an `error.type`, such as `TypeError`, and no status code. A script that could not be
downloaded is an uncaught error of type `ScriptNotLoaded`.

Not seen: calls made with `XMLHttpRequest`, and a crash that an error boundary catches, unless the boundary passes it
on with `reportError(error)`.

## Build and test

`npm ci`, then `npm test`, `npm run typecheck` and `npm run build`, which writes `dist/vauthenticator-telemetry.js` and
its source map.

## In a frontend outside this repository

Every release has the built script attached, `vauthenticator-telemetry.js`, with its checksum in
`vauthenticator-telemetry.js.sha256`. Keep a copy of the version you choose and serve it with your pages:

```
$ sha256sum --check vauthenticator-telemetry.js.sha256
```

Do not load it from the authorization server: your page's scripts wait for it, so a server that hangs would leave your page
blank. Your servers must allow the `traceparent` header in CORS first, or the browser blocks the calls to `/api/**`.

## From code positions to source lines

Every release has the source maps of its pages and of this script attached, in `vauthenticator-source-maps-<version>.zip`.
They are never served. Unpack the zip of the version on the record, and give the positions to the script inside:

```
$ node source-lines.mjs login_bundle.js:125:19663
webpack:///./app/utils/getDataFromDomUtils.tsx:3:32
```

It takes them from the standard input too, one per line, as the record has them.

The Maven build packages the script in the jar `vauthenticator-browser-telemetry`: a server that depends on it serves it
at `/telemetry/vauthenticator-telemetry.js`. `-Dskip.npm` leaves the jar without it.
