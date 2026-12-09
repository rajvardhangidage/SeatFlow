package com.seatflow.booking;

import static com.seatflow.booking.ConcurrencyTestSupport.catalogSlot;
import static com.seatflow.booking.ConcurrencyTestSupport.runTogether;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.seatflow.booking.ConcurrencyTestSupport.Outcome;
import com.seatflow.booking.client.CatalogClient;
import com.seatflow.booking.domain.SlotStation;
import com.seatflow.booking.domain.StationState;
import com.seatflow.booking.messaging.Events;
import com.seatflow.booking.messaging.OutboxEvent;
import com.seatflow.booking.messaging.OutboxEventRepository;
import com.seatflow.booking.messaging.Topics;
import com.seatflow.booking.service.PaymentEventHandler;
import com.seatflow.booking.repository.BookingRepository;
import com.seatflow.booking.repository.SlotStationRepository;
import com.seatflow.booking.service.BookingService;
import com.seatflow.booking.service.SlotInventoryService;
import com.seatflow.booking.web.ApiException;
import com.seatflow.booking.web.BookingDtos.BookingDto;
import com.seatflow.booking.web.BookingDtos.HoldRequest;
import com.seatflow.booking.web.BookingDtos.PayRequest;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * THE RULE: a station in a slot is sold to at most one booking.
 * These tests run against a real MySQL and fire the requests at the same instant, which is the only
 * way to know the row locks really work.
 */
@SpringBootTest(properties = "booking.expiry.enabled=false")
@WithoutKafka
@Import(TestcontainersConfiguration.class)
class HoldConcurrencyIntegrationTests {

    private static final AtomicLong SLOT_IDS = new AtomicLong(10_000);

    @Autowired
    private BookingService bookingService;
    @Autowired
    private SlotInventoryService inventory;
    @Autowired
    private SlotStationRepository slotStations;
    @Autowired
    private BookingRepository bookings;

    @MockitoBean
    private CatalogClient catalog;
    @Autowired
    private PaymentEventHandler paymentEvents;
    @Autowired
    private OutboxEventRepository outboxEvents;

    private long newSlot(int stationCount) {
        long slotId = SLOT_IDS.incrementAndGet();
        when(catalog.fetchSlot(slotId)).thenReturn(catalogSlot(slotId, stationCount));
        inventory.ensureLoaded(slotId);   // open it for sale (the first-view race has its own test)
        return slotId;
    }

    private static boolean isConflict(Throwable t) {
        return t instanceof ApiException e && e.getStatus() == HttpStatus.CONFLICT;
    }

    private List<String> outboxTopics(Long bookingId) {
        return outboxEvents.findAll().stream().filter(e -> e.getKey().equals(String.valueOf(bookingId)))
                .map(OutboxEvent::getTopic).toList();
    }

    private List<SlotStation> rows(long slotId) {
        return slotStations.findBySlotIdOrderByGridRowAscGridColAsc(slotId);
    }

    @Test
    void fiftyParallelRequestsForTheSameStationGiveExactlyOneSuccess() throws Exception {
        long slotId = newSlot(3);

        List<Outcome<BookingDto>> outcomes = runTogether(50, i -> () ->
                bookingService.createHold(1_000L + i, new HoldRequest(slotId, List.of(1L))));

        List<Outcome<BookingDto>> winners = outcomes.stream().filter(Outcome::succeeded).toList();
        assertThat(winners).as("exactly one booking gets the station").hasSize(1);
        assertThat(outcomes.stream().filter(o -> !o.succeeded()).map(Outcome::error))
                .as("everyone else gets a clean 409, not a 500 or a deadlock")
                .hasSize(49).allMatch(HoldConcurrencyIntegrationTests::isConflict);

        Long winningBooking = winners.get(0).value().id();
        SlotStation station = rows(slotId).get(0);
        assertThat(station.getStatus()).isEqualTo(StationState.HELD);
        assertThat(station.getBookingId()).isEqualTo(winningBooking);
        assertThat(rows(slotId).subList(1, 3)).allSatisfy(r -> assertThat(r.getStatus())
                .isEqualTo(StationState.AVAILABLE));
        assertThat(bookings.findAll().stream().filter(b -> b.getSlotId() == slotId).count())
                .as("losers leave no booking behind").isEqualTo(1);
    }

    @Test
    void overlappingMultiStationRequestsNeverDeadlockOrDoubleSell() throws Exception {
        long slotId = newSlot(3);

        // Everybody wants station 2; half also want 1, half also want 3.
        List<Outcome<BookingDto>> outcomes = runTogether(40, i -> () ->
                bookingService.createHold(2_000L + i, new HoldRequest(slotId,
                        i % 2 == 0 ? List.of(2L, 1L) : List.of(3L, 2L))));

        assertThat(outcomes.stream().filter(Outcome::succeeded)).hasSize(1);
        assertThat(outcomes.stream().filter(o -> !o.succeeded()).map(Outcome::error))
                .allMatch(HoldConcurrencyIntegrationTests::isConflict);
        Long owner = rows(slotId).get(1).getBookingId();
        assertThat(owner).isNotNull();
        // Stations 1 or 3 belong to that same booking or to nobody, never to a different booking.
        assertThat(rows(slotId)).allSatisfy(r -> assertThat(r.getBookingId()).isIn(owner, null));
    }

    @Test
    void requestsForDifferentStationsAllSucceed() throws Exception {
        long slotId = newSlot(4);

        List<Outcome<BookingDto>> outcomes = runTogether(4, i -> () ->
                bookingService.createHold(3_000L + i, new HoldRequest(slotId, List.of(i + 1L))));

        assertThat(outcomes).allMatch(Outcome::succeeded);
        assertThat(rows(slotId)).allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(StationState.HELD));
        assertThat(rows(slotId).stream().map(SlotStation::getBookingId).distinct()).hasSize(4);
    }

    @Test
    void oneUserCannotHoldTwiceOnTheSameSlotEvenWithTwoSimultaneousRequests() throws Exception {
        long slotId = newSlot(2);

        List<Outcome<BookingDto>> outcomes = runTogether(2, i -> () ->
                bookingService.createHold(4_000L, new HoldRequest(slotId, List.of(i + 1L))));

        assertThat(outcomes.stream().filter(Outcome::succeeded)).as("one active hold per user per slot").hasSize(1);
        Throwable loser = outcomes.stream().filter(o -> !o.succeeded()).findFirst().orElseThrow().error();
        assertThat(isConflict(loser)).isTrue();
        assertThat(rows(slotId).stream().filter(r -> r.getStatus() == StationState.HELD)).hasSize(1);
    }

    @Test
    void manyRequestsViewingANewSlotAtOnceOpenItExactlyOnce() throws Exception {
        long slotId = SLOT_IDS.incrementAndGet();
        when(catalog.fetchSlot(slotId)).thenReturn(catalogSlot(slotId, 5));

        List<Outcome<Object>> outcomes = runTogether(20, i -> () -> inventory.availability(slotId));

        assertThat(outcomes).allMatch(Outcome::succeeded);
        assertThat(rows(slotId)).as("one row per station, no duplicates").hasSize(5);
    }

    @Test
    void payingConfirmsTheBookingAndCancellingRefundsAndFreesTheStation() {
        long slotId = newSlot(2);
        BookingDto hold = bookingService.createHold(5_000L, new HoldRequest(slotId, List.of(1L)));

        BookingDto paying = bookingService.pay(5_000L, hold.id(), new PayRequest("CARD", null), "attempt-1");
        assertThat(paying.status()).isEqualTo("PAYMENT_PROCESSING");
        assertThat(outboxTopics(hold.id())).containsExactly(Topics.PAYMENT_REQUESTED);

        // payment-service's answer arrives (through Kafka in real life)
        paymentEvents.onPaymentSucceeded(UUID.randomUUID().toString(),
                new Events.PaymentSucceeded(hold.id(), 55L, paying.totalAmount()));
        BookingDto paid = bookingService.getMine(5_000L, hold.id());
        assertThat(paid.status()).isEqualTo("CONFIRMED");
        assertThat(paid.ticketCode()).startsWith("SF-");
        assertThat(rows(slotId).get(0).getStatus()).isEqualTo(StationState.BOOKED);
        assertThatThrownBy(() -> bookingService.createHold(5_001L, new HoldRequest(slotId, List.of(1L))))
                .as("a booked station cannot be taken").isInstanceOf(ApiException.class);

        BookingDto cancelled = bookingService.cancel(5_000L, hold.id());
        assertThat(cancelled.status()).isEqualTo("CANCELLED");
        assertThat(cancelled.refundStatus()).isEqualTo("PENDING");
        assertThat(outboxTopics(hold.id())).contains(Topics.BOOKING_CONFIRMED, Topics.BOOKING_CANCELLED);

        paymentEvents.onRefunded(UUID.randomUUID().toString(), new Events.PaymentRefunded(hold.id(), 55L, 1L));
        assertThat(bookingService.getMine(5_000L, hold.id()).refundStatus()).isEqualTo("REFUNDED");
        assertThat(bookingService.createHold(5_001L, new HoldRequest(slotId, List.of(1L))).status())
                .as("the station can be sold again").isEqualTo("PENDING_PAYMENT");
    }

    @Test
    void aFailedPaymentGivesTheStationBackImmediately() {
        long slotId = newSlot(1);
        BookingDto hold = bookingService.createHold(6_000L, new HoldRequest(slotId, List.of(1L)));
        bookingService.pay(6_000L, hold.id(), new PayRequest("CARD", "FAIL"), "attempt-1");

        paymentEvents.onPaymentFailed(UUID.randomUUID().toString(), new Events.PaymentFailed(hold.id(), 56L, "declined"));

        assertThat(bookingService.getMine(6_000L, hold.id()).status()).isEqualTo("CANCELLED");
        assertThat(rows(slotId).get(0).getStatus()).isEqualTo(StationState.AVAILABLE);
    }

    @Test
    void theSameSuccessEventDeliveredTwiceConfirmsOnce() {
        long slotId = newSlot(1);
        BookingDto hold = bookingService.createHold(6_100L, new HoldRequest(slotId, List.of(1L)));
        bookingService.pay(6_100L, hold.id(), new PayRequest("UPI", null), "k");
        String eventId = UUID.randomUUID().toString();
        Events.PaymentSucceeded event = new Events.PaymentSucceeded(hold.id(), 57L, hold.totalAmount());

        paymentEvents.onPaymentSucceeded(eventId, event);
        String ticket = bookingService.getMine(6_100L, hold.id()).ticketCode();
        paymentEvents.onPaymentSucceeded(eventId, event);   // delivered a second time

        assertThat(bookingService.getMine(6_100L, hold.id()).ticketCode()).isEqualTo(ticket);
        assertThat(outboxTopics(hold.id()).stream().filter(Topics.BOOKING_CONFIRMED::equals)).hasSize(1);
    }

    @Test
    void aLatePaymentForAnExpiredBookingStartsARefundAndNeverConfirms() {
        long slotId = newSlot(1);
        BookingDto hold = bookingService.createHold(6_200L, new HoldRequest(slotId, List.of(1L)));
        bookingService.cancel(6_200L, hold.id());   // customer gave up while the payment was in flight

        paymentEvents.onPaymentSucceeded(UUID.randomUUID().toString(),
                new Events.PaymentSucceeded(hold.id(), 58L, hold.totalAmount()));

        BookingDto result = bookingService.getMine(6_200L, hold.id());
        assertThat(result.status()).isEqualTo("CANCELLED");
        assertThat(result.refundStatus()).isEqualTo("PENDING");
        assertThat(outboxTopics(hold.id())).contains(Topics.BOOKING_CANCELLED);
        assertThat(rows(slotId).get(0).getStatus()).isEqualTo(StationState.AVAILABLE);
    }
}
