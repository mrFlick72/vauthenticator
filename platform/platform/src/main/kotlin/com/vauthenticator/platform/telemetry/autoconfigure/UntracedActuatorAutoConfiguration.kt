package com.vauthenticator.platform.telemetry.autoconfigure

import com.vauthenticator.platform.telemetry.ACTUATOR_OBSERVATION
import com.vauthenticator.platform.telemetry.UntracedActuatorHandler
import io.micrometer.core.instrument.config.MeterFilter
import io.micrometer.observation.transport.ReceiverContext
import io.micrometer.tracing.Tracer
import io.micrometer.tracing.handler.PropagatingReceiverTracingObservationHandler
import io.micrometer.tracing.propagation.Propagator
import jakarta.servlet.http.HttpServletRequest
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.micrometer.tracing.autoconfigure.MicrometerTracingAutoConfiguration
import org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.OpenTelemetryTracingAutoConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.core.annotation.Order

@AutoConfiguration(
    after = [OpenTelemetryTracingAutoConfiguration::class],
    before = [MicrometerTracingAutoConfiguration::class]
)
@ConditionalOnClass(HttpServletRequest::class)
@ConditionalOnBean(Tracer::class, Propagator::class)
class UntracedActuatorAutoConfiguration {

    /** The observation around an actuator request is only there for the traces. */
    @Bean
    fun noActuatorObservationMeters(): MeterFilter = MeterFilter.denyNameStartsWith(ACTUATOR_OBSERVATION)

    /** In place of Boot's own receiving handler, and in its order. */
    @Bean
    @ConditionalOnMissingBean(PropagatingReceiverTracingObservationHandler::class)
    @Order(MicrometerTracingAutoConfiguration.RECEIVER_TRACING_OBSERVATION_HANDLER_ORDER)
    fun untracedActuatorHandler(
        tracer: Tracer,
        propagator: Propagator,
        @Value("\${management.endpoints.web.base-path:/actuator}") actuatorBasePath: String
    ): PropagatingReceiverTracingObservationHandler<*> =
        UntracedActuatorHandler<ReceiverContext<*>>(tracer, propagator, actuatorBasePath)
}
