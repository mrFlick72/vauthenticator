package com.vauthenticator.platform.otel;

import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizer;
import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizerProvider;

/** What the OpenTelemetry agent does for VAuthenticator beyond its defaults (root ADR 0004). */
public class VAuthenticatorAgentExtension implements AutoConfigurationCustomizerProvider {

    /** VAUTHENTICATOR_TELEMETRY_VISIT_ENABLED; off by default: it links the steps of one visit. */
    private static final String VISIT_ENABLED = "vauthenticator.telemetry.visit.enabled";

    @Override
    public void customize(AutoConfigurationCustomizer agent) {
        agent.addSpanExporterCustomizer((exporter, config) -> new SafeSpanExporter(exporter));
        agent.addSamplerCustomizer((sampler, config) -> new UntracedActuatorSampler(sampler));
        agent.addPropagatorCustomizer((propagator, config) -> config.getBoolean(VISIT_ENABLED, false)
                ? TextMapPropagator.composite(propagator, new Visit.Propagator())
                : propagator);
        agent.addTracerProviderCustomizer((tracing, config) -> config.getBoolean(VISIT_ENABLED, false)
                ? tracing.addSpanProcessor(new Visit.OnEverySpan())
                : tracing);
    }
}
