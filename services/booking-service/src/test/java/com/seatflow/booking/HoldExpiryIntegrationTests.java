package com.seatflow.booking;

import static com.seatflow.booking.ConcurrencyTestSupport.catalogSlot;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.seatflow.booking.client.CatalogClient;
import com.seatflow.booking.domain.BookingStatus;
import com.seatflow.booking.domain.StationState;
import com.seatflow.booking.messaging.OutboxEventRepository;
import com.seatflow.booking.messaging.Topics;
import com.seatflow.booking.repository.BookingRepository;
import com.seatflow.booking.repository.SlotStationRepository;
import com.seatflow.booking.service.BookingService;
import com.seatflow.booking.service.SlotInventoryService;
import com.seatflow.booking.web.ApiException;
import com.seatflow.booking.web.BookingDtos.BookingDto;
import com.seatflow.booking.web.BookingDtos.HoldRequest;
import com.seatflow.booking.web.BookingDtos.PayRequest;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Holds last 0 minutes here, so every hold is already over the moment it is created. That lets us
 * test expiry against a real MySQL without waiting ten minutes.
 */
@SpringBootTest(properties = {"booking.expiry.enabled=false", "booking.hold-minutes=0"})
@WithoutKafka
@Import(TestcontainersConfiguration.class)
class HoldExpiryIntegrationTests {

    private static final AtomicLong SLOT_IDS = new AtomicLong(50_000);

    @Autowired
    private BookingService bookingService;
    @Autowired
    private SlotInventoryService inventory;
    @Autowired
    private SlotStationRepository slotStations;
    @Autowired
    private BookingRepository bookings;

    @MockitoBean
    private CatalogClient catalog;
    @Autowired
    private OutboxEventRepository outboxEvents;

    private long newSlot(int stationCount) {
        long slotId = SLOT_IDS.incrementAndGet();
        when(catalog.fetchSlot(slotId)).thenReturn(catalogSlot(slotId, stationCount));
        inventory.ensureLoaded(slotId);
        return slotId;
    }

    @Test
    void aStationWhoseHoldRanOutCanBeTakenByAnotherUserBeforeTheJobRuns() {
        long slotId = newSlot(1);
        BookingDto first = bookingService.createHold(7_000L, new HoldRequest(slotId, List.of(1L)));

        BookingDto second = bookingService.createHold(7_001L, new HoldRequest(slotId, List.of(1L)));

        assertThat(slotStations.findBySlotIdOrderByGridRowAscGridColAsc(slotId).get(0).getBookingId())
                .isEqualTo(second.id());

        // Now the job runs. Expiring the FIRST booking must not free the station the second one owns.
        bookingService.expireDueHolds();
        assertThat(bookings.findById(first.id()).orElseThrow().getStatus()).isEqualTo(BookingStatus.EXPIRED);
    }

    @Test
    void theExpiryJobFreesTheStationsOfAHoldNobodyPaidFor() {
        long slotId = newSlot(2);
        BookingDto hold = bookingService.createHold(7_100L, new HoldRequest(slotId, List.of(1L, 2L)));

        int expired = bookingService.expireDueHolds();

        assertThat(expired).isGreaterThanOrEqualTo(1);
        assertThat(bookings.findById(hold.id()).orElseThrow().getStatus()).isEqualTo(BookingStatus.EXPIRED);
        assertThat(slotStations.findBySlotIdOrderByGridRowAscGridColAsc(slotId)).allSatisfy(r -> {
            assertThat(r.getStatus()).isEqualTo(StationState.AVAILABLE);
            assertThat(r.getBookingId()).isNull();
        });
    }

    @Test
    void payingAHoldThatAlreadyRanOutIsRefusedWithoutCharging() {
        long slotId = newSlot(1);
        BookingDto hold = bookingService.createHold(7_200L, new HoldRequest(slotId, List.of(1L)));

        assertThatThrownBy(() -> bookingService.pay(7_200L, hold.id(), new PayRequest("UPI", null), "k"))
                .isInstanceOf(ApiException.class).hasMessageContaining("expired");

        assertThat(outboxEvents.findAll().stream()
                .filter(e -> e.getKey().equals(String.valueOf(hold.id())) && e.getTopic().equals(Topics.PAYMENT_REQUESTED)))
                .as("no payment was requested").isEmpty();
        assertThat(bookings.findById(hold.id()).orElseThrow().getStatus()).isEqualTo(BookingStatus.EXPIRED);
    }
}
