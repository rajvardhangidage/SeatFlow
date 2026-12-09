package com.seatflow.booking;

import static com.seatflow.booking.ConcurrencyTestSupport.catalogSlot;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;

import com.seatflow.booking.client.CatalogClient;
import com.seatflow.booking.domain.RefundStatus;
import com.seatflow.booking.messaging.Events;
import com.seatflow.booking.messaging.Json;
import com.seatflow.booking.messaging.OutboxEvent;
import com.seatflow.booking.messaging.OutboxEventRepository;
import com.seatflow.booking.messaging.ProcessedEventRepository;
import com.seatflow.booking.messaging.Topics;
import com.seatflow.booking.service.BookingService;
import com.seatflow.booking.web.BookingDtos.BookingDto;
import com.seatflow.booking.web.BookingDtos.HoldRequest;
import com.seatflow.booking.web.BookingDtos.PayRequest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import java.nio.charset.StandardCharsets;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Booking-service against a real MySQL AND a real Kafka broker: the outbox really publishes, the
 * listeners really consume, bad messages really land in the dead-letter topic.
 */
@SpringBootTest(properties = {"booking.expiry.enabled=false", "messaging.retry.initial-interval-ms=50",
        "messaging.retry.max-retries=2", "outbox.interval-ms=200",
        // tracing fully on (headers are passed on), but spans go nowhere: nothing listens on port 1
        "management.tracing.export.zipkin.endpoint=http://127.0.0.1:1/api/v2/spans"})
@AutoConfigureTracing
@Import({TestcontainersConfiguration.class, KafkaContainerConfiguration.class})
class BookingKafkaIntegrationTests {

    private static final AtomicLong SLOT_IDS = new AtomicLong(200_000);
    private static final AtomicLong USER_IDS = new AtomicLong(800_000);

    @Autowired
    private BookingService bookingService;
    @Autowired
    private OutboxEventRepository outbox;
    @Autowired
    private ProcessedEventRepository processed;
    @Autowired
    private KafkaListenerEndpointRegistry registry;
    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrap;

    @Autowired
    private Tracer tracer;
    @Autowired
    private MeterRegistry meters;

    private double deadLettered(String topic) {
        var counter = meters.find("seatflow.dlt.messages").tag("topic", topic).counter();
        return counter == null ? 0 : counter.count();
    }

    @MockitoBean
    private CatalogClient catalog;

    private long newSlot(int stations) {
        long slotId = SLOT_IDS.incrementAndGet();
        when(catalog.fetchSlot(slotId)).thenReturn(catalogSlot(slotId, stations));
        return slotId;
    }

    private BookingDto payingBooking(long slotId, long stationId) {
        long user = USER_IDS.incrementAndGet();
        BookingDto hold = bookingService.createHold(user, user + "@example.com", new HoldRequest(slotId, List.of(stationId)));
        return bookingService.pay(user, hold.id(), new PayRequest("UPI", null), "k-" + hold.id());
    }

    private void paymentSucceeded(BookingDto booking, String eventId) {
        String json = Json.write(new Events.PaymentSucceeded(booking.id(), 9_000 + booking.id(), booking.totalAmount()));
        KafkaTestSupport.send(bootstrap, Topics.PAYMENT_SUCCEEDED, String.valueOf(booking.id()), json, eventId);
    }

    private List<OutboxEvent> outboxFor(Long bookingId, String topic) {
        return outbox.findAll().stream()
                .filter(e -> e.getKey().equals(String.valueOf(bookingId)) && e.getTopic().equals(topic)).toList();
    }

    @Test
    void payingPublishesPaymentRequestedAndPaymentSucceededConfirmsTheBooking() {
        BookingDto booking = payingBooking(newSlot(2), 1);

        // 1. the outbox publisher sends payment.requested to Kafka
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            List<ConsumerRecord<String, String>> sent = KafkaTestSupport.readAll(bootstrap, Topics.PAYMENT_REQUESTED);
            assertThat(sent).anySatisfy(r -> {
                assertThat(r.key()).isEqualTo(String.valueOf(booking.id()));
                assertThat(r.value()).contains("booking-" + booking.id() + ":k-" + booking.id());
                assertThat(r.headers().lastHeader("event-id")).isNotNull();
            });
        });
        assertThat(outboxFor(booking.id(), Topics.PAYMENT_REQUESTED)).allSatisfy(e -> assertThat(e.getPublishedAt()).isNotNull());

        // 2. payment-service answers; the listener confirms the booking and announces it
        paymentSucceeded(booking, UUID.randomUUID().toString());
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(bookingService.getMine(booking.userId(), booking.id()).status()).isEqualTo("CONFIRMED"));
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(KafkaTestSupport.readAll(bootstrap, Topics.BOOKING_CONFIRMED))
                        .anySatisfy(r -> assertThat(r.value()).contains("\"ticketCode\":\"SF-")
                                .contains("\"email\":\"" + booking.userId() + "@example.com\"")));
    }

    private static String traceparentOf(ConsumerRecord<String, String> record) {
        var header = record.headers().lastHeader("traceparent");
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    /** Phase 5: the trace of the pay request survives the outbox (saved now, sent later by another thread). */
    @Test
    void theTraceOfThePayRequestTravelsThroughTheOutboxIntoKafka() {
        Span request = tracer.nextSpan().name("POST /api/booking/bookings/{id}/pay").start();
        BookingDto booking;
        try (Tracer.SpanInScope ignored = tracer.withSpan(request)) {
            booking = payingBooking(newSlot(2), 1);
        } finally {
            request.end();
        }
        String traceId = request.context().traceId();

        assertThat(outboxFor(booking.id(), Topics.PAYMENT_REQUESTED)).singleElement()
                .satisfies(e -> assertThat(e.getTraceParent()).contains(traceId));
        Long bookingId = booking.id();
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(KafkaTestSupport.readAll(bootstrap, Topics.PAYMENT_REQUESTED))
                        .filteredOn(r -> r.key().equals(String.valueOf(bookingId)))
                        .singleElement()
                        .satisfies(r -> assertThat(traceparentOf(r)).as("traceparent header on Kafka")
                                .startsWith("00-" + traceId + "-")));
    }

    /** Phase 5: a consumed message's trace continues into the event the listener announces. */
    @Test
    void theTraceOfAConsumedEventContinuesIntoTheEventItCauses() {
        BookingDto booking = payingBooking(newSlot(2), 1);
        String traceId = "4bf92f3577b34da6a3ce929d0e0e4736";
        String json = Json.write(new Events.PaymentSucceeded(booking.id(), 9_000 + booking.id(), booking.totalAmount()));
        KafkaTestSupport.send(bootstrap, Topics.PAYMENT_SUCCEEDED, String.valueOf(booking.id()), json,
                UUID.randomUUID().toString(), "00-" + traceId + "-00f067aa0ba902b7-01");

        Long bookingId = booking.id();
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(outboxFor(bookingId, Topics.BOOKING_CONFIRMED)).singleElement()
                        .satisfies(e -> assertThat(e.getTraceParent()).startsWith("00-" + traceId + "-")));
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(KafkaTestSupport.readAll(bootstrap, Topics.BOOKING_CONFIRMED))
                        .filteredOn(r -> r.key().equals(String.valueOf(bookingId)))
                        .singleElement()
                        .satisfies(r -> assertThat(traceparentOf(r)).startsWith("00-" + traceId + "-")));
    }

    @Test
    void theSameEventDeliveredTwiceIsHandledOnce() {
        BookingDto booking = payingBooking(newSlot(1), 1);
        String eventId = UUID.randomUUID().toString();

        paymentSucceeded(booking, eventId);
        paymentSucceeded(booking, eventId);   // duplicate delivery

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(bookingService.getMine(booking.userId(), booking.id()).status()).isEqualTo("CONFIRMED"));
        // give the duplicate time to be consumed too, then check it changed nothing
        await().during(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(outboxFor(booking.id(), Topics.BOOKING_CONFIRMED)).hasSize(1));
        assertThat(processed.existsById(eventId)).isTrue();
    }

    @Test
    void aMessageThatCannotBeReadEndsUpInTheDeadLetterTopicAndBlocksNothing() {
        double deadBefore = deadLettered(Topics.PAYMENT_SUCCEEDED);
        BookingDto booking = payingBooking(newSlot(1), 1);
        String garbage = "this is not json " + UUID.randomUUID();
        KafkaTestSupport.send(bootstrap, Topics.PAYMENT_SUCCEEDED, "poison-" + booking.id(), garbage);
        paymentSucceeded(booking, UUID.randomUUID().toString());   // a good message right behind it

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(KafkaTestSupport.readAll(bootstrap, Topics.PAYMENT_SUCCEEDED + ".DLT"))
                        .anySatisfy(r -> assertThat(r.value()).isEqualTo(garbage)));
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(bookingService.getMine(booking.userId(), booking.id()).status()).isEqualTo("CONFIRMED"));
        assertThat(deadLettered(Topics.PAYMENT_SUCCEEDED)).as("the dashboard sees it").isEqualTo(deadBefore + 1);
    }

    @Test
    void aMessageWithoutAnEventIdGoesStraightToTheDeadLetterTopic() {
        String payload = Json.write(new Events.PaymentSucceeded(424242L, 1L, java.math.BigDecimal.TEN));
        KafkaTestSupport.send(bootstrap, Topics.PAYMENT_SUCCEEDED, "424242", payload, null);

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(KafkaTestSupport.readAll(bootstrap, Topics.PAYMENT_SUCCEEDED + ".DLT"))
                        .anySatisfy(r -> assertThat(r.value()).isEqualTo(payload)));
    }

    /** The "done when" check of the phase: stop a consumer, restart it, lose nothing, duplicate nothing. */
    @Test
    void stoppingTheConsumerAndRestartingItLosesAndDuplicatesNothing() {
        int count = 8;
        long slotId = newSlot(count);
        List<BookingDto> bookings = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            bookings.add(payingBooking(slotId, i));
        }
        var container = registry.getListenerContainer("booking-payment-succeeded");
        assertThat(container).isNotNull();

        container.stop();   // the consumer goes down
        bookings.forEach(b -> paymentSucceeded(b, UUID.randomUUID().toString()));
        // also send one of them a second time while the consumer is down
        paymentSucceeded(bookings.get(0), UUID.randomUUID().toString());
        await().during(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(bookingService.getMine(bookings.get(0).userId(), bookings.get(0).id()).status())
                        .as("nothing is processed while the consumer is stopped").isEqualTo("PAYMENT_PROCESSING"));

        container.start();   // the consumer comes back

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(bookings).allSatisfy(b ->
                assertThat(bookingService.getMine(b.userId(), b.id()).status()).isEqualTo("CONFIRMED")));
        assertThat(bookings).as("no lost event and exactly one booking.confirmed per booking")
                .allSatisfy(b -> assertThat(outboxFor(b.id(), Topics.BOOKING_CONFIRMED)).hasSize(1));
    }

    @Test
    void refundResultsFromPaymentServiceAreRecorded() {
        BookingDto booking = payingBooking(newSlot(1), 1);
        paymentSucceeded(booking, UUID.randomUUID().toString());
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(bookingService.getMine(booking.userId(), booking.id()).status()).isEqualTo("CONFIRMED"));
        bookingService.cancel(booking.userId(), booking.id());
        assertThat(bookingService.getMine(booking.userId(), booking.id()).refundStatus())
                .isEqualTo(RefundStatus.PENDING.name());

        KafkaTestSupport.send(bootstrap, Topics.PAYMENT_REFUNDED, String.valueOf(booking.id()),
                Json.write(new Events.PaymentRefunded(booking.id(), 9_000 + booking.id(), 1L)));

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(bookingService.getMine(booking.userId(), booking.id()).refundStatus())
                        .isEqualTo(RefundStatus.REFUNDED.name()));
    }
}
