package com.seatflow.payment.web;

import com.seatflow.payment.domain.Payment;
import java.math.BigDecimal;
import java.time.Instant;

public final class PaymentDtos {

    private PaymentDtos() {
    }

    /** What a user sees about their own payment. */
    public record MyPayment(Long id, Long bookingId, BigDecimal amount, String method, String status,
                            String reference, Instant createdAt) {
        public static MyPayment from(Payment p) {
            return new MyPayment(p.getId(), p.getBookingId(), p.getAmount(), p.getMethod(),
                    p.getStatus().name(), p.getProviderRef(), p.getCreatedAt());
        }
    }
}
