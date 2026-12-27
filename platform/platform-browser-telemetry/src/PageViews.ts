import {type Context, ROOT_CONTEXT, type Span, trace, TraceFlags, type Tracer, type TracerProvider} from "@opentelemetry/api"
import {PAGE, SCOPE, UNCAUGHT_ERROR} from "./spans"

/**
 * Gives each Page View one trace: the spans of every tracer it hands out are below the page on screen when they start.
 * The page is kept here, not in OpenTelemetry's active context, which a browser loses after an `await`.
 */
export class PageViews implements TracerProvider {
    private shown?: string
    private page: Context = ROOT_CONTEXT
    private loading?: Span

    constructor(
        private readonly provider: TracerProvider,
        private readonly nameOfPage: () => string,
        private readonly documentIsLoading: () => boolean
    ) {
    }

    /** Starts a trace when another page is on screen. */
    follow(): void {
        const name = this.nameOfPage()
        if (name === this.shown) {
            return
        }
        this.loaded()
        // the first page began with its document, before this script ran
        const startTime = this.shown === undefined ? performance.timeOrigin : undefined
        this.shown = name
        this.loading = this.provider.getTracer(SCOPE).startSpan(PAGE, {root: true, startTime})
        this.page = trace.setSpan(ROOT_CONTEXT, this.loading)
        if (!this.documentIsLoading()) {
            this.loaded()
        }
    }

    /** Sends the page without waiting until it is left, when it could be lost: what comes later is still put below it. */
    loaded(): void {
        this.loading?.end()
        this.loading = undefined
    }

    getTracer(...scope: Parameters<TracerProvider["getTracer"]>): Tracer {
        const tracer = this.provider.getTracer(...scope)
        return {
            startSpan: (name, options) => tracer.startSpan(name, options, this.parentOf(name)),
            startActiveSpan: tracer.startActiveSpan.bind(tracer)
        }
    }

    /** An uncaught error is sent also when its page is not: it is then a trace of its own, not below a missing page. */
    private parentOf(name: string): Context {
        this.follow()
        const sampled = (trace.getSpanContext(this.page)?.traceFlags ?? 0) & TraceFlags.SAMPLED
        return name === UNCAUGHT_ERROR && !sampled ? ROOT_CONTEXT : this.page
    }
}
