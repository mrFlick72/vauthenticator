package com.vauthenticator.platform.otel;

import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizer;
import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizerProvider;
import java.util.Map;

/** What the OpenTelemetry agent does for VAuthenticator beyond its defaults (root ADR 0004). */
public class VAuthenticatorAgentExtension implements AutoConfigurationCustomizerProvider {

    @Override
    public void customize(AutoConfigurationCustomizer agent) {
        // the agent's default adds baggage: whatever a caller puts in it would go on to AWS and the adopter's Lambda.
        // Only a default: OTEL_PROPAGATORS still wins
        agent.addPropertiesSupplier(() -> Map.of("otel.propagators", "tracecontext"));
        agent.addSpanExporterCustomizer((exporter, config) -> new SafeSpanExporter(exporter));
        agent.addSamplerCustomizer((sampler, config) -> new UntracedActuatorSampler(sampler));
        // no switch: the cookie exists only where the adopter gave the pages a visit domain
        agent.addPropagatorCustomizer((propagator, config) -> TextMapPropagator.composite(propagator, new Visit.FromCookie()));
        agent.addTracerProviderCustomizer((tracing, config) -> tracing.addSpanProcessor(new Visit.OnEverySpan()));
    }
}
