import {type Attributes, defaultTextMapSetter, ROOT_CONTEXT, SpanStatusCode, trace} from "@opentelemetry/api"
import {InMemorySpanExporter, SimpleSpanProcessor, TracerProvider} from "@opentelemetry/sdk-trace"
import {expect, test} from "vitest"
import {Names} from "../src/names"
import {OurServersPropagator} from "../src/OurServersPropagator"
import {SafeSpanExporter} from "../src/SafeSpanExporter"
import {samplerFor} from "../src/sampler"
import {UNCAUGHT_ERROR} from "../src/spans"

const FETCH = "@opentelemetry/browser-instrumentation/fetch"
const names = new Names({page: "login", servers: ["https://idp.example.com"], calls: ["/api/reset-password/{ticket}"]}, "https://idp.example.com")
const ticketUrl = "https://idp.example.com/api/reset-password/SECRET?email=SECRET"

function telemetry(rate = 1) {
    const sent = new InMemorySpanExporter()
    const provider = new TracerProvider({
        sampler: samplerFor(rate),
        spanProcessors: [new SimpleSpanProcessor({exporter: new SafeSpanExporter(sent, names)})]
    })
    const record = (scope: string, name: string, attributes: Attributes) => {
        const span = provider.getTracer(scope).startSpan(name, {attributes, links: [{context: {traceId: "1".repeat(32), spanId: "2".repeat(16), traceFlags: 1}, attributes: {a: "SECRET"}}]})
        span.setStatus({code: SpanStatusCode.ERROR, message: "SECRET"})
        span.addEvent("SECRET", {a: "SECRET"})
        span.end()
        return span
    }
    return {record, spans: async () => (await provider.forceFlush(), sent.getFinishedSpans())}
}

test("a call is its method, pattern and outcome", async () => {
    const {record, spans} = telemetry()
    record(FETCH, "PUT", {"http.request.method": "PUT", "url.full": ticketUrl, "http.response.status_code": 500, "error.type": "500", "page.name": "login"})
    const [span] = await spans()
    expect(span.name).toBe("PUT /api/reset-password/{ticket}")
    expect(span.attributes).toEqual({
        "http.request.method": "PUT", "url.template": "/api/reset-password/{ticket}",
        "http.response.status_code": 500, "error.type": "500", "page.name": "login"
    })
    expect(span.status).toEqual({code: SpanStatusCode.ERROR})
})

test("nothing else that was recorded leaves the browser", async () => {
    const {record, spans} = telemetry()
    const everywhere = {"url.full": ticketUrl, "http.request.method_original": "SECRET", "error.type": "SECRET message", "added.by.an.upgrade": "SECRET"}
    record(FETCH, "SECRET", {...everywhere, "http.request.method": "GET"})
    record("@opentelemetry/browser-instrumentation/document-load", "SECRET", {...everywhere, "page.name": "login"})
    record("vauthenticator-browser-telemetry", "page", {...everywhere, "page.name": "login"})
    record("vauthenticator-browser-telemetry", "click", {...everywhere, element: "button"})
    record("vauthenticator-browser-telemetry", UNCAUGHT_ERROR, {...everywhere, "error.type": "TypeError"})
    record("an instrumentation we do not know", "SECRET", everywhere)
    const sent = await spans()
    expect(sent.map(span => span.name)).toEqual(["GET /api/reset-password/{ticket}", "load login", "page login", "click", UNCAUGHT_ERROR])
    const contents = sent.map(({name, attributes, events, links, status}) => ({name, attributes, events, links, status}))
    expect(JSON.stringify(contents)).not.toContain("SECRET")
})

test("an uncaught error is sent whatever the rate", async () => {
    const {record, spans} = telemetry(0)
    record(FETCH, "GET", {"http.request.method": "GET", "url.full": ticketUrl})
    record("vauthenticator-browser-telemetry", UNCAUGHT_ERROR, {"error.type": "TypeError"})
    expect((await spans()).map(span => span.name)).toEqual([UNCAUGHT_ERROR])
})

test.each([[1, "01"], [0, "00"]])("at rate %d the server is told to follow with %s", (rate, flags) => {
    const {record} = telemetry(rate)
    const inject = (url: string) => {
        const headers: Record<string, string> = {}
        const span = record(FETCH, "GET", {"url.full": url})
        new OurServersPropagator(names).inject(trace.setSpan(ROOT_CONTEXT, span), headers, defaultTextMapSetter)
        return headers
    }
    expect(inject(ticketUrl).traceparent).toMatch(new RegExp(`^00-\\w{32}-\\w{16}-${flags}$`))
    expect(inject("https://idp.example.com/oauth2/authorize")).toEqual({})
    expect(inject("https://elsewhere.example.com/api/keys")).toEqual({})
})
