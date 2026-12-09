package com.seatflow.catalog.cache;

import com.seatflow.catalog.domain.DeviceType;
import com.seatflow.catalog.service.CatalogQueryService;
import com.seatflow.catalog.web.CatalogDtos.GameDto;
import com.seatflow.catalog.web.CatalogDtos.SlotDto;
import com.seatflow.catalog.web.CatalogDtos.StationDto;
import com.seatflow.catalog.web.CatalogDtos.ZoneDto;
import java.time.Instant;
import java.util.List;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Component;

/**
 * The cached way to read the catalog. Only the public browse endpoints use it. Admin code and the
 * internal endpoint booking-service reads prices from go to CatalogQueryService directly, so they
 * always see what is in MySQL right now.
 *
 * <p>Never cached here or anywhere: station availability and booking state (they live in
 * booking-service and change every second).
 */
@Component
public class CatalogReadCache {

    private final CatalogQueryService queries;

    public CatalogReadCache(CatalogQueryService queries) {
        this.queries = queries;
    }

    @Cacheable(CatalogCaches.ZONES)
    public List<ZoneDto> listZones() {
        return queries.listZones();
    }

    @Cacheable(CatalogCaches.ZONE)
    public ZoneDto getZone(Long id) {
        return queries.getZone(id);
    }

    @Cacheable(CatalogCaches.ZONE_STATIONS)
    public List<StationDto> listStations(Long zoneId) {
        return queries.listStations(zoneId);
    }

    @Cacheable(CatalogCaches.GAMES)
    public List<GameDto> listGames(DeviceType deviceType) {
        return queries.listGames(deviceType);
    }

    @Cacheable(CatalogCaches.GAME)
    public GameDto getGame(Long id) {
        return queries.getGame(id);
    }

    @Cacheable(CatalogCaches.SLOT_SEARCH)
    public List<SlotDto> searchSlots(Instant from, Instant to, Long zoneId, Long gameId, DeviceType deviceType) {
        return queries.searchSlots(from, to, zoneId, gameId, deviceType);
    }

    @Cacheable(CatalogCaches.SLOT)
    public SlotDto getSlot(Long id) {
        return queries.getSlot(id);
    }
}
