package com.vauthenticator.platform.otel;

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
    }
}
