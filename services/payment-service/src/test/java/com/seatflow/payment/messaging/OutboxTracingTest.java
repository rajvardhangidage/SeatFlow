package com.seatflow.payment.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import brave.Tracing;
import brave.handler.MutableSpan;
import brave.handler.SpanHandler;
import brave.propagation.ThreadLocalCurrentTraceContext;
import brave.propagation.TraceContext;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.brave.bridge.BraveCurrentTraceContext;
import io.micrometer.tracing.brave.bridge.BravePropagator;
import io.micrometer.tracing.brave.bridge.BraveTracer;
import io.micrometer.tracing.brave.bridge.W3CPropagation;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** With a real Brave tracer using W3C headers, as in the running service. */
class OutboxTracingTest {

    private final List<MutableSpan> finished = new CopyOnWriteArrayList<>();
    private Tracing brave;
    private Tracer tracer;
    private OutboxTracing outboxTracing;
    private ExecutorService publisherThread;

    @BeforeEach
    void setUp() {
        ThreadLocalCurrentTraceContext context = ThreadLocalCurrentTraceContext.newBuilder().build();
        brave = Tracing.newBuilder()
                .currentTraceContext(context)
                .propagationFactory(new W3CPropagation())
                .addSpanHandler(new SpanHandler() {
                    @Override
                    public boolean end(TraceContext traceContext, MutableSpan span, Cause cause) {
                        finished.add(span);
                        return true;
                    }
                })
                .build();
        tracer = new BraveTracer(brave.tracer(), new BraveCurrentTraceContext(context));
        outboxTracing = new OutboxTracing(tracer, new BravePropagator(brave));
        publisherThread = Executors.newSingleThreadExecutor();
    }

    @AfterEach
    void tearDown() {
        publisherThread.shutdownNow();
        brave.close();
    }

    @Test
    void outsideATraceThereIsNothingToRemember() {
        assertThat(outboxTracing.currentTraceParent()).isNull();
    }

    @Test
    void insideATraceItRemembersTheTraceAsAW3cTraceparent() {
        Span request = tracer.nextSpan().name("POST /pay").start();
        try (Tracer.SpanInScope ignored = tracer.withSpan(request)) {
            String saved = outboxTracing.currentTraceParent();

            assertThat(saved).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-01")
                    .contains(request.context().traceId())
                    .contains(request.context().spanId());
        } finally {
            request.end();
        }
    }

    @Test
    void thePublisherThreadContinuesTheSavedTrace() throws Exception {
        Span request = tracer.nextSpan().name("POST /pay").start();
        String saved;
        try (Tracer.SpanInScope ignored = tracer.withSpan(request)) {
            saved = outboxTracing.currentTraceParent();
        } finally {
            request.end();
        }

        // Later, on another thread that knows nothing about the request:
        AtomicReference<String> traceIdWhileSending = new AtomicReference<>();
        AtomicReference<String> parentWhileSending = new AtomicReference<>();
        String savedTrace = saved;
        publisherThread.submit(() -> outboxTracing.callInTraceOf(savedTrace, () -> {
            traceIdWhileSending.set(tracer.currentSpan().context().traceId());
            parentWhileSending.set(tracer.currentSpan().context().parentId());
            return null;
        })).get();

        assertThat(traceIdWhileSending.get()).isEqualTo(request.context().traceId());
        assertThat(parentWhileSending.get()).as("the publish step hangs under the request")
                .isEqualTo(request.context().spanId());
        assertThat(finished).anySatisfy(span -> {
            assertThat(span.name()).isEqualTo("outbox publish");
            assertThat(span.traceId()).isEqualTo(request.context().traceId());
        });
        assertThat(tracer.currentSpan()).as("nothing leaks into the caller's thread").isNull();
    }

    @Test
    void withoutASavedTraceTheWorkJustRuns() throws Exception {
        AtomicReference<Span> current = new AtomicReference<>();
        String result = outboxTracing.callInTraceOf(null, () -> {
            current.set(tracer.currentSpan());
            return "sent";
        });

        assertThat(result).isEqualTo("sent");
        assertThat(current.get()).isNull();
        assertThat(finished).isEmpty();
    }

    @Test
    void aFailedSendStillEndsTheSpanAndMarksTheError() {
        Span request = tracer.nextSpan().name("POST /pay").start();
        String saved;
        try (Tracer.SpanInScope ignored = tracer.withSpan(request)) {
            saved = outboxTracing.currentTraceParent();
        } finally {
            request.end();
        }

        assertThatThrownBy(() -> outboxTracing.callInTraceOf(saved, () -> {
            throw new IllegalStateException("Kafka is down");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(finished).anySatisfy(span -> {
            assertThat(span.name()).isEqualTo("outbox publish");
            assertThat(span.error()).hasMessage("Kafka is down");
        });
    }

    @Test
    void turnedOffItRecordsNothing() throws Exception {
        OutboxTracing off = OutboxTracing.off();
        assertThat(off.currentTraceParent()).isNull();
        assertThat(off.callInTraceOf("00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01", () -> 42))
                .isEqualTo(42);
    }
}
