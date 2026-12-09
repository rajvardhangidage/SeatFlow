package com.seatflow.booking.messaging;

import com.seatflow.booking.service.PaymentEventHandler;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Receives payment-service's answers from Kafka. If a method throws, Kafka retries a few times and
 * then moves the message to the dead-letter topic (see KafkaConfig).
 */
@Component
public class PaymentEventListener {

    private final PaymentEventHandler handler;

    public PaymentEventListener(PaymentEventHandler handler) {
        this.handler = handler;
    }

    @KafkaListener(id = "booking-payment-succeeded", idIsGroup = false, groupId = "booking-service", topics = Topics.PAYMENT_SUCCEEDED)
    void paymentSucceeded(ConsumerRecord<String, String> record) {
        handler.onPaymentSucceeded(EventHeaders.eventId(record), Json.read(record.value(), Events.PaymentSucceeded.class));
    }

    @KafkaListener(id = "booking-payment-failed", idIsGroup = false, groupId = "booking-service", topics = Topics.PAYMENT_FAILED)
    void paymentFailed(ConsumerRecord<String, String> record) {
        handler.onPaymentFailed(EventHeaders.eventId(record), Json.read(record.value(), Events.PaymentFailed.class));
    }

    @KafkaListener(id = "booking-payment-refunded", idIsGroup = false, groupId = "booking-service", topics = Topics.PAYMENT_REFUNDED)
    void paymentRefunded(ConsumerRecord<String, String> record) {
        handler.onRefunded(EventHeaders.eventId(record), Json.read(record.value(), Events.PaymentRefunded.class));
    }

    @KafkaListener(id = "booking-payment-refund-failed", idIsGroup = false, groupId = "booking-service", topics = Topics.PAYMENT_REFUND_FAILED)
    void paymentRefundFailed(ConsumerRecord<String, String> record) {
        handler.onRefundFailed(EventHeaders.eventId(record), Json.read(record.value(), Events.PaymentRefundFailed.class));
    }
}
