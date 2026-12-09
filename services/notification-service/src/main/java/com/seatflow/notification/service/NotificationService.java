package com.seatflow.notification.service;

import com.seatflow.notification.domain.NotificationLog;
import com.seatflow.notification.messaging.EventDeduplicator;
import com.seatflow.notification.messaging.Events.BookingCancelled;
import com.seatflow.notification.messaging.Events.BookingConfirmed;
import com.seatflow.notification.messaging.Topics;
import com.seatflow.notification.repository.NotificationLogRepository;
import com.seatflow.notification.service.EmailTemplates.Mail;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns booking events into emails. One transaction per event: remember the event id, send, log.
 * If sending fails everything rolls back (including "I saw this id"), so the retry tries again.
 * The one gap left is the usual one for any email: if the mail is sent and the database commit then
 * fails, the retry sends it a second time. That is the price of at-least-once delivery.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final EventDeduplicator dedupe;
    private final EmailSender sender;
    private final NotificationLogRepository logs;
    private final Clock clock;

    public NotificationService(EventDeduplicator dedupe, EmailSender sender, NotificationLogRepository logs, Clock clock) {
        this.dedupe = dedupe;
        this.sender = sender;
        this.logs = logs;
        this.clock = clock;
    }

    @Transactional
    public void onBookingConfirmed(String eventId, BookingConfirmed event) {
        if (!dedupe.firstTime(eventId, Topics.BOOKING_CONFIRMED)) {
            log.info("booking.confirmed {} already handled, skipping", eventId);
            return;
        }
        deliver(eventId, event.bookingId(), "BOOKING_CONFIRMED", event.email(), EmailTemplates.confirmed(event));
    }

    @Transactional
    public void onBookingCancelled(String eventId, BookingCancelled event) {
        if (!dedupe.firstTime(eventId, Topics.BOOKING_CANCELLED)) {
            log.info("booking.cancelled {} already handled, skipping", eventId);
            return;
        }
        deliver(eventId, event.bookingId(), "BOOKING_CANCELLED", event.email(), EmailTemplates.cancelled(event));
    }

    private void deliver(String eventId, Long bookingId, String kind, String email, Mail mail) {
        if (email == null || email.isBlank()) {
            log.warn("booking {} has no email address, nothing to send for {}", bookingId, kind);
            logs.save(new NotificationLog(eventId, bookingId, kind, null, mail.subject(), NotificationLog.SKIPPED, clock.instant()));
            return;
        }
        sender.send(email, mail.subject(), mail.body());
        logs.save(new NotificationLog(eventId, bookingId, kind, email, mail.subject(), NotificationLog.SENT, clock.instant()));
        log.info("sent {} email for booking {}", kind, bookingId);
    }
}
