import {SpanStatusCode, type Tracer} from "@opentelemetry/api"
import {type Failure, failureOf, scriptFile} from "./failure"
import {CLICK, ELEMENT, ERROR_TYPE, POSITIONS, UNCAUGHT_ERROR} from "./spans"

/** Reports each click as the kind of element, never its text, value, id or position. */
export function reportClicks(tracer: Tracer): void {
    window.addEventListener("click", safely(event => {
        if (event.target instanceof Element) {
            tracer.startSpan(CLICK, {root: true, attributes: {[ELEMENT]: event.target.localName}}).end()
        }
    }), true)
}

/**
 * Reports what nothing on the page caught. OpenTelemetry has an instrumentation for it, but it records the message, and
 * misses a script that could not be downloaded, which leaves a page blank: only a capturing listener sees that one.
 */
export function reportUncaughtErrors(tracer: Tracer): void {
    const report = ({type, positions}: Failure) => {
        const span = tracer.startSpan(UNCAUGHT_ERROR, {root: true, attributes: {[ERROR_TYPE]: type, [POSITIONS]: positions}})
        span.setStatus({code: SpanStatusCode.ERROR})
        span.end()
    }
    window.addEventListener("error", safely((event: ErrorEvent | Event) => {
        if (event.target instanceof HTMLScriptElement) {
            report({type: "ScriptNotLoaded", positions: scriptFile(event.target.src)})
        } else if (event instanceof ErrorEvent) {
            report(event.error ? failureOf(event.error) : {
                type: "Error",
                positions: event.filename ? `${scriptFile(event.filename)}:${event.lineno}:${event.colno}` : ""
            })
        }
    }), true)
    window.addEventListener("unhandledrejection", safely(event => report(failureOf(event.reason))))
}

/** An error thrown here would reach the error listener again, and the page's console. */
function safely<E>(listener: (event: E) => void): (event: E) => void {
    return event => {
        try {
            listener(event)
        } catch {
            // telemetry must never affect the page
        }
    }
}
