package com.seatflow.notification.service;

import com.seatflow.notification.messaging.Events.BookingCancelled;
import com.seatflow.notification.messaging.Events.BookingConfirmed;

/** Plain-text email wording. Kept apart from sending so it is easy to read and test. */
final class EmailTemplates {

    record Mail(String subject, String body) {
    }

    private EmailTemplates() {
    }

    static Mail confirmed(BookingConfirmed e) {
        String stations = e.stations() == null || e.stations().isEmpty() ? "-" : String.join(", ", e.stations());
        return new Mail("Booking confirmed: " + e.zoneName() + " - ticket " + e.ticketCode(),
                "Your gaming session is booked.\n\n"
                        + "Ticket:   " + e.ticketCode() + "\n"
                        + "Zone:     " + e.zoneName() + "\n"
                        + "Game:     " + e.gameTitle() + "\n"
                        + "Starts:   " + e.startTime() + "\n"
                        + "Stations: " + stations + "\n"
                        + "Paid:     " + e.totalAmount() + "\n\n"
                        + "Show the ticket code at the counter. See you in the arena!\n");
    }

    static Mail cancelled(BookingCancelled e) {
        String refund = e.refundNeeded()
                ? "Your payment is being refunded. You will get a second email once that is done on our side.\n"
                : "No money was taken for this booking.\n";
        return new Mail("Booking #" + e.bookingId() + " cancelled",
                "Your booking for " + e.gameTitle() + " at " + e.zoneName() + " (" + e.startTime()
                        + ") was cancelled.\n"
                        + "Reason: " + reasonText(e.reason()) + "\n\n" + refund);
    }

    private static String reasonText(String reason) {
        if (reason == null) {
            return "cancelled";
        }
        return switch (reason) {
            case "CUSTOMER", "CANCELLED_BY_USER" -> "you cancelled it";
            case "PAYMENT_FAILED" -> "the payment did not go through";
            case "HOLD_EXPIRED" -> "the payment arrived after the seat hold had ended";
            default -> reason.toLowerCase().replace('_', ' ');
        };
    }
}
