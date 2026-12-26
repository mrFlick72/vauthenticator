import {type Context, type TextMapPropagator, type TextMapSetter, trace} from "@opentelemetry/api"
import {W3CTraceContextPropagator} from "@opentelemetry/core"
import type {ReadableSpan} from "@opentelemetry/sdk-trace"
import type {Names} from "./names"
import {URL_FULL} from "./spans"

/**
 * Adds `traceparent` only to the calls that may carry it: the instrumentation would add it to every call to the page's
 * own server. It needs the call's span to be recording, which `samplerFor` makes sure of.
 */
export class OurServersPropagator implements TextMapPropagator {
    private readonly traceContext = new W3CTraceContextPropagator()

    constructor(private readonly names: Names) {
    }

    inject(context: Context, carrier: unknown, setter: TextMapSetter): void {
        const call = trace.getSpan(context) as Partial<ReadableSpan> | undefined
        if (this.names.carriesTraceparent(String(call?.attributes?.[URL_FULL]))) {
            this.traceContext.inject(context, carrier, setter)
        }
    }

    /** A page never joins a trace that something in its document names. */
    extract(context: Context): Context {
        return context
    }

    fields(): string[] {
        return this.traceContext.fields()
    }
}
