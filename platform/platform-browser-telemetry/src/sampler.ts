import {createAlwaysRecordSampler, ParentBasedSampler, type Sampler, SamplingDecision, TraceIdRatioBasedSampler} from "@opentelemetry/sdk-trace"
import {UNCAUGHT_ERROR} from "./spans"

/**
 * Sends the given share of the traces, and every uncaught error. A trace left out is still recorded, not sent: its calls
 * then carry a `traceparent` that says so, and the server leaves it out too instead of deciding on its own.
 */
export function samplerFor(rate: number): Sampler {
    const share = createAlwaysRecordSampler(new ParentBasedSampler({root: new TraceIdRatioBasedSampler(rate)}))
    return {
        shouldSample: (context, traceId, name, kind, attributes, links) => name === UNCAUGHT_ERROR
            ? {decision: SamplingDecision.RECORD_AND_SAMPLED}
            : share.shouldSample(context, traceId, name, kind, attributes, links),
        toString: () => `UncaughtErrorsAnd{${share}}`
    }
}
