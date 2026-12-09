package com.seatflow.payment.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.seatflow.payment.config.PaymentProperties;
import com.seatflow.payment.domain.Payment;
import com.seatflow.payment.domain.PaymentStatus;
import com.seatflow.payment.domain.Refund;
import com.seatflow.payment.messaging.Events.PaymentRequested;
import com.seatflow.payment.repository.PaymentRepository;
import com.seatflow.payment.repository.RefundRepository;
import com.seatflow.payment.service.PaymentService.RefundOutcome;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PaymentServiceTest {

    private static final Instant NOW = Instant.parse("2030-01-01T10:00:00Z");

    @Mock
    private PaymentRepository payments;
    @Mock
    private RefundRepository refunds;

    private PaymentService service(boolean allowSimulation) {
        return new PaymentService(payments, refunds, new PaymentProperties(allowSimulation), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static PaymentRequested request(String simulate) {
        return new PaymentRequested(5L, 7L, new BigDecimal("250.00"), "UPI", simulate, "booking-5:k1");
    }

    private static Payment payment(long bookingId, PaymentStatus status) {
        return new Payment(bookingId, 7L, new BigDecimal("250.00"), "UPI", status, null, "k", "MOCK-1", NOW);
    }

    @BeforeEach
    void setUp() {
        when(payments.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));
        // The database assigns the id on insert; do the same here.
        when(refunds.save(any(Refund.class))).thenAnswer(i -> {
            Refund r = i.getArgument(0);
            org.springframework.test.util.ReflectionTestUtils.setField(r, "id", 1L);
            return r;
        });
    }

    @Test
    void aNewKeyCreatesASuccessfulPayment() {
        when(payments.findByIdempotencyKey("booking-5:k1")).thenReturn(Optional.empty());

        Payment p = service(false).charge(request(null));

        assertThat(p.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
        assertThat(p.getAmount()).isEqualByComparingTo("250.00");
        assertThat(p.getProviderRef()).startsWith("MOCK-");
    }

    @Test
    void theSameKeyAgainReturnsTheFirstPaymentAndChargesNothing() {
        Payment first = payment(5, PaymentStatus.SUCCEEDED);
        when(payments.findByIdempotencyKey("booking-5:k1")).thenReturn(Optional.of(first));

        Payment again = service(false).charge(request(null));

        assertThat(again).isSameAs(first);
        verify(payments, never()).save(any(Payment.class));
    }

    @Test
    void simulationFailsOnlyWhenItIsSwitchedOn() {
        when(payments.findByIdempotencyKey(any())).thenReturn(Optional.empty());

        assertThat(service(true).charge(request("FAIL")).getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(service(false).charge(request("FAIL")).getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
    }

    @Test
    void aRequestIsPastItsDeadlineFromTheMomentOfThePayByTime() {
        PaymentService service = service(false);
        PaymentRequested base = request(null);
        java.util.function.Function<Instant, PaymentRequested> withPayBy = payBy -> new PaymentRequested(
                base.bookingId(), base.userId(), base.amount(), base.method(), base.simulate(), base.idempotencyKey(), payBy);

        assertThat(service.isPastDeadline(withPayBy.apply(NOW.plusSeconds(1)))).isFalse();
        assertThat(service.isPastDeadline(withPayBy.apply(NOW))).isTrue();
        assertThat(service.isPastDeadline(withPayBy.apply(NOW.minusSeconds(60)))).isTrue();
        assertThat(service.isPastDeadline(base)).as("an event from before payBy existed never expires").isFalse();
    }

    @Test
    void refundingASuccessfulPaymentRecordsOneRefundAndMarksItRefunded() {
        Payment p = payment(5, PaymentStatus.SUCCEEDED);
        when(payments.findByIdForUpdate(9L)).thenReturn(Optional.of(p));

        RefundOutcome outcome = service(false).refund(5L, 9L, "CANCELLED_BY_USER");

        assertThat(outcome.succeeded()).isTrue();
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        verify(refunds).save(any(Refund.class));
    }

    @Test
    void refundingTwiceReturnsTheExistingRefundAndPaysNothingBack() {
        Payment p = payment(5, PaymentStatus.REFUNDED);
        when(payments.findByIdForUpdate(9L)).thenReturn(Optional.of(p));
        Refund existing = new Refund(9L, new BigDecimal("250.00"), "X", NOW);
        org.springframework.test.util.ReflectionTestUtils.setField(existing, "id", 77L);
        when(refunds.findByPaymentId(9L)).thenReturn(Optional.of(existing));

        RefundOutcome outcome = service(false).refund(5L, 9L, "again");

        assertThat(outcome.refundId()).isEqualTo(77L);
        verify(refunds, never()).save(any(Refund.class));
    }

    @Test
    void aFailedPaymentCannotBeRefunded() {
        when(payments.findByIdForUpdate(9L)).thenReturn(Optional.of(payment(5, PaymentStatus.FAILED)));

        RefundOutcome outcome = service(false).refund(5L, 9L, "x");

        assertThat(outcome.succeeded()).isFalse();
        assertThat(outcome.failureReason()).contains("successful");
    }

    @Test
    void aPaymentOfAnotherBookingIsNeverRefunded() {
        Payment p = payment(6, PaymentStatus.SUCCEEDED);
        when(payments.findByIdForUpdate(9L)).thenReturn(Optional.of(p));

        RefundOutcome outcome = service(false).refund(5L, 9L, "x");

        assertThat(outcome.succeeded()).isFalse();
        assertThat(p.getStatus()).isEqualTo(PaymentStatus.SUCCEEDED);
    }

    @Test
    void anUnknownPaymentIsReportedNotThrown() {
        when(payments.findByIdForUpdate(9L)).thenReturn(Optional.empty());

        assertThat(service(false).refund(5L, 9L, "x").succeeded()).isFalse();
    }
}
