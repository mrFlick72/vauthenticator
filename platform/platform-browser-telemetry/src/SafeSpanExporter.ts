import type {Attributes} from "@opentelemetry/api"
import type {ReadableSpan, SpanExporter} from "@opentelemetry/sdk-trace"
import type {Names} from "./names"
import {errorType} from "./failure"
import {CLICK, ELEMENT, ERROR_TYPE, METHOD, PAGE, PAGE_NAME, POSITIONS, SCOPE, STATUS, UNCAUGHT_ERROR, URL_FULL, URL_TEMPLATE, VISIT} from "./spans"

const FETCH = "@opentelemetry/browser-instrumentation/fetch"
const DOCUMENT_LOAD = "@opentelemetry/browser-instrumentation/document-load"

/**
 * Exports what a page did without secrets or personal data (root ADR 0005). It does not clean what the instrumentations
 * recorded: it builds each span again from the few values it knows, and drops a span it does not recognise, so what a
 * new version of an instrumentation records stays in the browser until someone has looked at it.
 */
export class SafeSpanExporter implements SpanExporter {

    constructor(private readonly delegate: SpanExporter, private readonly names: Names) {
    }

    export(spans: ReadableSpan[], done: Parameters<SpanExporter["export"]>[1]): void {
        this.delegate.export(spans.map(span => this.safe(span)).filter(span => span !== undefined), done)
    }

    forceFlush(): Promise<void> {
        return this.delegate.forceFlush?.() ?? Promise.resolve()
    }

    shutdown(): Promise<void> {
        return this.delegate.shutdown()
    }

    private safe(span: ReadableSpan): ReadableSpan | undefined {
        const known = this.nameAndAttributes(span)
        return known && {
            name: known.name,
            attributes: {...known.attributes, [PAGE_NAME]: span.attributes[PAGE_NAME], ...visitOf(span)},
            kind: span.kind,
            spanContext: () => span.spanContext(),
            parentSpanContext: span.parentSpanContext,
            startTime: span.startTime,
            endTime: span.endTime,
            duration: span.duration,
            ended: span.ended,
            status: {code: span.status.code},
            events: [],
            links: [],
            resource: span.resource,
            instrumentationScope: span.instrumentationScope,
            droppedAttributesCount: 0,
            droppedEventsCount: 0,
            droppedLinksCount: 0
        }
    }

    private nameAndAttributes(span: ReadableSpan): { name: string, attributes: Attributes } | undefined {
        const recorded = span.attributes
        switch (span.instrumentationScope.name) {
            case DOCUMENT_LOAD:
                return {name: `load ${recorded[PAGE_NAME]}`, attributes: {}}
            case FETCH: {
                const call = this.names.ofCall(String(recorded[URL_FULL]))
                return {
                    name: `${recorded[METHOD]} ${call}`,
                    attributes: {
                        [METHOD]: recorded[METHOD],
                        [URL_TEMPLATE]: call,
                        [STATUS]: recorded[STATUS],
                        // the instrumentation falls back to the error's message
                        [ERROR_TYPE]: recorded[ERROR_TYPE] === undefined ? undefined : errorType(recorded[ERROR_TYPE])
                    }
                }
            }
            case SCOPE:
                if (span.name === PAGE) {
                    return {name: `page ${recorded[PAGE_NAME]}`, attributes: {}}
                }
                return span.name === CLICK
                    ? {name: CLICK, attributes: {[ELEMENT]: recorded[ELEMENT]}}
                    : {name: UNCAUGHT_ERROR, attributes: {[ERROR_TYPE]: recorded[ERROR_TYPE], [POSITIONS]: recorded[POSITIONS]}}
            default:
                return undefined
        }
    }
}

/** Nothing when visits are off: an undefined attribute would still be sent, without a value. */
function visitOf(span: ReadableSpan): Attributes {
    return span.attributes[VISIT] === undefined ? {} : {[VISIT]: span.attributes[VISIT]}
}
