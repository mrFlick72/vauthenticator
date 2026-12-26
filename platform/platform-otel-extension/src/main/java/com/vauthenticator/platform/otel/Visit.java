package com.vauthenticator.platform.otel;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapGetter;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.context.propagation.TextMapSetter;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SpanProcessor;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PROTOTYPE. The visit a request belongs to: a random id the browser's telemetry script makes, so that redirects and form
 * submissions, which cannot carry a traceparent, are found together with the calls. It comes in a cookie, or in the
 * baggage of a call or a Kafka message, and goes on in the baggage. Anyone can send one, so only its exact shape counts.
 */
final class Visit {

    static final String ID = "session.id";
    static final String COOKIE = "vauthenticator_visit";

    private static final Pattern SHAPE = Pattern.compile("[0-9a-f]{32}");
    private static final Pattern IN_COOKIES = Pattern.compile("(?:^|;)\\s*" + COOKIE + "=([0-9a-f]{32})\\s*(?=;|$)");

    private Visit() {
    }

    /** Runs after the agent's own propagators, so the baggage is already in the context. */
    static final class Propagator implements TextMapPropagator {

        @Override
        public <C> Context extract(Context context, C carrier, TextMapGetter<C> getter) {
            Baggage baggage = Baggage.fromContext(context);
            String visit = baggage.getEntryValue(ID);
            if (visit == null && carrier != null) {
                visit = inCookies(getter.getAll(carrier, "cookie"));
            }
            if (visit == null) {
                return context;
            }
            boolean valid = SHAPE.matcher(visit).matches();
            return context.with(valid
                    ? baggage.toBuilder().put(ID, visit).build()
                    : baggage.toBuilder().remove(ID).build());
        }

        private static String inCookies(Iterator<String> headers) {
            while (headers.hasNext()) {
                Matcher cookie = IN_COOKIES.matcher(headers.next());
                if (cookie.find()) {
                    return cookie.group(1);
                }
            }
            return null;
        }

        /** The agent's baggage propagator sends it on. */
        @Override
        public <C> void inject(Context context, C carrier, TextMapSetter<C> setter) {
        }

        @Override
        public Collection<String> fields() {
            return List.of();
        }
    }

    static final class OnEverySpan implements SpanProcessor {

        @Override
        public void onStart(Context parent, ReadWriteSpan span) {
            String visit = Baggage.fromContext(parent).getEntryValue(ID);
            if (visit != null && SHAPE.matcher(visit).matches()) {
                span.setAttribute(ID, visit);
            }
        }

        @Override
        public boolean isStartRequired() {
            return true;
        }

        @Override
        public void onEnd(ReadableSpan span) {
        }

        @Override
        public boolean isEndRequired() {
            return false;
        }
    }
}
