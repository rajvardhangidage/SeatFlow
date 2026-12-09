package com.seatflow.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seatflow.notification.domain.NotificationLog;
import com.seatflow.notification.messaging.EventDeduplicator;
import com.seatflow.notification.messaging.Events.BookingCancelled;
import com.seatflow.notification.messaging.Events.BookingConfirmed;
import com.seatflow.notification.messaging.Topics;
import com.seatflow.notification.repository.NotificationLogRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class NotificationServiceTest {

    private EventDeduplicator dedupe;
    private EmailSender sender;
    private NotificationLogRepository logs;
    private NotificationService service;

    @BeforeEach
    void setUp() {
        dedupe = mock(EventDeduplicator.class);
        sender = mock(EmailSender.class);
        logs = mock(NotificationLogRepository.class);
        service = new NotificationService(dedupe, sender, logs,
                Clock.fixed(Instant.parse("2030-01-01T10:00:00Z"), ZoneOffset.UTC));
        when(dedupe.firstTime(any(), any())).thenReturn(true);
    }

    private static BookingConfirmed confirmed(String email) {
        return new BookingConfirmed(5L, 7L, email, "SF-ABC123", "Neon Arena", "Valorant",
                "2030-01-02T18:00:00Z", List.of("PC-1", "PC-2"), new BigDecimal("200.00"));
    }

    private static BookingCancelled cancelled(String email, boolean refund, String reason) {
        return new BookingCancelled(5L, 7L, email, reason, refund ? 11L : null, refund, "Neon Arena", "Valorant",
                "2030-01-02T18:00:00Z");
    }

    @Test
    void aConfirmedBookingSendsATicketEmailAndIsLogged() {
        service.onBookingConfirmed("e1", confirmed("rajvardhan@example.com"));

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(sender).send(eq("rajvardhan@example.com"), contains("SF-ABC123"), body.capture());
        assertThat(body.getValue()).contains("Neon Arena", "Valorant", "PC-1, PC-2", "200.00");
        ArgumentCaptor<NotificationLog> saved = ArgumentCaptor.forClass(NotificationLog.class);
        verify(logs).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(NotificationLog.SENT);
        assertThat(saved.getValue().getEventId()).isEqualTo("e1");
    }

    @Test
    void anEventSeenBeforeSendsNothing() {
        when(dedupe.firstTime("e1", Topics.BOOKING_CONFIRMED)).thenReturn(false);

        service.onBookingConfirmed("e1", confirmed("a@b.c"));

        verifyNoInteractions(sender, logs);
    }

    @Test
    void aBookingWithoutAnEmailIsSkippedNotFailed() {
        service.onBookingConfirmed("e1", confirmed(null));
        service.onBookingCancelled("e2", cancelled(" ", false, "PAYMENT_FAILED"));

        verify(sender, never()).send(any(), any(), any());
        ArgumentCaptor<NotificationLog> saved = ArgumentCaptor.forClass(NotificationLog.class);
        verify(logs, org.mockito.Mockito.times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).allSatisfy(l -> assertThat(l.getStatus()).isEqualTo(NotificationLog.SKIPPED));
    }

    @Test
    void aCancellationWithARefundSaysSo() {
        service.onBookingCancelled("e1", cancelled("a@b.c", true, "CUSTOMER"));

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(sender).send(eq("a@b.c"), contains("#5"), body.capture());
        assertThat(body.getValue()).contains("you cancelled it").contains("being refunded");
    }

    @Test
    void aCancellationWithoutARefundSaysNoMoneyWasTaken() {
        service.onBookingCancelled("e1", cancelled("a@b.c", false, "PAYMENT_FAILED"));

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(sender).send(eq("a@b.c"), any(), body.capture());
        assertThat(body.getValue()).contains("did not go through").contains("No money was taken");
    }

    @Test
    void whenTheMailServerFailsTheErrorBubblesUpAndNothingIsLogged() {
        doThrow(new IllegalStateException("smtp down")).when(sender).send(any(), any(), any());

        assertThatThrownBy(() -> service.onBookingConfirmed("e1", confirmed("a@b.c")))
                .isInstanceOf(IllegalStateException.class);
        verify(logs, never()).save(any());
    }
}
