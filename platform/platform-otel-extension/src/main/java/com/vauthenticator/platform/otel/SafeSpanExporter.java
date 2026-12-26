package com.vauthenticator.platform.otel;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.data.DelegatingSpanData;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.LinkData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Exports every span without secrets or personal data (root ADR 0004): a span says what kind of operation ran, never
 * whose it was. Only the attributes listed here leave the server, so what a new version of the agent writes stays
 * inside until someone has looked at it. An error leaves as its type: its message can name an account.
 */
final class SafeSpanExporter implements SpanExporter {

    /**
     * Left out on purpose: url.path, url.query and url.full (a ticket, an email), client.address, network.peer.address
     * and user_agent.original (the person's), messaging.kafka.message.key, db.user.
     */
    private static final Set<String> EXPORTED = Set.of(
            "http.request.method", "http.route", "http.response.status_code", "error.type",
            "server.address", "server.port", "peer.service",
            "db.system", "db.name", "db.operation", "db.sql.table",
            "messaging.system", "messaging.operation", "messaging.destination.name",
            "messaging.destination.partition.id", "messaging.kafka.consumer.group", "messaging.kafka.message.offset",
            "rpc.system", "rpc.service", "rpc.method",
            "code.namespace", "code.function",
            Visit.ID);

    private static final AttributeKey<String> DATABASE = AttributeKey.stringKey("db.system");
    private static final String STATEMENT = "db.statement";

    private final SpanExporter delegate;

    SafeSpanExporter(SpanExporter delegate) {
        this.delegate = delegate;
    }

    @Override
    public CompletableResultCode export(Collection<SpanData> spans) {
        return delegate.export(spans.stream().<SpanData>map(SafeSpan::new).toList());
    }

    @Override
    public CompletableResultCode flush() {
        return delegate.flush();
    }

    @Override
    public CompletableResultCode shutdown() {
        return delegate.shutdown();
    }

    @Override
    public String toString() {
        return "SafeSpanExporter(" + delegate + ")";
    }

    private static Attributes keepOnly(Attributes attributes, Predicate<String> exported) {
        return attributes.toBuilder().removeIf(key -> !exported.test(key.getKey())).build();
    }

    private static final class SafeSpan extends DelegatingSpanData {

        private final Attributes attributes;
        private final List<EventData> events;
        private final List<LinkData> links;
        private final StatusData status;

        SafeSpan(SpanData span) {
            super(span);
            // the agent puts placeholders in SQL, but a Redis command keeps its key, which can hold a session id
            boolean sql = "postgresql".equals(span.getAttributes().get(DATABASE));
            attributes = keepOnly(span.getAttributes(), key -> EXPORTED.contains(key) || (sql && key.equals(STATEMENT)));
            events = span.getEvents().stream()
                    .map(event -> EventData.create(event.getEpochNanos(), event.getName(),
                            keepOnly(event.getAttributes(), "exception.type"::equals)))
                    .toList();
            links = span.getLinks().stream().map(link -> LinkData.create(link.getSpanContext())).toList();
            status = StatusData.create(span.getStatus().getStatusCode(), "");
        }

        @Override
        public Attributes getAttributes() {
            return attributes;
        }

        @Override
        public int getTotalAttributeCount() {
            return attributes.size();
        }

        @Override
        public List<EventData> getEvents() {
            return events;
        }

        @Override
        public List<LinkData> getLinks() {
            return links;
        }

        @Override
        public StatusData getStatus() {
            return status;
        }
    }
}
