import {DocumentLoadInstrumentation} from "@opentelemetry/browser-instrumentation/experimental/document-load"
import {FetchInstrumentation} from "@opentelemetry/browser-instrumentation/experimental/fetch"
import {OTLPTraceExporter} from "@opentelemetry/exporter-trace-otlp-http"
import {resourceFromAttributes} from "@opentelemetry/resources"
import {BatchSpanProcessor, type SpanProcessor, TracerProvider} from "@opentelemetry/sdk-trace"
import {browserOf} from "./browser"
import {collectorOf} from "./collector"
import {reportClicks, reportPageViews, reportUncaughtErrors} from "./listeners"
import {Names} from "./names"
import {OurServersPropagator} from "./OurServersPropagator"
import {PageViews} from "./PageViews"
import {SafeSpanExporter} from "./SafeSpanExporter"
import {samplerFor} from "./sampler"
import type {TelemetrySettings} from "./settings"
import {PAGE_NAME, SCOPE, VISIT} from "./spans"
import {Visit} from "./visit"

export function startTelemetry(settings: TelemetrySettings): TracerProvider {
    const names = new Names(settings, location.href)
    const collector = collectorOf(settings, location.href)
    const visit = settings.visitDomain ? new Visit(settings.visitDomain) : undefined
    const browser = browserOf(navigator.userAgent)
    const tracerProvider = new TracerProvider({
        resource: resourceFromAttributes({
            "service.name": settings.service,
            "service.version": settings.version,
            "user_agent.name": browser.name,
            "user_agent.version": browser.version
        }),
        sampler: samplerFor(settings.samplingRate),
        spanProcessors: [
            pageAndVisitOnEverySpan(names, visit),
            new BatchSpanProcessor({exporter: new SafeSpanExporter(new OTLPTraceExporter(collector), names)})
        ]
    })

    const pageViews = new PageViews(tracerProvider, () => names.ofPage(location.pathname), () => document.readyState !== "complete")
    reportPageViews(pageViews)
    const tracer = pageViews.getTracer(SCOPE)
    reportUncaughtErrors(tracer)
    reportClicks(tracer)

    const dependencies = {tracerProvider: pageViews, propagator: new OurServersPropagator(names)}
    // the propagator decides which calls carry the header, so the instrumentation lets it see them all
    new FetchInstrumentation({ignoreUrls: [collector.url], propagateTraceHeaderCorsUrls: [/^/]}).enable(dependencies)
    new DocumentLoadInstrumentation().enable(dependencies)
    return tracerProvider
}

/** Taken when a span starts: by the time it is sent, the visitor can be on another page. */
function pageAndVisitOnEverySpan(names: Names, visit?: Visit): SpanProcessor {
    return {
        onStart: span => {
            span.setAttribute(PAGE_NAME, names.ofPage(location.pathname))
            const id = visit?.id()
            if (id) {
                span.setAttribute(VISIT, id)
            }
        },
        onEnd: () => undefined,
        forceFlush: () => Promise.resolve(),
        shutdown: () => Promise.resolve()
    }
}
