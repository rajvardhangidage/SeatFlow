package com.seatflow.booking.service;

import com.seatflow.booking.config.BookingProperties;
import com.seatflow.booking.domain.Booking;
import com.seatflow.booking.domain.BookingSlot;
import com.seatflow.booking.domain.BookingStation;
import com.seatflow.booking.domain.BookingStatus;
import com.seatflow.booking.domain.RefundStatus;
import com.seatflow.booking.domain.SlotStation;
import com.seatflow.booking.messaging.Events;
import com.seatflow.booking.messaging.OutboxService;
import com.seatflow.booking.metrics.BookingMetrics;
import com.seatflow.booking.messaging.Topics;
import com.seatflow.booking.repository.BookingRepository;
import com.seatflow.booking.repository.BookingSlotRepository;
import com.seatflow.booking.repository.BookingStationRepository;
import com.seatflow.booking.repository.SlotStationRepository;
import com.seatflow.booking.web.ApiException;
import com.seatflow.booking.web.BookingDtos.BookingDto;
import com.seatflow.booking.web.BookingDtos.HoldRequest;
import com.seatflow.booking.web.BookingDtos.PageDto;
import com.seatflow.booking.web.BookingDtos.PayRequest;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The booking rules. Every method that changes seats follows the same recipe:
 * lock the booking row first, then the station rows (in station id order), change them, commit.
 * Other services are told about changes with events saved in the same transaction (the outbox);
 * no remote call ever happens inside a database transaction.
 */
@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);
    private static final int LOCK_RETRIES = 3;

    private final BookingRepository bookings;
    private final BookingSlotRepository bookingSlots;
    private final BookingStationRepository bookingStations;
    private final SlotStationRepository slotStations;
    private final SlotInventoryService inventory;
    private final OutboxService outbox;
    private final BookingEventFactory eventFactory;
    private final BookingMapper mapper;
    private final BookingProperties props;
    private final Clock clock;
    private final TransactionTemplate tx;

    private final BookingMetrics metrics;

    public BookingService(BookingRepository bookings, BookingSlotRepository bookingSlots,
                          BookingStationRepository bookingStations, SlotStationRepository slotStations,
                          SlotInventoryService inventory, OutboxService outbox, BookingEventFactory eventFactory,
                          BookingMapper mapper, BookingProperties props, Clock clock,
                          PlatformTransactionManager txManager, BookingMetrics metrics) {
        this.metrics = metrics;
        this.bookings = bookings;
        this.bookingSlots = bookingSlots;
        this.bookingStations = bookingStations;
        this.slotStations = slotStations;
        this.inventory = inventory;
        this.outbox = outbox;
        this.eventFactory = eventFactory;
        this.mapper = mapper;
        this.props = props;
        this.clock = clock;
        this.tx = new TransactionTemplate(txManager);
    }

    // ------------------------------------------------------------------ hold

    /**
     * Holds the chosen stations for the hold period and creates a PENDING_PAYMENT booking.
     * The stations are locked with SELECT ... FOR UPDATE, so if 50 people ask for the same one at
     * the same moment, exactly one of them gets it and the other 49 get a 409.
     */
    public BookingDto createHold(Long userId, HoldRequest request) {
        return createHold(userId, null, request);
    }

    /** The email comes from the login token (never from the request body) and is kept for notifications. */
    public BookingDto createHold(Long userId, String email, HoldRequest request) {
        TreeSet<Long> wanted = new TreeSet<>(request.stationIds());
        if (wanted.size() != request.stationIds().size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Each station can only be picked once");
        }
        if (wanted.size() > props.maxStationsPerHold()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "You can hold at most " + props.maxStationsPerHold() + " stations at once");
        }
        BookingSlot slot = inventory.ensureLoaded(request.slotId());
        if (!slot.getStartTime().isAfter(clock.instant())) {
            throw new ApiException(HttpStatus.CONFLICT, "This slot has already started");
        }
        try {
            BookingDto held = withLockRetry(() -> tx.execute(status -> holdInTransaction(userId, email, slot, wanted)));
            metrics.holdCreated();   // after the commit: tx.execute has returned
            return held;
        } catch (DataIntegrityViolationException e) {
            if (mentions(e, "uq_bookings_active_hold")) {
                throw new ApiException(HttpStatus.CONFLICT,
                        "You already have an active hold for this slot. Pay for it or cancel it first.");
            }
            throw e;
        }
    }

    private BookingDto holdInTransaction(Long userId, String email, BookingSlot slot, TreeSet<Long> wanted) {
        Instant now = clock.instant();

        // 1. Clear the user's own stale holds for this slot. Booking rows are always locked
        //    before station rows, here and everywhere else, so two requests cannot deadlock.
        for (Booking stale : bookings.lockStaleHolds(userId, slot.getSlotId(), now)) {
            expireLocked(stale, now);
        }

        // 2. Lock the wanted stations, in station id order.
        List<SlotStation> rows = slotStations.lockStations(slot.getSlotId(), wanted);
        if (rows.size() != wanted.size()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "One of those stations is not part of this slot");
        }
        List<String> taken = rows.stream().filter(r -> !r.isTakeableAt(now)).map(SlotStation::getLabel).toList();
        if (!taken.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Just taken by someone else: " + String.join(", ", taken) + ". Please pick other stations.");
        }

        // 3. Create the booking and take the stations.
        BigDecimal total = rows.stream().map(SlotStation::getPrice).reduce(BigDecimal.ZERO, BigDecimal::add);
        Instant expiresAt = now.plus(Duration.ofMinutes(props.holdMinutes()));
        Booking newBooking = new Booking(userId, slot.getSlotId(), total, expiresAt, now);
        newBooking.setContactEmail(email);
        Booking booking = bookings.saveAndFlush(newBooking);
        List<BookingStation> contents = new ArrayList<>();
        for (SlotStation row : rows) {
            row.hold(booking.getId(), expiresAt);
            contents.add(new BookingStation(booking.getId(), row.getStationId(), row.getLabel(),
                    row.getTier(), row.getPrice()));
        }
        bookingStations.saveAll(contents);
        return mapper.toDto(booking);
    }

    // ------------------------------------------------------------------- pay

    /**
     * Starts the payment. Nothing is charged here: the request is saved as an event
     * (payment.requested) in the same transaction that moves the booking to PAYMENT_PROCESSING, and
     * payment-service picks it up through Kafka. The answer comes back as payment.succeeded or
     * payment.failed and is handled by PaymentEventHandler. The caller polls the booking.
     */
    public BookingDto pay(Long userId, Long bookingId, PayRequest request, String idempotencyKey) {
        Booking snapshot = findOwned(userId, bookingId);
        if (snapshot.getStatus() == BookingStatus.CONFIRMED || snapshot.getStatus() == BookingStatus.PAYMENT_PROCESSING) {
            return mapper.toDto(snapshot);   // pressing Pay twice is harmless: same answer, no second charge
        }
        if (snapshot.getStatus() != BookingStatus.PENDING_PAYMENT) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "This booking is " + snapshot.getStatus().name().toLowerCase().replace('_', ' ') + " and cannot be paid");
        }
        if (!snapshot.getHoldExpiresAt().isAfter(clock.instant())) {
            expireNow(bookingId);
            throw new ApiException(HttpStatus.CONFLICT, "Your hold has expired. Please pick your stations again.");
        }
        // One key per booking and attempt: payment-service charges at most once per key.
        String chargeKey = "booking-" + bookingId + ":" + (idempotencyKey == null ? UUID.randomUUID() : idempotencyKey);

        return tx.execute(status -> {
            Booking b = bookings.findByIdForUpdate(bookingId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Booking not found"));
            Instant now = clock.instant();
            if (b.getStatus() == BookingStatus.CONFIRMED || b.getStatus() == BookingStatus.PAYMENT_PROCESSING) {
                return mapper.toDto(b);
            }
            if (b.getStatus() != BookingStatus.PENDING_PAYMENT || !b.getHoldExpiresAt().isAfter(now)) {
                throw new ApiException(HttpStatus.CONFLICT, "Your hold has expired. Please pick your stations again.");
            }
            List<SlotStation> owned = slotStations.lockByBooking(bookingId);
            if (owned.size() != bookingStations.findByBookingId(bookingId).size()) {
                throw new ApiException(HttpStatus.CONFLICT, "Your hold was lost. Please pick your stations again.");
            }
            // Give the payment answer time to arrive: stretch the hold on the booking and its stations.
            Instant waitUntil = now.plusSeconds(props.paymentProcessingSeconds());
            Instant newExpiry = waitUntil.isAfter(b.getHoldExpiresAt()) ? waitUntil : b.getHoldExpiresAt();
            owned.forEach(r -> r.hold(bookingId, newExpiry));
            b.startPayment(newExpiry, now);
            Instant payBy = newExpiry.minusSeconds(props.paymentDeadlineMarginSeconds());
            outbox.add(Topics.PAYMENT_REQUESTED, bookingId, new Events.PaymentRequested(bookingId, userId,
                    b.getTotalAmount(), request.method(), request.simulate(), chargeKey, payBy));
            return mapper.toDto(b);
        });
    }

    // ---------------------------------------------------------------- cancel

    /**
     * Cancels a booking that is waiting for payment (releases the hold early) or a confirmed one
     * (releases the stations and asks payment-service for a refund through an event).
     */
    public BookingDto cancel(Long userId, Long bookingId) {
        findOwned(userId, bookingId);
        return tx.execute(status -> {
            Booking b = bookings.findByIdForUpdate(bookingId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Booking not found"));
            Instant now = clock.instant();
            if (b.getStatus() == BookingStatus.CANCELLED || b.getStatus() == BookingStatus.EXPIRED) {
                return mapper.toDto(b);   // already over: cancelling again changes nothing
            }
            boolean refund = false;
            if (b.getStatus() == BookingStatus.CONFIRMED) {
                BookingSlot slot = bookingSlots.findById(b.getSlotId()).orElseThrow();
                Instant cutoff = slot.getStartTime().minus(Duration.ofHours(props.cancellationCutoffHours()));
                if (!now.isBefore(cutoff)) {
                    throw new ApiException(HttpStatus.CONFLICT, "Too late to cancel: bookings can be cancelled up to "
                            + props.cancellationCutoffHours() + " hours before the slot starts");
                }
                refund = b.getPaymentId() != null;
            }
            b.cancel("CUSTOMER", now);
            metrics.finished(BookingMetrics.Outcome.CANCELLED);
            slotStations.lockByBooking(bookingId).forEach(SlotStation::release);
            if (refund) {
                b.markRefund(RefundStatus.PENDING, now);
                outbox.add(Topics.BOOKING_CANCELLED, bookingId, eventFactory.cancelled(b, true));
            }
            return mapper.toDto(b);
        });
    }

    // ---------------------------------------------------------------- expiry

    /** Expires every booking whose hold has run out. Called by the scheduled job. */
    public int expireDueHolds() {
        List<Long> due = bookings.findDueForExpiry(clock.instant(), PageRequest.of(0, props.expiry().batchSize()));
        int expired = 0;
        for (Long id : due) {
            try {
                if (expireNow(id)) {
                    expired++;
                }
            } catch (RuntimeException e) {
                log.error("Could not expire booking {}; will retry on the next run", id, e);
            }
        }
        return expired;
    }

    /**
     * Expires one booking if it is still waiting for payment and its hold is over. If a payment
     * result arrives later, PaymentEventHandler sees the booking is expired and asks for a refund.
     */
    boolean expireNow(Long bookingId) {
        return Boolean.TRUE.equals(tx.execute(status -> {
            Booking b = bookings.findByIdForUpdate(bookingId).orElse(null);
            Instant now = clock.instant();
            if (b == null || !b.isOpen() || b.getHoldExpiresAt().isAfter(now)) {
                return false;
            }
            expireLocked(b, now);
            return true;
        }));
    }

    /** Marks a (locked) booking expired and frees the stations it still owns. */
    private void expireLocked(Booking booking, Instant now) {
        booking.expire(now);
        metrics.finished(BookingMetrics.Outcome.EXPIRED);
        slotStations.lockByBooking(booking.getId()).forEach(SlotStation::release);
    }

    // ---------------------------------------------------------------- refunds

    /** Admin tool for a refund that failed earlier: asks for the refund again. */
    public BookingDto retryRefund(Long bookingId) {
        return tx.execute(status -> {
            Booking b = bookings.findByIdForUpdate(bookingId)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Booking not found"));
            if (b.getRefundStatus() != RefundStatus.REFUND_FAILED || b.getPaymentId() == null) {
                throw new ApiException(HttpStatus.CONFLICT, "This booking has no failed refund to retry");
            }
            b.markRefund(RefundStatus.PENDING, clock.instant());
            outbox.add(Topics.BOOKING_CANCELLED, bookingId, eventFactory.cancelled(b, true));
            return mapper.toDto(b);
        });
    }

    // ---------------------------------------------------------------- queries

    public List<BookingDto> listMine(Long userId) {
        return mapper.toDtos(bookings.findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(0, 100)));
    }

    public BookingDto getMine(Long userId, Long bookingId) {
        return mapper.toDto(findOwned(userId, bookingId));
    }

    public PageDto<BookingDto> listAll(BookingStatus status, int page, int size) {
        PageRequest paging = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100),
                Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<Booking> found = status == null ? bookings.findAll(paging) : bookings.findByStatus(status, paging);
        return new PageDto<>(mapper.toDtos(found.getContent()), found.getTotalElements(),
                found.getNumber(), found.getSize());
    }

    // ---------------------------------------------------------------- helpers

    private Booking findOwned(Long userId, Long bookingId) {
        // 404 (not 403) for someone else's booking, so ids cannot be probed.
        return bookings.findByIdAndUserId(bookingId, userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Booking not found"));
    }

    /** Re-runs a transaction that lost a lock race or deadlocked; the database already rolled it back. */
    private <T> T withLockRetry(Supplier<T> action) {
        for (int attempt = 1; ; attempt++) {
            try {
                return action.get();
            } catch (PessimisticLockingFailureException e) {
                if (attempt >= LOCK_RETRIES) {
                    throw new ApiException(HttpStatus.CONFLICT, "The system is busy. Please try again.");
                }
                log.info("Lock conflict, retrying ({}/{})", attempt, LOCK_RETRIES);
            }
        }
    }

    private static boolean mentions(Throwable e, String text) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t.getMessage() != null && t.getMessage().contains(text)) {
                return true;
            }
        }
        return false;
    }
}
