package com.seatflow.payment.service;

import com.seatflow.payment.config.PaymentProperties;
import com.seatflow.payment.domain.Payment;
import com.seatflow.payment.domain.PaymentStatus;
import com.seatflow.payment.domain.Refund;
import com.seatflow.payment.messaging.Events.PaymentRequested;
import com.seatflow.payment.repository.PaymentRepository;
import com.seatflow.payment.repository.RefundRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A mock payment provider. It answers instantly and, unless simulation is allowed, always succeeds.
 * The important parts are real: charges and refunds are idempotent. Both methods must run inside the
 * caller's transaction (PaymentEventHandler), so the money record and the outgoing event commit together.
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    /** What a refund attempt came to. Exactly one of refundId / failureReason is set. */
    public record RefundOutcome(Long paymentId, Long refundId, String failureReason) {
        public boolean succeeded() {
            return refundId != null;
        }
    }

    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final PaymentProperties properties;
    private final Clock clock;

    public PaymentService(PaymentRepository payments, RefundRepository refunds, PaymentProperties properties,
                          Clock clock) {
        this.payments = payments;
        this.refunds = refunds;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Charges once per idempotency key. The same request again returns the first payment instead of
     * charging twice, which makes a redelivered payment.requested event safe.
     */
    @Transactional
    public Payment charge(PaymentRequested request) {
        return payments.findByIdempotencyKey(request.idempotencyKey()).orElseGet(() -> {
            boolean fail = properties.allowSimulation() && "FAIL".equalsIgnoreCase(request.simulate());
            Payment saved = payments.save(new Payment(request.bookingId(), request.userId(), request.amount(),
                    request.method(), fail ? PaymentStatus.FAILED : PaymentStatus.SUCCEEDED,
                    fail ? "Payment declined by the provider" : null, request.idempotencyKey(),
                    "MOCK-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase(), Instant.now(clock)));
            log.info("payment {} for booking {} -> {}", saved.getId(), saved.getBookingId(), saved.getStatus());
            return saved;
        });
    }

    static final String TOO_LATE = "The payment could not be started before your hold ended. Nothing was charged.";

    /** True if the request carries a deadline and it has passed. Requests without one never expire. */
    public boolean isPastDeadline(PaymentRequested request) {
        return request.payBy() != null && !Instant.now(clock).isBefore(request.payBy());
    }

    /** True if a payment with this idempotency key exists already (whatever its outcome). */
    @Transactional(readOnly = true)
    public boolean alreadyCharged(String idempotencyKey) {
        return payments.findByIdempotencyKey(idempotencyKey).isPresent();
    }

    /**
     * Refunds the full amount, once. Asking again returns the refund that already exists. A refund that
     * cannot be done is reported in the outcome (not thrown) so the caller can announce the failure.
     */
    @Transactional
    public RefundOutcome refund(Long bookingId, Long paymentId, String reason) {
        Payment payment = payments.findByIdForUpdate(paymentId).orElse(null);
        if (payment == null || !payment.getBookingId().equals(bookingId)) {
            return new RefundOutcome(paymentId, null, "Payment not found for this booking");
        }
        if (payment.getStatus() == PaymentStatus.REFUNDED) {
            return refunds.findByPaymentId(paymentId)
                    .map(done -> new RefundOutcome(paymentId, done.getId(), null))
                    .orElseGet(() -> new RefundOutcome(paymentId, null, "Payment is refunded but has no refund record"));
        }
        if (payment.getStatus() != PaymentStatus.SUCCEEDED) {
            return new RefundOutcome(paymentId, null, "Only a successful payment can be refunded");
        }
        Instant now = Instant.now(clock);
        Refund refund = refunds.save(new Refund(paymentId, payment.getAmount(),
                reason == null || reason.isBlank() ? "UNSPECIFIED" : reason, now));
        payment.markRefunded(now);
        log.info("refunded payment {} ({})", paymentId, refund.getReason());
        return new RefundOutcome(paymentId, refund.getId(), null);
    }

    @Transactional(readOnly = true)
    public List<Payment> findMine(Long userId) {
        return payments.findByUserIdOrderByIdDesc(userId);
    }
}
