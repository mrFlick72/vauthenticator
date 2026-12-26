import {InMemorySpanExporter, SimpleSpanProcessor, TracerProvider} from "@opentelemetry/sdk-trace"
import {afterEach, beforeEach, expect, test, vi} from "vitest"
import {Names} from "../src/names"
import {SafeSpanExporter} from "../src/SafeSpanExporter"
import {Visit} from "../src/visit"

const ID = "0123456789abcdef0123456789abcdef"
const names = new Names({page: "login", servers: ["https://idp.example.com"], calls: ["/api/roles"]}, "https://idp.example.com")
let written: string[]
let cookies: string

beforeEach(() => {
    written = []
    cookies = ""
    vi.stubGlobal("location", {protocol: "https:"})
    vi.stubGlobal("document", {
        get cookie() { return cookies },
        set cookie(value: string) { written.push(value); cookies = value.split(";")[0] }
    })
})
afterEach(() => vi.unstubAllGlobals())

test("a visit starts once, with a random id in a cookie our sites share", () => {
    const visit = new Visit("example.com")
    const id = visit.id()

    expect(id).toMatch(/^[0-9a-f]{32}$/)
    expect(visit.id()).toBe(id)
    expect(written).toEqual([`vauthenticator_visit=${id}; Domain=example.com; Path=/; Max-Age=1800; SameSite=Lax; Secure`])
})

test("a visit another of our sites started goes on", () => {
    cookies = `other=1; vauthenticator_visit=${ID}; last=2`
    expect(new Visit("example.com").id()).toBe(ID)
    expect(written).toEqual([])
})

test("a cookie of another shape is replaced", () => {
    cookies = "vauthenticator_visit=user@email.com"
    expect(new Visit("example.com").id()).toMatch(/^[0-9a-f]{32}$/)
})

test("without its cookie there is no visit, rather than a new one for every record", () => {
    vi.stubGlobal("document", {get cookie() { return "" }, set cookie(_: string) { /* refused */ }})
    expect(new Visit("another-domain.com").id()).toBeUndefined()
})

test.each([[ID, {"page.name": "login", "session.id": ID}], [undefined, {"page.name": "login"}]])("a record of visit %s", async (id, attributes) => {
    const sent = new InMemorySpanExporter()
    const provider = new TracerProvider({spanProcessors: [new SimpleSpanProcessor({exporter: new SafeSpanExporter(sent, names)})]})
    provider.getTracer("@opentelemetry/browser-instrumentation/document-load")
        .startSpan("load", {attributes: {"page.name": "login", ...(id && {"session.id": id})}}).end()
    await provider.forceFlush()

    expect(Object.entries(sent.getFinishedSpans()[0].attributes)).toEqual(Object.entries(attributes))
})
