package com.seatflow.booking.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A customer's booking. Starts PENDING_PAYMENT with a hold; ends CONFIRMED, CANCELLED or EXPIRED. */
@Entity
@Table(name = "bookings")
public class Booking {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "slot_id", nullable = false)
    private Long slotId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false)
    private BookingStatus status;

    @Column(name = "total_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "hold_expires_at", nullable = false)
    private Instant holdExpiresAt;

    @Column(name = "ticket_code")
    private String ticketCode;

    @Column(name = "payment_id")
    private Long paymentId;

    @Column(name = "payment_attempts", nullable = false)
    private int paymentAttempts;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "refund_status", nullable = false)
    private RefundStatus refundStatus;

    @Column(name = "cancel_reason")
    private String cancelReason;

    @Column(name = "active_hold_key")
    private String activeHoldKey;

    @Column(name = "contact_email")
    private String contactEmail;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Booking() {
        // for JPA
    }

    public Booking(Long userId, Long slotId, BigDecimal totalAmount, Instant holdExpiresAt, Instant now) {
        this.userId = userId;
        this.slotId = slotId;
        this.totalAmount = totalAmount;
        this.holdExpiresAt = holdExpiresAt;
        this.status = BookingStatus.PENDING_PAYMENT;
        this.refundStatus = RefundStatus.NONE;
        this.paymentAttempts = 0;
        // The unique key on this value allows one active hold per user per slot.
        this.activeHoldKey = userId + ":" + slotId;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** Still waiting for payment: either the customer has not paid yet, or the answer has not come back. */
    public boolean isOpen() {
        return status == BookingStatus.PENDING_PAYMENT || status == BookingStatus.PAYMENT_PROCESSING;
    }

    public boolean isHoldActiveAt(Instant now) {
        return isOpen() && holdExpiresAt.isAfter(now);
    }

    /** Pay was pressed. The hold is stretched so a slow payment answer does not lose the stations. */
    public void startPayment(Instant newHoldExpiresAt, Instant now) {
        if (status != BookingStatus.PENDING_PAYMENT) {
            throw new IllegalStateException("Booking is " + status + ", not PENDING_PAYMENT");
        }
        this.status = BookingStatus.PAYMENT_PROCESSING;
        this.holdExpiresAt = newHoldExpiresAt;
        this.paymentAttempts++;
        this.updatedAt = now;
    }

    public void confirm(String ticketCode, Long paymentId, Instant now) {
        requireOpen();
        this.status = BookingStatus.CONFIRMED;
        this.ticketCode = ticketCode;
        this.paymentId = paymentId;
        this.activeHoldKey = null;
        this.updatedAt = now;
    }

    /** Cancelled by the customer, or because payment failed. Works for pending and confirmed bookings. */
    public void cancel(String reason, Instant now) {
        if (!isOpen() && status != BookingStatus.CONFIRMED) {
            throw new IllegalStateException("Cannot cancel a booking that is " + status);
        }
        this.status = BookingStatus.CANCELLED;
        this.cancelReason = reason;
        this.activeHoldKey = null;
        this.updatedAt = now;
    }

    public void expire(Instant now) {
        requireOpen();
        this.status = BookingStatus.EXPIRED;
        this.cancelReason = "HOLD_EXPIRED";
        this.activeHoldKey = null;
        this.updatedAt = now;
    }

    public void attachPayment(Long paymentId, Instant now) {
        this.paymentId = paymentId;
        this.updatedAt = now;
    }

    public void markRefund(RefundStatus refundStatus, Instant now) {
        this.refundStatus = refundStatus;
        this.updatedAt = now;
    }

    private void requireOpen() {
        if (!isOpen()) {
            throw new IllegalStateException("Booking is " + status + ", not waiting for payment");
        }
    }

    public void setContactEmail(String contactEmail) {
        this.contactEmail = contactEmail;
    }

    public String getContactEmail() {
        return contactEmail;
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public Long getSlotId() {
        return slotId;
    }

    public BookingStatus getStatus() {
        return status;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public Instant getHoldExpiresAt() {
        return holdExpiresAt;
    }

    public String getTicketCode() {
        return ticketCode;
    }

    public Long getPaymentId() {
        return paymentId;
    }

    public int getPaymentAttempts() {
        return paymentAttempts;
    }

    public RefundStatus getRefundStatus() {
        return refundStatus;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
