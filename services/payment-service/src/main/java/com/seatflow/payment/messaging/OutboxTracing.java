package com.seatflow.payment.messaging;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Carries a trace across the outbox. When an event is saved we note the current trace as a W3C
 * "traceparent" string (00-&lt;trace id&gt;-&lt;span id&gt;-&lt;flags&gt;). When the publisher sends the event later, on
 * its own thread, it continues that trace, so Kafka's tracing puts the same trace id in the
 * message's traceparent header and the consumer carries on from there.
 */
@Component
public class OutboxTracing {

    static final String TRACEPARENT = "traceparent";

    private final Tracer tracer;
    private final Propagator propagator;

    @Autowired
    public OutboxTracing(ObjectProvider<Tracer> tracer, ObjectProvider<Propagator> propagator) {
        this(tracer.getIfAvailable(() -> Tracer.NOOP), propagator.getIfAvailable(() -> Propagator.NOOP));
    }

    public OutboxTracing(Tracer tracer, Propagator propagator) {
        this.tracer = tracer;
        this.propagator = propagator;
    }

    /** For tests and for running without tracing: never records anything. */
    public static OutboxTracing off() {
        return new OutboxTracing(Tracer.NOOP, Propagator.NOOP);
    }

    /** The traceparent of the work going on right now, or null when nothing is being traced. */
    public String currentTraceParent() {
        Span span = tracer.currentSpan();
        if (span == null) {
            return null;
        }
        Map<String, String> carrier = new HashMap<>();
        propagator.inject(span.context(), carrier, Map::put);
        return carrier.get(TRACEPARENT);
    }

    /**
     * Runs the work inside an "outbox publish" span that belongs to the saved trace. Without a saved
     * trace the work just runs (and Kafka's tracing starts a new trace for the message).
     */
    public <T> T callInTraceOf(String traceParent, Callable<T> work) throws Exception {
        if (traceParent == null) {
            return work.call();
        }
        Span span = propagator.extract(Map.of(TRACEPARENT, traceParent), Map::get)
                .name("outbox publish").kind(Span.Kind.PRODUCER).start();
        try (Tracer.SpanInScope scope = tracer.withSpan(span)) {
            return work.call();
        } catch (Exception e) {
            span.error(e);
            throw e;
        } finally {
            span.end();
        }
    }
}
