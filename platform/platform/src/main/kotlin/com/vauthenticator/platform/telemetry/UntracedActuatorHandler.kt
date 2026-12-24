package com.vauthenticator.platform.telemetry

import io.micrometer.observation.transport.ReceiverContext
import io.micrometer.tracing.Span
import io.micrometer.tracing.Tracer
import io.micrometer.tracing.handler.PropagatingReceiverTracingObservationHandler
import io.micrometer.tracing.propagation.Propagator
import io.opentelemetry.sdk.trace.IdGenerator
import org.springframework.http.server.observation.ServerRequestObservationContext

/**
 * Starts the span of what a server receives, a request or a message. An actuator request, such as a probe every few
 * seconds, gets a trace that is not sampled, so neither it nor any work done for it is exported; its metrics stay.
 */
class UntracedActuatorHandler<T : ReceiverContext<*>>(
    private val tracer: Tracer,
    propagator: Propagator,
    actuatorBasePath: String
) : PropagatingReceiverTracingObservationHandler<T>(tracer, propagator) {

    private val actuatorPath = actuatorBasePath.trimEnd('/')
    private val ids = IdGenerator.random()

    override fun customizeExtractedSpan(context: T, builder: Span.Builder): Span.Builder =
        if (isForTheActuator(context)) builder.setParent(notSampled()) else builder

    private fun isForTheActuator(context: T): Boolean {
        if (context is ActuatorRequestContext) return true
        val request = (context as? ServerRequestObservationContext)?.carrier ?: return false
        val path = request.requestURI.removePrefix(request.contextPath)
        return actuatorPath.isNotEmpty() && (path == actuatorPath || path.startsWith("$actuatorPath/"))
    }

    private fun notSampled() = tracer.traceContextBuilder()
        .traceId(ids.generateTraceId())
        .spanId(ids.generateSpanId())
        .sampled(false)
        .build()
}
