package com.seatflow.catalog.web;

import com.seatflow.catalog.domain.DeviceType;
import com.seatflow.catalog.cache.CatalogReadCache;
import com.seatflow.catalog.web.CatalogDtos.GameDto;
import com.seatflow.catalog.web.CatalogDtos.SlotDto;
import com.seatflow.catalog.web.CatalogDtos.StationDto;
import com.seatflow.catalog.web.CatalogDtos.ZoneDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Public browsing: no login needed. */
@RestController
@RequestMapping("/api/catalog")
@Tag(name = "Browse", description = "Zones, stations, games and slots (public)")
public class CatalogController {

    /** Cached reads: these endpoints are the busiest and change only when an admin edits the catalog. */
    private final CatalogReadCache catalog;

    public CatalogController(CatalogReadCache catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/zones")
    @Operation(summary = "All gaming zones with their station counts per device type")
    public List<ZoneDto> zones() {
        return catalog.listZones();
    }

    @GetMapping("/zones/{id}")
    @Operation(summary = "One zone")
    public ZoneDto zone(@PathVariable Long id) {
        return catalog.getZone(id);
    }

    @GetMapping("/zones/{id}/stations")
    @Operation(summary = "Active stations of a zone with their floor positions")
    public List<StationDto> stations(@PathVariable Long id) {
        return catalog.listStations(id);
    }

    @GetMapping("/games")
    @Operation(summary = "All games, optionally for one device type")
    public List<GameDto> games(@RequestParam(required = false) DeviceType deviceType) {
        return catalog.listGames(deviceType);
    }

    @GetMapping("/games/{id}")
    @Operation(summary = "One game")
    public GameDto game(@PathVariable Long id) {
        return catalog.getGame(id);
    }

    @GetMapping("/slots")
    @Operation(summary = "Open one-hour slots starting in a time window (default: next 7 days, max 14)")
    public List<SlotDto> slots(
            @Parameter(description = "Window start, ISO-8601 instant, e.g. 2026-12-10T04:30:00Z")
            @RequestParam(required = false) Instant from,
            @Parameter(description = "Window end (exclusive), ISO-8601 instant")
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) Long zoneId,
            @RequestParam(required = false) Long gameId,
            @RequestParam(required = false) DeviceType deviceType) {
        return catalog.searchSlots(from, to, zoneId, gameId, deviceType);
    }

    @GetMapping("/slots/{id}")
    @Operation(summary = "One slot")
    public SlotDto slot(@PathVariable Long id) {
        return catalog.getSlot(id);
    }
}
