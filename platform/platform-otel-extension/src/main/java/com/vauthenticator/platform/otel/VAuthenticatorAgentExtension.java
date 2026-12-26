package com.vauthenticator.platform.otel;

import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizer;
import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizerProvider;
import java.util.Map;

/** What the OpenTelemetry agent does for VAuthenticator beyond its defaults (root ADR 0004). */
public class VAuthenticatorAgentExtension implements AutoConfigurationCustomizerProvider {

    /** VAUTHENTICATOR_TELEMETRY_VISIT_ENABLED; off by default: it links the steps of one visit. */
    private static final String VISIT_ENABLED = "vauthenticator.telemetry.visit.enabled";

    @Override
    public void customize(AutoConfigurationCustomizer agent) {
        // the agent's default adds baggage: whatever a caller puts in it would go on to AWS and the adopter's Lambda.
        // Only a default: OTEL_PROPAGATORS still wins
        agent.addPropertiesSupplier(() -> Map.of("otel.propagators", "tracecontext"));
        agent.addSpanExporterCustomizer((exporter, config) -> new SafeSpanExporter(exporter));
        agent.addSamplerCustomizer((sampler, config) -> new UntracedActuatorSampler(sampler));
        agent.addPropagatorCustomizer((propagator, config) -> config.getBoolean(VISIT_ENABLED, false)
                ? TextMapPropagator.composite(propagator, new Visit.FromCookie())
                : propagator);
        agent.addTracerProviderCustomizer((tracing, config) -> config.getBoolean(VISIT_ENABLED, false)
                ? tracing.addSpanProcessor(new Visit.OnEverySpan())
                : tracing);
    }
}
