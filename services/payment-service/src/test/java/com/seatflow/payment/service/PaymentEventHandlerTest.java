package com.seatflow.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seatflow.payment.metrics.PaymentMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import com.seatflow.payment.domain.Payment;
import com.seatflow.payment.domain.PaymentStatus;
import com.seatflow.payment.messaging.EventDeduplicator;
import com.seatflow.payment.messaging.Events.BookingCancelled;
import com.seatflow.payment.messaging.Events.PaymentFailed;
import com.seatflow.payment.messaging.Events.PaymentRefundFailed;
import com.seatflow.payment.messaging.Events.PaymentRefunded;
import com.seatflow.payment.messaging.Events.PaymentRequested;
import com.seatflow.payment.messaging.Events.PaymentSucceeded;
import com.seatflow.payment.messaging.OutboxService;
import com.seatflow.payment.messaging.Topics;
import com.seatflow.payment.service.PaymentService.RefundOutcome;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class PaymentEventHandlerTest {

    private EventDeduplicator dedupe;
    private PaymentService payments;
    private OutboxService outbox;
    private PaymentEventHandler handler;

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    private double payments(String outcome) {
        return meters.get("seatflow.payments").tag("outcome", outcome).counter().count();
    }

    @BeforeEach
    void setUp() {
        dedupe = mock(EventDeduplicator.class);
        payments = mock(PaymentService.class);
        outbox = mock(OutboxService.class);
        handler = new PaymentEventHandler(dedupe, payments, outbox, new PaymentMetrics(meters));
        when(dedupe.firstTime(any(), any())).thenReturn(true);
    }

    private static PaymentRequested requested() {
        return new PaymentRequested(5L, 7L, new BigDecimal("250.00"), "UPI", null, "booking-5:k");
    }

    private static Payment payment(PaymentStatus status, String failure) {
        Payment p = new Payment(5L, 7L, new BigDecimal("250.00"), "UPI", status, failure, "k", "MOCK-1", Instant.now());
        ReflectionTestUtils.setField(p, "id", 11L);
        return p;
    }

    private static BookingCancelled cancelled(boolean refundNeeded, Long paymentId) {
        return new BookingCancelled(5L, 7L, "a@b.c", "CANCELLED_BY_USER", paymentId, refundNeeded, "Zone", "Game", "2030-01-01T10:00:00Z");
    }

    @Test
    void aSuccessfulChargeAnnouncesPaymentSucceeded() {
        when(payments.charge(any())).thenReturn(payment(PaymentStatus.SUCCEEDED, null));

        handler.onPaymentRequested("e1", requested());

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(outbox).add(eq(Topics.PAYMENT_SUCCEEDED), eq(5L), payload.capture());
        assertThat(payload.getValue()).isEqualTo(new PaymentSucceeded(5L, 11L, new BigDecimal("250.00")));
        assertThat(payments("succeeded")).isEqualTo(1);
    }

    @Test
    void aDeclinedChargeAnnouncesPaymentFailed() {
        when(payments.charge(any())).thenReturn(payment(PaymentStatus.FAILED, "declined"));

        handler.onPaymentRequested("e1", requested());

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(outbox).add(eq(Topics.PAYMENT_FAILED), eq(5L), payload.capture());
        assertThat(payload.getValue()).isEqualTo(new PaymentFailed(5L, 11L, "declined"));
        assertThat(payments("failed")).isEqualTo(1);
        assertThat(payments("succeeded")).isZero();
    }

    @Test
    void aRetryWithANewEventIdButTheSameKeyIsNotChargedOrAnnouncedAgain() {
        when(payments.alreadyCharged("booking-5:k")).thenReturn(true);

        handler.onPaymentRequested("e2", requested());

        verify(payments, never()).charge(any());
        verifyNoInteractions(outbox);
        assertThat(payments("succeeded") + payments("failed") + payments("too_late")).isZero();
    }

    @Test
    void aRequestPickedUpAfterItsDeadlineIsAnsweredFailedAndNothingIsCharged() {
        when(payments.isPastDeadline(any())).thenReturn(true);

        handler.onPaymentRequested("e1", requested());

        verify(payments, never()).charge(any());
        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(outbox).add(eq(Topics.PAYMENT_FAILED), eq(5L), payload.capture());
        assertThat(payload.getValue()).isEqualTo(new PaymentFailed(5L, null, PaymentService.TOO_LATE));
        assertThat(payments("too_late")).isEqualTo(1);
        assertThat(payments("failed")).isZero();
    }

    @Test
    void anEventSeenBeforeDoesNothing() {
        when(dedupe.firstTime("e1", Topics.PAYMENT_REQUESTED)).thenReturn(false);

        handler.onPaymentRequested("e1", requested());

        verifyNoInteractions(payments, outbox);
        assertThat(payments("succeeded") + payments("failed") + payments("too_late")).isZero();
    }

    @Test
    void aCancellationThatTookNoMoneyIsIgnored() {
        handler.onBookingCancelled("e2", cancelled(false, null));
        handler.onBookingCancelled("e3", cancelled(true, null));   // nothing to refund without a payment id

        verify(payments, never()).refund(any(), any(), any());
        verifyNoInteractions(outbox);
    }

    @Test
    void aCancellationWithMoneyTakenRefundsAndAnnouncesIt() {
        when(payments.refund(5L, 11L, "CANCELLED_BY_USER")).thenReturn(new RefundOutcome(11L, 3L, null));

        handler.onBookingCancelled("e2", cancelled(true, 11L));

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(outbox).add(eq(Topics.PAYMENT_REFUNDED), eq(5L), payload.capture());
        assertThat(payload.getValue()).isEqualTo(new PaymentRefunded(5L, 11L, 3L));
    }

    @Test
    void aRefundThatCannotBeDoneAnnouncesTheFailure() {
        when(payments.refund(5L, 11L, "CANCELLED_BY_USER")).thenReturn(new RefundOutcome(11L, null, "nope"));

        handler.onBookingCancelled("e2", cancelled(true, 11L));

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(outbox).add(eq(Topics.PAYMENT_REFUND_FAILED), eq(5L), payload.capture());
        assertThat(payload.getValue()).isEqualTo(new PaymentRefundFailed(5L, 11L, "nope"));
    }

    @Test
    void aCancellationSeenBeforeDoesNotRefundAgain() {
        when(dedupe.firstTime("e2", Topics.BOOKING_CANCELLED)).thenReturn(false);

        handler.onBookingCancelled("e2", cancelled(true, 11L));

        verifyNoInteractions(payments, outbox);
    }
}
