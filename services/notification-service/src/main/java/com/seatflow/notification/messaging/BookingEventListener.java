package com.seatflow.notification.messaging;

import com.seatflow.notification.service.NotificationService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Listens to booking-service's announcements. A throwing method is retried, then dead-lettered (see KafkaConfig). */
@Component
public class BookingEventListener {

    private final NotificationService service;

    public BookingEventListener(NotificationService service) {
        this.service = service;
    }

    @KafkaListener(id = "notification-booking-confirmed", idIsGroup = false, groupId = "notification-service", topics = Topics.BOOKING_CONFIRMED)
    void bookingConfirmed(ConsumerRecord<String, String> record) {
        service.onBookingConfirmed(EventHeaders.eventId(record), Json.read(record.value(), Events.BookingConfirmed.class));
    }

    @KafkaListener(id = "notification-booking-cancelled", idIsGroup = false, groupId = "notification-service", topics = Topics.BOOKING_CANCELLED)
    void bookingCancelled(ConsumerRecord<String, String> record) {
        service.onBookingCancelled(EventHeaders.eventId(record), Json.read(record.value(), Events.BookingCancelled.class));
    }
}
