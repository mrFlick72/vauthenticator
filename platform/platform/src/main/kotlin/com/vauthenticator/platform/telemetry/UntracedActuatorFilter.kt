package com.vauthenticator.platform.telemetry

import io.micrometer.observation.Observation
import io.micrometer.observation.ObservationRegistry
import io.micrometer.observation.transport.ReceiverContext
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.web.filter.OncePerRequestFilter

internal const val ACTUATOR_OBSERVATION = "vauthenticator.actuator"

/**
 * Spring Boot does not observe the requests to an actuator on its own port, so what they do (the security filters, a
 * health check's Redis command) would each start a trace. Inside this observation it belongs to one that
 * [UntracedActuatorHandler] keeps out of the export.
 */
class UntracedActuatorFilter(private val registry: ObservationRegistry) : OncePerRequestFilter() {

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        Observation.createNotStarted(ACTUATOR_OBSERVATION, { ActuatorRequestContext(request) }, registry)
            .observeChecked(Observation.CheckedRunnable<Exception> { chain.doFilter(request, response) })
    }
}

internal class ActuatorRequestContext(request: HttpServletRequest) :
    ReceiverContext<HttpServletRequest>({ carrier, key -> carrier.getHeader(key) }) {
    init {
        setCarrier(request)
    }
}
