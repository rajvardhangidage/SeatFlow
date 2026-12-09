package com.seatflow.booking.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.seatflow.booking.metrics.BookingMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import com.seatflow.booking.config.BookingProperties;
import com.seatflow.booking.domain.Booking;
import com.seatflow.booking.domain.BookingSlot;
import com.seatflow.booking.domain.BookingStation;
import com.seatflow.booking.domain.BookingStatus;
import com.seatflow.booking.domain.RefundStatus;
import com.seatflow.booking.domain.SlotStation;
import com.seatflow.booking.domain.StationState;
import com.seatflow.booking.messaging.Events;
import com.seatflow.booking.messaging.OutboxService;
import com.seatflow.booking.messaging.Topics;
import com.seatflow.booking.repository.BookingRepository;
import com.seatflow.booking.repository.BookingSlotRepository;
import com.seatflow.booking.repository.BookingStationRepository;
import com.seatflow.booking.repository.SlotStationRepository;
import com.seatflow.booking.web.ApiException;
import com.seatflow.booking.web.BookingDtos.BookingDto;
import com.seatflow.booking.web.BookingDtos.HoldRequest;
import com.seatflow.booking.web.BookingDtos.PayRequest;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * The booking rules, with the database and payment-service replaced by mocks and a clock the test
 * controls. The locking itself is proven against a real MySQL in HoldConcurrencyIntegrationTests.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class BookingServiceTest {

    private static final long SLOT_ID = 500L;
    private static final long USER = 7L;

    @Mock
    private BookingRepository bookings;
    @Mock
    private BookingSlotRepository bookingSlots;
    @Mock
    private BookingStationRepository bookingStations;
    @Mock
    private SlotStationRepository slotStations;
    @Mock
    private SlotInventoryService inventory;
    @Mock
    private OutboxService outbox;
    @Mock
    private BookingEventFactory eventFactory;
    @Mock
    private BookingMapper mapper;
    @Captor
    private ArgumentCaptor<List<BookingStation>> savedStations;

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-10T10:00:00Z"));
    private BookingService service;
    private BookingSlot slot;

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    private double count(String name, String outcome) {
        var counter = outcome == null ? meters.find(name).counter() : meters.find(name).tag("outcome", outcome).counter();
        return counter == null ? 0 : counter.count();
    }

    @BeforeEach
    void setUp() {
        BookingProperties props = new BookingProperties(10, 10, 2, new BookingProperties.Expiry(true, 30000, 100), 120, 30);
        service = new BookingService(bookings, bookingSlots, bookingStations, slotStations, inventory, outbox,
                eventFactory, mapper, props, clock, mock(PlatformTransactionManager.class), new BookingMetrics(meters));
        slot = new BookingSlot(SLOT_ID, 1L, "Neon Arena", "Valorant", "PC",
                clock.instant().plus(Duration.ofHours(5)), clock.instant().plus(Duration.ofHours(6)));
        when(inventory.ensureLoaded(SLOT_ID)).thenReturn(slot);
        when(bookingSlots.findById(SLOT_ID)).thenReturn(Optional.of(slot));
        when(mapper.toDto(any(Booking.class))).thenAnswer(i -> dto(i.getArgument(0)));
        when(bookings.lockStaleHolds(anyLong(), anyLong(), any())).thenReturn(List.of());
    }

    // ---------------------------------------------------------------- helpers

    private static BookingDto dto(Booking b) {
        return new BookingDto(b.getId(), b.getUserId(), b.getStatus().name(), null, List.of(), b.getTotalAmount(),
                b.getHoldExpiresAt(), b.getTicketCode(), b.getRefundStatus().name(), b.getCancelReason(),
                b.getCreatedAt());
    }

    private static SlotStation station(long id, String label, String price) {
        return new SlotStation(SLOT_ID, id, label, "STANDARD", 1, (int) id, new BigDecimal(price));
    }

    private Booking pending(long id, long userId) {
        Booking b = new Booking(userId, SLOT_ID, new BigDecimal("250.00"),
                clock.instant().plus(Duration.ofMinutes(10)), clock.instant());
        ReflectionTestUtils.setField(b, "id", id);
        return b;
    }

    /** Two stations held by the booking, as they are after a successful hold. */
    private List<SlotStation> heldBy(Booking b) {
        List<SlotStation> rows = new ArrayList<>(List.of(station(1, "PC-01", "100.00"), station(2, "PC-02", "150.00")));
        rows.forEach(r -> r.hold(b.getId(), b.getHoldExpiresAt()));
        return rows;
    }

    private void bookingExists(Booking b, List<SlotStation> owned) {
        when(bookings.findByIdAndUserId(b.getId(), b.getUserId())).thenReturn(Optional.of(b));
        when(bookings.findByIdForUpdate(b.getId())).thenReturn(Optional.of(b));
        when(bookings.findById(b.getId())).thenReturn(Optional.of(b));
        when(slotStations.lockByBooking(b.getId())).thenReturn(owned);
        when(bookingStations.findByBookingId(b.getId())).thenReturn(owned.stream()
                .map(r -> new BookingStation(b.getId(), r.getStationId(), r.getLabel(), r.getTier(), r.getPrice()))
                .toList());
    }

    private static final PayRequest CARD = new PayRequest("CARD", null);

    // ---------------------------------------------------------------- hold

    @Test
    void holdRejectsTheSameStationTwice() {
        assertThatThrownBy(() -> service.createHold(USER, new HoldRequest(SLOT_ID, List.of(1L, 1L))))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(inventory, never()).ensureLoaded(anyLong());
    }

    @Test
    void holdRejectsMoreStationsThanTheLimit() {
        List<Long> eleven = java.util.stream.LongStream.rangeClosed(1, 11).boxed().toList();

        assertThatThrownBy(() -> service.createHold(USER, new HoldRequest(SLOT_ID, eleven)))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getMessage()).contains("10");
                });
    }

    @Test
    void holdRejectsASlotThatHasAlreadyStarted() {
        clock.advance(Duration.ofHours(5));

        assertThatThrownBy(() -> service.createHold(USER, new HoldRequest(SLOT_ID, List.of(1L))))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void holdTakesTheStationsAndSetsATenMinuteExpiry() {
        List<SlotStation> rows = List.of(station(1, "PC-01", "100.00"), station(2, "PC-02", "150.00"));
        when(slotStations.lockStations(eq(SLOT_ID), anyCollection())).thenReturn(rows);
        when(bookings.saveAndFlush(any(Booking.class))).thenAnswer(i -> {
            Booking b = i.getArgument(0);
            ReflectionTestUtils.setField(b, "id", 900L);
            return b;
        });

        BookingDto result = service.createHold(USER, new HoldRequest(SLOT_ID, List.of(2L, 1L)));

        assertThat(result.status()).isEqualTo("PENDING_PAYMENT");
        assertThat(result.totalAmount()).isEqualByComparingTo("250.00");
        assertThat(result.holdExpiresAt()).isEqualTo(clock.instant().plus(Duration.ofMinutes(10)));
        assertThat(rows).allSatisfy(r -> {
            assertThat(r.getStatus()).isEqualTo(StationState.HELD);
            assertThat(r.getBookingId()).isEqualTo(900L);
        });
        verify(bookingStations).saveAll(savedStations.capture());
        assertThat(savedStations.getValue()).hasSize(2);
        assertThat(count("seatflow.bookings.held", null)).isEqualTo(1);
    }

    @Test
    void holdNamesTheStationsThatWereJustTaken() {
        SlotStation free = station(1, "PC-01", "100.00");
        SlotStation taken = station(2, "PC-02", "100.00");
        taken.hold(999L, clock.instant().plus(Duration.ofMinutes(5)));   // someone else's live hold
        when(slotStations.lockStations(eq(SLOT_ID), anyCollection())).thenReturn(List.of(free, taken));

        assertThatThrownBy(() -> service.createHold(USER, new HoldRequest(SLOT_ID, List.of(1L, 2L))))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getMessage()).contains("PC-02").doesNotContain("PC-01");
                });
        verify(bookings, never()).saveAndFlush(any());
        assertThat(free.getStatus()).as("nothing is changed when one station is taken").isEqualTo(StationState.AVAILABLE);
    }

    @Test
    void holdMayTakeAStationWhoseOldHoldRanOut() {
        SlotStation stale = station(1, "PC-01", "100.00");
        stale.hold(999L, clock.instant().minusSeconds(1));   // expired a second ago, job has not run yet
        when(slotStations.lockStations(eq(SLOT_ID), anyCollection())).thenReturn(List.of(stale));
        when(bookings.saveAndFlush(any(Booking.class))).thenAnswer(i -> {
            Booking b = i.getArgument(0);
            ReflectionTestUtils.setField(b, "id", 901L);
            return b;
        });

        service.createHold(USER, new HoldRequest(SLOT_ID, List.of(1L)));

        assertThat(stale.getBookingId()).isEqualTo(901L);
        assertThat(stale.getStatus()).isEqualTo(StationState.HELD);
    }

    @Test
    void holdFirstExpiresTheUsersOwnStaleHoldOnTheSameSlot() {
        Booking old = pending(40L, USER);
        clock.advance(Duration.ofMinutes(11));
        List<SlotStation> oldRows = heldBy(old);
        when(bookings.lockStaleHolds(USER, SLOT_ID, clock.instant())).thenReturn(List.of(old));
        when(slotStations.lockByBooking(40L)).thenReturn(oldRows);
        when(slotStations.lockStations(eq(SLOT_ID), anyCollection())).thenReturn(List.of(oldRows.get(0)));
        when(bookings.saveAndFlush(any(Booking.class))).thenAnswer(i -> {
            Booking b = i.getArgument(0);
            ReflectionTestUtils.setField(b, "id", 902L);
            return b;
        });

        service.createHold(USER, new HoldRequest(SLOT_ID, List.of(1L)));

        assertThat(old.getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(oldRows.get(1).getStatus()).as("the old hold's other station is free again")
                .isEqualTo(StationState.AVAILABLE);
    }

    // ---------------------------------------------------------------- pay

    @Test
    void payingMovesTheBookingToProcessingAndAsksPaymentServiceThroughAnEvent() {
        Booking b = pending(10L, USER);
        List<SlotStation> rows = heldBy(b);
        bookingExists(b, rows);

        BookingDto result = service.pay(USER, 10L, CARD, "key-1");

        assertThat(result.status()).isEqualTo("PAYMENT_PROCESSING");
        ArgumentCaptor<Object> event = ArgumentCaptor.forClass(Object.class);
        verify(outbox).add(eq(Topics.PAYMENT_REQUESTED), eq(10L), event.capture());
        Events.PaymentRequested requested = (Events.PaymentRequested) event.getValue();
        assertThat(requested.bookingId()).isEqualTo(10L);
        assertThat(requested.amount()).isEqualByComparingTo("250.00");   // the server's price, not the browser's
        assertThat(requested.idempotencyKey()).isEqualTo("booking-10:key-1");
        assertThat(requested.method()).isEqualTo("CARD");
        // payment-service must not start the charge in the last 30 seconds of the hold, or after it.
        assertThat(requested.payBy()).isEqualTo(b.getHoldExpiresAt().minusSeconds(30));
    }

    @Test
    void payingStretchesTheHoldSoASlowAnswerDoesNotLoseTheStations() {
        Booking b = pending(10L, USER);
        List<SlotStation> rows = heldBy(b);
        bookingExists(b, rows);
        clock.advance(Duration.ofMinutes(9).plusSeconds(30));   // 30 seconds of the hold left

        service.pay(USER, 10L, CARD, "key-1");

        Instant expected = clock.instant().plusSeconds(120);
        assertThat(b.getHoldExpiresAt()).isEqualTo(expected);
        assertThat(rows).allSatisfy(r -> assertThat(r.getHoldExpiresAt()).isEqualTo(expected));
    }

    @Test
    void pressingPayTwiceSendsOnlyOneRequest() {
        Booking b = pending(10L, USER);
        bookingExists(b, heldBy(b));

        service.pay(USER, 10L, CARD, "key-1");
        BookingDto second = service.pay(USER, 10L, CARD, "key-2");

        assertThat(second.status()).isEqualTo("PAYMENT_PROCESSING");
        verify(outbox, org.mockito.Mockito.times(1)).add(eq(Topics.PAYMENT_REQUESTED), any(), any());
    }

    @Test
    void payingAfterTheHoldExpiredReleasesTheStationsAndSendsNothing() {
        Booking b = pending(10L, USER);
        List<SlotStation> rows = heldBy(b);
        bookingExists(b, rows);
        clock.advance(Duration.ofMinutes(11));

        assertThatThrownBy(() -> service.pay(USER, 10L, CARD, "key-1"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getMessage()).contains("expired"));

        assertThat(b.getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(rows).allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(StationState.AVAILABLE));
        verify(outbox, never()).add(any(), any(), any());
    }

    @Test
    void payingAConfirmedBookingAgainIsHarmless() {
        Booking b = pending(10L, USER);
        b.confirm("SF-AAAAAAAA", 77L, clock.instant());
        bookingExists(b, List.of());

        BookingDto result = service.pay(USER, 10L, CARD, "key-1");

        assertThat(result.status()).isEqualTo("CONFIRMED");
        verify(outbox, never()).add(any(), any(), any());
    }

    @Test
    void anotherUsersBookingLooksLikeItDoesNotExist() {
        Booking b = pending(10L, 999L);
        bookingExists(b, heldBy(b));

        assertThatThrownBy(() -> service.pay(USER, 10L, CARD, "key-1"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> service.cancel(USER, 10L))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    // ---------------------------------------------------------------- cancel

    @Test
    void cancellingAPendingBookingReleasesTheHoldEarlyWithoutAnyEvent() {
        Booking b = pending(10L, USER);
        List<SlotStation> rows = heldBy(b);
        bookingExists(b, rows);

        BookingDto result = service.cancel(USER, 10L);

        assertThat(result.status()).isEqualTo("CANCELLED");
        assertThat(rows).allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(StationState.AVAILABLE));
        verify(outbox, never()).add(any(), any(), any());
        assertThat(count("seatflow.bookings.finished", "cancelled")).isEqualTo(1);
    }

    @Test
    void cancellingAConfirmedBookingEarlyEnoughReleasesItAndAsksForARefund() {
        Booking b = pending(10L, USER);
        List<SlotStation> rows = heldBy(b);
        rows.forEach(SlotStation::book);
        b.confirm("SF-AAAAAAAA", 77L, clock.instant());
        bookingExists(b, rows);

        BookingDto result = service.cancel(USER, 10L);

        assertThat(result.status()).isEqualTo("CANCELLED");
        assertThat(result.refundStatus()).isEqualTo("PENDING");
        assertThat(rows).allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(StationState.AVAILABLE));
        verify(eventFactory).cancelled(b, true);
        verify(outbox).add(eq(Topics.BOOKING_CANCELLED), eq(10L), any());
    }

    @Test
    void cancellingAConfirmedBookingTooCloseToTheStartIsRefused() {
        Booking b = pending(10L, USER);
        List<SlotStation> rows = heldBy(b);
        rows.forEach(SlotStation::book);
        b.confirm("SF-AAAAAAAA", 77L, clock.instant());
        bookingExists(b, rows);
        clock.advance(Duration.ofHours(4).plusMinutes(30));   // 30 minutes before the slot; cutoff is 2 hours

        assertThatThrownBy(() -> service.cancel(USER, 10L))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(e.getMessage()).contains("Too late");
                });
        assertThat(b.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        verify(outbox, never()).add(any(), any(), any());
        assertThat(count("seatflow.bookings.finished", "cancelled")).isZero();
    }

    @Test
    void cancellingTwiceChangesNothing() {
        Booking b = pending(10L, USER);
        b.cancel("CUSTOMER", clock.instant());
        bookingExists(b, List.of());

        BookingDto result = service.cancel(USER, 10L);

        assertThat(result.status()).isEqualTo("CANCELLED");
        verify(outbox, never()).add(any(), any(), any());
    }

    @Test
    void anAdminCanAskAgainForAFailedRefund() {
        Booking b = pending(10L, USER);
        b.confirm("SF-AAAAAAAA", 77L, clock.instant());
        b.cancel("CUSTOMER", clock.instant());
        b.markRefund(RefundStatus.REFUND_FAILED, clock.instant());
        bookingExists(b, List.of());

        BookingDto result = service.retryRefund(10L);

        assertThat(result.refundStatus()).isEqualTo("PENDING");
        verify(outbox).add(eq(Topics.BOOKING_CANCELLED), eq(10L), any());
    }

    @Test
    void retryingARefundThatDidNotFailIsRefused() {
        Booking b = pending(10L, USER);
        bookingExists(b, List.of());

        assertThatThrownBy(() -> service.retryRefund(10L)).isInstanceOf(ApiException.class);
        verify(outbox, never()).add(any(), any(), any());
    }

    // ---------------------------------------------------------------- expiry

    @Test
    void theExpiryJobReleasesStationsAndMarksTheBookingExpired() {
        Booking b = pending(10L, USER);
        List<SlotStation> rows = heldBy(b);
        bookingExists(b, rows);
        clock.advance(Duration.ofMinutes(11));
        when(bookings.findDueForExpiry(any(), any(Pageable.class))).thenReturn(List.of(10L));

        int expired = service.expireDueHolds();

        assertThat(expired).isEqualTo(1);
        assertThat(b.getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(rows).allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(StationState.AVAILABLE));
        assertThat(count("seatflow.bookings.finished", "expired")).isEqualTo(1);
    }

    @Test
    void theExpiryJobAlsoExpiresABookingWhosePaymentAnswerNeverCame() {
        Booking b = pending(10L, USER);
        List<SlotStation> rows = heldBy(b);
        bookingExists(b, rows);
        // Now PAYMENT_PROCESSING. Paying only ever stretches the hold, so it still ends 10 minutes after
        // it was made; let that pass with no payment answer.
        service.pay(USER, 10L, CARD, "key-1");
        clock.advance(Duration.ofMinutes(11));
        when(bookings.findDueForExpiry(any(), any(Pageable.class))).thenReturn(List.of(10L));

        service.expireDueHolds();

        assertThat(b.getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(rows).allSatisfy(r -> assertThat(r.getStatus()).isEqualTo(StationState.AVAILABLE));
    }

    @Test
    void theExpiryJobSkipsABookingThatWasPaidInTheMeantime() {
        Booking b = pending(10L, USER);
        b.confirm("SF-AAAAAAAA", 77L, clock.instant());
        bookingExists(b, List.of());
        clock.advance(Duration.ofMinutes(11));
        when(bookings.findDueForExpiry(any(), any(Pageable.class))).thenReturn(List.of(10L));

        int expired = service.expireDueHolds();

        assertThat(expired).isZero();
        assertThat(b.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(count("seatflow.bookings.finished", "expired")).isZero();
    }
}
