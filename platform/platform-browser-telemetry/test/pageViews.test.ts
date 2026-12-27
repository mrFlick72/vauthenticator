import {type Attributes, trace} from "@opentelemetry/api"
import {InMemorySpanExporter, type ReadableSpan, SimpleSpanProcessor, TracerProvider} from "@opentelemetry/sdk-trace"
import {expect, test} from "vitest"
import {PageViews} from "../src/PageViews"
import {samplerFor} from "../src/sampler"
import {CLICK, PAGE, UNCAUGHT_ERROR} from "../src/spans"

function browser(rate = 1) {
    const sent = new InMemorySpanExporter()
    const provider = new TracerProvider({sampler: samplerFor(rate), spanProcessors: [new SimpleSpanProcessor({exporter: sent})]})
    const shown = {page: "home", loading: true}
    const pageViews = new PageViews(provider, () => shown.page, () => shown.loading)
    pageViews.follow()
    const start = (name: string, attributes: Attributes = {}) => pageViews.getTracer("any").startSpan(name, {attributes})
    return {
        shown, pageViews, start,
        record: (name: string) => start(name).end(),
        spans: async () => (await provider.forceFlush(), sent.getFinishedSpans())
    }
}

const parentOf = (span: ReadableSpan) => span.parentSpanContext?.spanId
const traceOf = (span: ReadableSpan) => span.spanContext().traceId

test("everything on a page is below the page", async () => {
    const {pageViews, record, spans} = browser()
    record("load")
    pageViews.loaded()
    record("GET")
    record(CLICK)
    record(UNCAUGHT_ERROR)
    const sent = await spans()
    const page = sent.find(span => span.name === PAGE)!
    expect(parentOf(page)).toBeUndefined()
    const others = sent.filter(span => span !== page)
    expect(others.map(span => span.name)).toEqual(["load", "GET", CLICK, UNCAUGHT_ERROR])
    expect(others.map(parentOf)).toEqual(others.map(() => page.spanContext().spanId))
    expect(new Set(sent.map(traceOf)).size).toBe(1)
})

test("a page is sent once it has loaded, and only once", async () => {
    const {pageViews, spans} = browser()
    expect(await spans()).toEqual([])
    pageViews.loaded()
    pageViews.loaded()
    expect((await spans()).map(span => span.name)).toEqual([PAGE])
})

test("another page in the same document is another trace", async () => {
    const {shown, pageViews, start, record, spans} = browser()
    pageViews.loaded()
    shown.loading = false
    const slowCall = start("slow call of home")
    shown.page = "roles"
    pageViews.follow()
    record("call of roles")
    slowCall.end()
    const [home, roles, ofRoles, ofHome] = await spans()
    expect([home.name, roles.name]).toEqual([PAGE, PAGE])
    expect(traceOf(roles)).not.toBe(traceOf(home))
    expect(parentOf(roles)).toBeUndefined()
    expect(parentOf(ofRoles)).toBe(roles.spanContext().spanId)
    expect(parentOf(ofHome)).toBe(home.spanContext().spanId)
})

test("a span finds the new page also where the browser did not tell of the change", async () => {
    const {shown, pageViews, record, spans} = browser()
    pageViews.loaded()
    shown.loading = false
    shown.page = "roles"
    record("GET")
    const [home, roles, call] = await spans()
    expect(traceOf(call)).toBe(traceOf(roles))
    expect(traceOf(call)).not.toBe(traceOf(home))
})

test("a page left before it has loaded is sent too", async () => {
    const {shown, pageViews, spans} = browser()
    shown.page = "roles"
    pageViews.follow()
    expect((await spans()).map(span => span.name)).toEqual([PAGE])
})

test("the rate drops a whole page, but not its errors, which are a trace of their own", async () => {
    const {pageViews, start, record, spans} = browser(0)
    pageViews.loaded()
    const call = start("GET")
    call.end()
    record(CLICK)
    record(UNCAUGHT_ERROR)
    const sent = await spans()
    expect(sent.map(span => span.name)).toEqual([UNCAUGHT_ERROR])
    expect(parentOf(sent[0])).toBeUndefined()
    expect(trace.isSpanContextValid(call.spanContext())).toBe(true)
    expect(traceOf(sent[0])).not.toBe(call.spanContext().traceId)
})
