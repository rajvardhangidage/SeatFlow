package com.seatflow.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.seatflow.payment.domain.PaymentStatus;
import com.seatflow.payment.messaging.Events;
import com.seatflow.payment.messaging.Json;
import com.seatflow.payment.messaging.Topics;
import com.seatflow.payment.repository.PaymentRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;

/** payment-service against a real MySQL and a real Kafka broker. */
@SpringBootTest(properties = {"payment.mock.allow-simulation=true", "messaging.retry.initial-interval-ms=50",
        "messaging.retry.max-retries=2", "outbox.interval-ms=200",
        // tracing fully on (headers are passed on), but spans go nowhere: nothing listens on port 1
        "management.tracing.export.zipkin.endpoint=http://127.0.0.1:1/api/v2/spans"})
@AutoConfigureTracing
@Import({TestcontainersConfiguration.class, KafkaContainerConfiguration.class})
class PaymentKafkaIntegrationTests {

    private static final AtomicLong BOOKING_IDS = new AtomicLong(5_000);

    @Autowired
    private PaymentRepository payments;
    @Autowired
    private KafkaListenerEndpointRegistry registry;
    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrap;

    private String request(long bookingId, String simulate, String eventId) {
        String json = Json.write(new Events.PaymentRequested(bookingId, 7L, new BigDecimal("250.00"), "UPI", simulate,
                "booking-" + bookingId + ":k"));
        KafkaTestSupport.send(bootstrap, Topics.PAYMENT_REQUESTED, String.valueOf(bookingId), json, eventId);
        return eventId;
    }

    private List<ConsumerRecord<String, String>> on(String topic, long bookingId) {
        return KafkaTestSupport.readAll(bootstrap, topic).stream()
                .filter(r -> r.key().equals(String.valueOf(bookingId))).toList();
    }

    private void awaitOne(String topic, long bookingId) {
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(on(topic, bookingId)).hasSize(1));
    }

    @Test
    void aPaymentRequestIsChargedOnceAndPaymentSucceededIsAnnounced() {
        long booking = BOOKING_IDS.incrementAndGet();
        request(booking, null, UUID.randomUUID().toString());

        awaitOne(Topics.PAYMENT_SUCCEEDED, booking);
        assertThat(payments.findByBookingIdOrderByIdAsc(booking)).singleElement()
                .satisfies(p -> assertThat(p.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED));
        assertThat(on(Topics.PAYMENT_SUCCEEDED, booking).get(0).headers().lastHeader("event-id")).isNotNull();
    }

    /** Phase 5: booking's trace continues through payment-service's listener and outbox. */
    @Test
    void theTraceOfAPaymentRequestContinuesIntoPaymentSucceeded() {
        long bookingId = BOOKING_IDS.incrementAndGet();
        String traceId = "0af7651916cd43dd8448eb211c80319c";
        String json = Json.write(new Events.PaymentRequested(bookingId, 7L, new BigDecimal("250.00"), "UPI", "SUCCESS",
                "booking-" + bookingId + ":k", Instant.now().plusSeconds(300)));
        KafkaTestSupport.send(bootstrap, Topics.PAYMENT_REQUESTED, String.valueOf(bookingId), json,
                UUID.randomUUID().toString(), "00-" + traceId + "-b7ad6b7169203331-01");

        awaitOne(Topics.PAYMENT_SUCCEEDED, bookingId);
        assertThat(on(Topics.PAYMENT_SUCCEEDED, bookingId)).singleElement().satisfies(r -> {
            var header = r.headers().lastHeader("traceparent");
            assertThat(header).as("traceparent header").isNotNull();
            assertThat(new String(header.value(), StandardCharsets.UTF_8)).startsWith("00-" + traceId + "-");
        });
    }

    @Test
    void aSimulatedFailureAnnouncesPaymentFailed() {
        long booking = BOOKING_IDS.incrementAndGet();
        request(booking, "FAIL", UUID.randomUUID().toString());

        awaitOne(Topics.PAYMENT_FAILED, booking);
        assertThat(on(Topics.PAYMENT_SUCCEEDED, booking)).isEmpty();
    }

    @Test
    void aRequestPickedUpAfterItsDeadlineChargesNothingAndAnnouncesPaymentFailed() {
        long booking = BOOKING_IDS.incrementAndGet();
        String json = Json.write(new Events.PaymentRequested(booking, 7L, new BigDecimal("250.00"), "UPI", null,
                "booking-" + booking + ":k", java.time.Instant.now().minusSeconds(60)));
        KafkaTestSupport.send(bootstrap, Topics.PAYMENT_REQUESTED, String.valueOf(booking), json);

        awaitOne(Topics.PAYMENT_FAILED, booking);
        assertThat(payments.findByBookingIdOrderByIdAsc(booking)).as("no money was taken").isEmpty();
        assertThat(on(Topics.PAYMENT_SUCCEEDED, booking)).isEmpty();
    }

    @Test
    void theSameRequestDeliveredTwiceChargesOnce() {
        long booking = BOOKING_IDS.incrementAndGet();
        String eventId = UUID.randomUUID().toString();
        request(booking, null, eventId);
        request(booking, null, eventId);                       // same event id: a redelivery
        request(booking, null, UUID.randomUUID().toString());  // new event id, same idempotency key: a retry from booking

        awaitOne(Topics.PAYMENT_SUCCEEDED, booking);
        await().during(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(payments.findByBookingIdOrderByIdAsc(booking)).hasSize(1));
    }

    @Test
    void aCancellationWithMoneyTakenRefundsOnceEvenIfAskedTwice() {
        long booking = BOOKING_IDS.incrementAndGet();
        request(booking, null, UUID.randomUUID().toString());
        awaitOne(Topics.PAYMENT_SUCCEEDED, booking);
        long paymentId = payments.findByBookingIdOrderByIdAsc(booking).get(0).getId();

        String cancelled = Json.write(new Events.BookingCancelled(booking, 7L, "a@b.c", "CANCELLED_BY_USER", paymentId,
                true, "Zone", "Game", "2030-01-01T10:00:00Z"));
        KafkaTestSupport.send(bootstrap, Topics.BOOKING_CANCELLED, String.valueOf(booking), cancelled);
        KafkaTestSupport.send(bootstrap, Topics.BOOKING_CANCELLED, String.valueOf(booking), cancelled);   // e.g. admin retry

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(on(Topics.PAYMENT_REFUNDED, booking)).hasSizeGreaterThanOrEqualTo(2));
        assertThat(payments.findById(paymentId)).get().satisfies(p -> assertThat(p.getStatus()).isEqualTo(PaymentStatus.REFUNDED));
        // both answers point at the very same single refund
        assertThat(on(Topics.PAYMENT_REFUNDED, booking).stream().map(ConsumerRecord::value)
                .map(v -> v.replaceAll(".*\"refundId\":(\\d+).*", "$1")).distinct()).hasSize(1);
        assertThat(on(Topics.PAYMENT_REFUND_FAILED, booking)).isEmpty();
    }

    @Test
    void aCancellationWithoutRefundIsIgnoredAndARefundOfAnUnknownPaymentIsReportedFailed() {
        long plain = BOOKING_IDS.incrementAndGet();
        KafkaTestSupport.send(bootstrap, Topics.BOOKING_CANCELLED, String.valueOf(plain), Json.write(new Events.BookingCancelled(
                plain, 7L, "a@b.c", "HOLD_EXPIRED", null, false, "Zone", "Game", "2030-01-01T10:00:00Z")));
        long unknown = BOOKING_IDS.incrementAndGet();
        KafkaTestSupport.send(bootstrap, Topics.BOOKING_CANCELLED, String.valueOf(unknown), Json.write(new Events.BookingCancelled(
                unknown, 7L, "a@b.c", "CANCELLED_BY_USER", 987654L, true, "Zone", "Game", "2030-01-01T10:00:00Z")));

        awaitOne(Topics.PAYMENT_REFUND_FAILED, unknown);
        assertThat(on(Topics.PAYMENT_REFUNDED, plain)).isEmpty();
        assertThat(on(Topics.PAYMENT_REFUND_FAILED, plain)).isEmpty();
    }

    @Test
    void aMessageThatCannotBeReadEndsUpInTheDeadLetterTopic() {
        String garbage = "not json " + UUID.randomUUID();
        KafkaTestSupport.send(bootstrap, Topics.PAYMENT_REQUESTED, "poison", garbage);

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(KafkaTestSupport.readAll(bootstrap, Topics.PAYMENT_REQUESTED + ".DLT"))
                        .anySatisfy(r -> assertThat(r.value()).isEqualTo(garbage)));
    }

    /** The phase's "done when" check, on the payment side: stop the consumer, restart it, lose and duplicate nothing. */
    @Test
    void stoppingTheConsumerAndRestartingItLosesAndDuplicatesNothing() {
        var container = registry.getListenerContainer("payment-requested");
        assertThat(container).isNotNull();
        List<Long> bookings = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            bookings.add(BOOKING_IDS.incrementAndGet());
        }

        container.stop();
        bookings.forEach(b -> request(b, null, UUID.randomUUID().toString()));
        request(bookings.get(0), null, UUID.randomUUID().toString());   // a repeat while it was down
        await().during(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(payments.findByBookingIdOrderByIdAsc(bookings.get(0))).as("nothing is handled while stopped").isEmpty());

        container.start();

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(bookings).allSatisfy(b ->
                assertThat(payments.findByBookingIdOrderByIdAsc(b)).hasSize(1)));
        assertThat(bookings).allSatisfy(b -> assertThat(on(Topics.PAYMENT_SUCCEEDED, b)).hasSize(1));
    }
}
