package com.vauthenticator.platform.otel;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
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
 * PROTOTYPE. The visit a request belongs to: a random id the browser's telemetry script keeps in a cookie, so that
 * redirects and form submissions, which cannot carry a traceparent, are found together. Anyone can send one, so only its
 * exact shape counts.
 *
 * <p>It never leaves the server but in its spans. It is not in the baggage, which the agent adds to every call, those to
 * AWS and to the adopter's Lambda included: what a call or a Kafka message starts is in the same trace already.
 */
final class Visit {

    static final String ID = "session.id";
    static final String COOKIE = "vauthenticator_visit";

    private static final ContextKey<String> KEY = ContextKey.named("vauthenticator-visit");
    private static final Pattern IN_COOKIES = Pattern.compile("(?:^|;)\\s*" + COOKIE + "=([0-9a-f]{32})\\s*(?=;|$)");

    private Visit() {
    }

    static final class FromCookie implements TextMapPropagator {

        @Override
        public <C> Context extract(Context context, C carrier, TextMapGetter<C> getter) {
            if (carrier == null) {
                return context;
            }
            Iterator<String> headers = getter.getAll(carrier, "cookie");
            while (headers.hasNext()) {
                Matcher cookie = IN_COOKIES.matcher(headers.next());
                if (cookie.find()) {
                    return context.with(KEY, cookie.group(1));
                }
            }
            return context;
        }

        /** Nothing: see the class. */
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
            String visit = parent.get(KEY);
            if (visit != null) {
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
