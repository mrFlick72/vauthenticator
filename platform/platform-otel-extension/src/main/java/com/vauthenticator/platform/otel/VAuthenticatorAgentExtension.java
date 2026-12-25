package com.vauthenticator.platform.otel;

import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizer;
import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizerProvider;

/** What the OpenTelemetry agent does for VAuthenticator beyond its defaults (root ADR 0004). */
public class VAuthenticatorAgentExtension implements AutoConfigurationCustomizerProvider {

    @Override
    public void customize(AutoConfigurationCustomizer agent) {
        agent.addSpanExporterCustomizer((exporter, config) -> new SafeSpanExporter(exporter));
        agent.addSamplerCustomizer((sampler, config) -> new UntracedActuatorSampler(sampler));
    }
}
