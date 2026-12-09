package com.seatflow.booking.service;

import com.seatflow.booking.client.CatalogClient;
import com.seatflow.booking.client.CatalogClient.CatalogSlot;
import com.seatflow.booking.client.CatalogClient.CatalogStation;
import com.seatflow.booking.domain.BookingSlot;
import com.seatflow.booking.domain.SlotStation;
import com.seatflow.booking.repository.BookingSlotRepository;
import com.seatflow.booking.repository.SlotStationRepository;
import com.seatflow.booking.web.ApiException;
import com.seatflow.booking.web.BookingDtos.SlotAvailabilityDto;
import com.seatflow.booking.web.BookingDtos.StationAvailabilityDto;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Opens a slot for sale the first time it is seen (pulls its stations and prices from
 * catalog-service) and reports which stations are free.
 */
@Service
public class SlotInventoryService {

    private final BookingSlotRepository bookingSlots;
    private final SlotStationRepository slotStations;
    private final CatalogClient catalog;
    private final TransactionTemplate tx;
    private final Clock clock;

    public SlotInventoryService(BookingSlotRepository bookingSlots, SlotStationRepository slotStations,
                                CatalogClient catalog, PlatformTransactionManager txManager, Clock clock) {
        this.bookingSlots = bookingSlots;
        this.slotStations = slotStations;
        this.catalog = catalog;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
    }

    /**
     * Returns the local copy of the slot, creating it (and one row per station) if this is the first
     * time. The catalog call happens BEFORE any transaction, so no database connection is held while
     * we wait for another service.
     */
    public BookingSlot ensureLoaded(Long slotId) {
        return bookingSlots.findById(slotId).orElseGet(() -> load(slotId));
    }

    private BookingSlot load(Long slotId) {
        CatalogSlot data = catalog.fetchSlot(slotId);
        if (!"OPEN".equals(data.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "This slot is closed");
        }
        if (data.stations() == null || data.stations().isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "No stations are on sale in this slot");
        }
        try {
            return tx.execute(status -> persist(data));
        } catch (DataIntegrityViolationException e) {
            // Another request opened the same slot at the same moment; the primary key stopped us. Use theirs.
            return bookingSlots.findById(slotId).orElseThrow(() -> e);
        }
    }

    private BookingSlot persist(CatalogSlot d) {
        BookingSlot slot = bookingSlots.saveAndFlush(new BookingSlot(d.slotId(), d.zoneId(), d.zoneName(),
                d.gameTitle(), d.deviceType(), d.startTime(), d.endTime()));
        List<SlotStation> rows = d.stations().stream()
                .map((CatalogStation s) -> new SlotStation(d.slotId(), s.id(), s.label(), s.tier(),
                        s.gridRow(), s.gridCol(), s.price()))
                .toList();
        slotStations.saveAll(rows);
        return slot;
    }

    /** The floor plan of a slot with the state of every station as a customer should see it right now. */
    public SlotAvailabilityDto availability(Long slotId) {
        BookingSlot slot = ensureLoaded(slotId);
        Instant now = clock.instant();
        List<StationAvailabilityDto> stations = slotStations.findBySlotIdOrderByGridRowAscGridColAsc(slotId).stream()
                .map(s -> new StationAvailabilityDto(s.getStationId(), s.getLabel(), s.getTier(), s.getGridRow(),
                        s.getGridCol(), s.getPrice(), s.visibleStateAt(now).name()))
                .toList();
        return new SlotAvailabilityDto(slot.getSlotId(), slot.getZoneId(), slot.getZoneName(), slot.getGameTitle(),
                slot.getDeviceType(), slot.getStartTime(), slot.getEndTime(), stations);
    }
}
