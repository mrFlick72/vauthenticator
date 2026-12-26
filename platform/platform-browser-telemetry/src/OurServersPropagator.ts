import {type Context, type TextMapPropagator, type TextMapSetter, trace} from "@opentelemetry/api"
import {W3CTraceContextPropagator} from "@opentelemetry/core"
import type {ReadableSpan} from "@opentelemetry/sdk-trace"
import type {Names} from "./names"
import {URL_FULL, VISIT} from "./spans"
import type {Visit} from "./visit"

/**
 * Adds `traceparent` only to the calls that may carry it: the instrumentation would add it to every call to the page's
 * own server. It needs the call's span to be recording, which `samplerFor` makes sure of.
 */
export class OurServersPropagator implements TextMapPropagator {
    private readonly traceContext = new W3CTraceContextPropagator()

    constructor(private readonly names: Names, private readonly visit?: Visit) {
    }

    inject(context: Context, carrier: unknown, setter: TextMapSetter): void {
        const call = trace.getSpan(context) as Partial<ReadableSpan> | undefined
        if (this.names.carriesTraceparent(String(call?.attributes?.[URL_FULL]))) {
            this.traceContext.inject(context, carrier, setter)
            if (this.visit) {
                setter.set(carrier, "baggage", `${VISIT}=${this.visit.id()}`)
            }
        }
    }

    /** A page never joins a trace that something in its document names. */
    extract(context: Context): Context {
        return context
    }

    fields(): string[] {
        return [...this.traceContext.fields(), "baggage"]
    }
}
