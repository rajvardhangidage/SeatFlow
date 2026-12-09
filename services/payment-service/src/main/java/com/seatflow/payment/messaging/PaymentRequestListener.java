package com.seatflow.payment.messaging;

import com.seatflow.payment.service.PaymentEventHandler;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Receives booking-service's events from Kafka. A throwing method is retried, then dead-lettered (see KafkaConfig). */
@Component
public class PaymentRequestListener {

    private final PaymentEventHandler handler;

    public PaymentRequestListener(PaymentEventHandler handler) {
        this.handler = handler;
    }

    @KafkaListener(id = "payment-requested", idIsGroup = false, groupId = "payment-service", topics = Topics.PAYMENT_REQUESTED)
    void paymentRequested(ConsumerRecord<String, String> record) {
        handler.onPaymentRequested(EventHeaders.eventId(record), Json.read(record.value(), Events.PaymentRequested.class));
    }

    @KafkaListener(id = "payment-booking-cancelled", idIsGroup = false, groupId = "payment-service", topics = Topics.BOOKING_CANCELLED)
    void bookingCancelled(ConsumerRecord<String, String> record) {
        handler.onBookingCancelled(EventHeaders.eventId(record), Json.read(record.value(), Events.BookingCancelled.class));
    }
}
