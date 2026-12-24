package com.vauthenticator.platform.telemetry

import io.micrometer.observation.Observation
import io.micrometer.observation.ObservationRegistry
import io.micrometer.observation.transport.Kind
import io.micrometer.observation.transport.SenderContext

/**
 * A call to something outside the server that no library observes. It is timed and is a client span of the current
 * request, but the trace is not passed on: [target] does not take part in it.
 */
fun outgoingCall(registry: ObservationRegistry, name: String, spanName: String, target: String): Observation =
    Observation.createNotStarted(name, { OutgoingCallContext(target) }, registry).contextualName(spanName)

private class OutgoingCallContext(target: String) : SenderContext<Unit>({ _, _, _ -> }, Kind.CLIENT) {
    init {
        setCarrier(Unit)
        remoteServiceName = target
    }
}
