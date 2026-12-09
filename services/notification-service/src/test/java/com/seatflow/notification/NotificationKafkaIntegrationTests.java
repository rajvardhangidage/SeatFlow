package com.seatflow.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.seatflow.notification.messaging.Events;
import com.seatflow.notification.messaging.Json;
import com.seatflow.notification.messaging.Topics;
import com.seatflow.notification.repository.NotificationLogRepository;
import com.seatflow.notification.service.EmailSender;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** notification-service against a real MySQL and a real Kafka broker; only the mail server is faked. */
@SpringBootTest(properties = {"messaging.retry.initial-interval-ms=50", "messaging.retry.max-retries=2"})
@Import({TestcontainersConfiguration.class, KafkaContainerConfiguration.class})
class NotificationKafkaIntegrationTests {

    private static final AtomicLong BOOKING_IDS = new AtomicLong(9_000);

    @Autowired
    private NotificationLogRepository logs;
    @Autowired
    private KafkaListenerEndpointRegistry registry;
    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrap;

    @MockitoBean
    private EmailSender sender;

    private String confirmedEvent(long bookingId, String email, String eventId) {
        String json = Json.write(new Events.BookingConfirmed(bookingId, 7L, email, "SF-" + bookingId, "Neon Arena",
                "Valorant", "2030-01-02T18:00:00Z", List.of("PC-1"), new BigDecimal("100.00")));
        KafkaTestSupport.send(bootstrap, Topics.BOOKING_CONFIRMED, String.valueOf(bookingId), json, eventId);
        return eventId;
    }

    @Test
    void aConfirmedBookingEventSendsOneEmailAndIsLogged() {
        long booking = BOOKING_IDS.incrementAndGet();
        confirmedEvent(booking, "gamer" + booking + "@example.com", UUID.randomUUID().toString());

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                verify(sender).send(eq("gamer" + booking + "@example.com"), any(), any()));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(logs.findByBookingIdOrderByIdAsc(booking)).singleElement()
                        .satisfies(l -> assertThat(l.getStatus()).isEqualTo("SENT")));
    }

    @Test
    void theSameEventTwiceSendsOneEmail() {
        long booking = BOOKING_IDS.incrementAndGet();
        String eventId = UUID.randomUUID().toString();
        String email = "dup" + booking + "@example.com";
        confirmedEvent(booking, email, eventId);
        confirmedEvent(booking, email, eventId);

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> verify(sender).send(eq(email), any(), any()));
        await().during(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            verify(sender, times(1)).send(eq(email), any(), any());
            assertThat(logs.findByBookingIdOrderByIdAsc(booking)).hasSize(1);
        });
    }

    @Test
    void aMailServerThatKeepsFailingSendsTheEventToTheDeadLetterTopic() {
        long booking = BOOKING_IDS.incrementAndGet();
        String email = "broken" + booking + "@example.com";
        doThrow(new IllegalStateException("smtp down")).when(sender).send(eq(email), any(), any());
        confirmedEvent(booking, email, UUID.randomUUID().toString());

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(KafkaTestSupport.readAll(bootstrap, Topics.BOOKING_CONFIRMED + ".DLT"))
                        .anySatisfy(r -> assertThat(r.key()).isEqualTo(String.valueOf(booking))));
        assertThat(logs.findByBookingIdOrderByIdAsc(booking)).as("a failed send is never logged as sent").isEmpty();
    }

    @Test
    void aCancellationEventWithoutAnEmailIsLoggedAsSkipped() {
        long booking = BOOKING_IDS.incrementAndGet();
        String json = Json.write(new Events.BookingCancelled(booking, 7L, null, "CANCELLED_BY_USER", null, false,
                "Neon Arena", "Valorant", "2030-01-02T18:00:00Z"));
        KafkaTestSupport.send(bootstrap, Topics.BOOKING_CANCELLED, String.valueOf(booking), json);

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(logs.findByBookingIdOrderByIdAsc(booking)).singleElement()
                        .satisfies(l -> assertThat(l.getStatus()).isEqualTo("SKIPPED")));
    }

    @Test
    void stoppingTheConsumerAndRestartingItLosesAndDuplicatesNothing() {
        var container = registry.getListenerContainer("notification-booking-confirmed");
        assertThat(container).isNotNull();
        List<Long> bookings = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            bookings.add(BOOKING_IDS.incrementAndGet());
        }

        container.stop();
        String repeated = UUID.randomUUID().toString();
        bookings.forEach(b -> confirmedEvent(b, "restart" + b + "@example.com", b.equals(bookings.get(0)) ? repeated : UUID.randomUUID().toString()));
        confirmedEvent(bookings.get(0), "restart" + bookings.get(0) + "@example.com", repeated);   // redelivery while down
        await().during(Duration.ofSeconds(3)).atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(logs.findByBookingIdOrderByIdAsc(bookings.get(0))).as("nothing is sent while stopped").isEmpty());

        container.start();

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(bookings).allSatisfy(b ->
                assertThat(logs.findByBookingIdOrderByIdAsc(b)).hasSize(1)));
        bookings.forEach(b -> verify(sender, times(1)).send(eq("restart" + b + "@example.com"), any(), any()));
    }
}
