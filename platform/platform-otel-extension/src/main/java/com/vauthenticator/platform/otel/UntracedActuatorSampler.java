package com.vauthenticator.platform.otel;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.trace.data.LinkData;
import io.opentelemetry.sdk.trace.samplers.Sampler;
import io.opentelemetry.sdk.trace.samplers.SamplingResult;
import java.util.List;

/**
 * Leaves the actuator out of the traces: Kubernetes and Prometheus call it all day. What an actuator request calls is
 * left out too, since the agent's default sampler follows the choice made for the request.
 */
final class UntracedActuatorSampler implements Sampler {

    private static final AttributeKey<String> PATH = AttributeKey.stringKey("url.path");

    private final Sampler delegate;

    UntracedActuatorSampler(Sampler delegate) {
        this.delegate = delegate;
    }

    @Override
    public SamplingResult shouldSample(Context parent, String traceId, String name, SpanKind kind,
                                       Attributes attributes, List<LinkData> links) {
        String path = attributes.get(PATH);
        if (kind == SpanKind.SERVER && path != null && (path.equals("/actuator") || path.startsWith("/actuator/"))) {
            return SamplingResult.drop();
        }
        return delegate.shouldSample(parent, traceId, name, kind, attributes, links);
    }

    @Override
    public String getDescription() {
        return "UntracedActuatorSampler(" + delegate.getDescription() + ")";
    }
}
