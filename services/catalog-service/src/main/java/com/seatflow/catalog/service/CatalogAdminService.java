package com.seatflow.catalog.service;

import com.seatflow.catalog.domain.DeviceType;
import com.seatflow.catalog.domain.Game;
import com.seatflow.catalog.domain.Slot;
import com.seatflow.catalog.domain.Station;
import com.seatflow.catalog.domain.StationStatus;
import com.seatflow.catalog.domain.Tier;
import com.seatflow.catalog.domain.Zone;
import com.seatflow.catalog.repository.GameRepository;
import com.seatflow.catalog.repository.SlotRepository;
import com.seatflow.catalog.repository.StationRepository;
import com.seatflow.catalog.repository.ZoneRepository;
import com.seatflow.catalog.web.ApiException;
import com.seatflow.catalog.web.CatalogDtos.BulkStationsRequest;
import com.seatflow.catalog.web.CatalogDtos.GameDto;
import com.seatflow.catalog.web.CatalogDtos.GameRequest;
import com.seatflow.catalog.web.CatalogDtos.GenerateSlotsRequest;
import com.seatflow.catalog.web.CatalogDtos.GenerateSlotsResult;
import com.seatflow.catalog.web.CatalogDtos.StationDto;
import com.seatflow.catalog.web.CatalogDtos.StationRequest;
import com.seatflow.catalog.web.CatalogDtos.ZoneDto;
import com.seatflow.catalog.web.CatalogDtos.ZoneRequest;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.seatflow.catalog.cache.CatalogChanged;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Write side of the catalog: what admins manage. */
@Service
@Transactional
public class CatalogAdminService {

    private final ZoneRepository zones;
    private final StationRepository stations;
    private final GameRepository games;
    private final SlotRepository slots;
    private final CatalogQueryService queries;
    private final ApplicationEventPublisher events;

    public CatalogAdminService(ZoneRepository zones, StationRepository stations, GameRepository games,
                               SlotRepository slots, CatalogQueryService queries, ApplicationEventPublisher events) {
        this.zones = zones;
        this.stations = stations;
        this.games = games;
        this.slots = slots;
        this.queries = queries;
        this.events = events;
    }

    // ---- zones ----

    public ZoneDto createZone(ZoneRequest request) {
        catalogChanged("zone created");
        if (zones.existsByNameIgnoreCaseAndCityIgnoreCase(request.name().trim(), request.city().trim())) {
            throw new ApiException(HttpStatus.CONFLICT, "A zone with this name already exists in that city");
        }
        Zone zone = zones.save(new Zone(request.name(), request.city(), request.address(), request.description()));
        return CatalogQueryService.toDto(zone, Map.of());
    }

    public ZoneDto updateZone(Long id, ZoneRequest request) {
        catalogChanged("zone updated");
        Zone zone = queries.findZone(id);
        zone.update(request.name(), request.city(), request.address(), request.description());
        zones.flush();
        return queries.getZone(id);
    }

    // ---- stations ----

    public StationDto createStation(Long zoneId, StationRequest request) {
        catalogChanged("station created");
        queries.findZone(zoneId);
        requireFreeSpot(zoneId, request.label(), request.gridRow(), request.gridCol());
        Station station = stations.save(new Station(zoneId, request.label(), request.deviceType(),
                request.tier(), request.specs(), request.gridRow(), request.gridCol()));
        return CatalogQueryService.toDto(station);
    }

    public List<StationDto> createStationBlock(Long zoneId, BulkStationsRequest request) {
        catalogChanged("stations created");
        queries.findZone(zoneId);
        List<Station> created = new ArrayList<>();
        int number = 1;
        for (int r = 0; r < request.rows(); r++) {
            for (int c = 0; c < request.cols(); c++) {
                String label = String.format("%s-%02d", request.labelPrefix().trim(), number++);
                int row = request.startRow() + r;
                int col = c + 1;
                requireFreeSpot(zoneId, label, row, col);
                created.add(new Station(zoneId, label, request.deviceType(), request.tier(),
                        request.specs(), row, col));
            }
        }
        return stations.saveAll(created).stream().map(CatalogQueryService::toDto).toList();
    }

    public StationDto updateStation(Long id, StationRequest request) {
        catalogChanged("station updated");
        Station station = findStation(id);
        boolean moved = station.getGridRow() != request.gridRow() || station.getGridCol() != request.gridCol();
        boolean renamed = !station.getLabel().equalsIgnoreCase(request.label().trim());
        if (moved && stations.existsByZoneIdAndGridRowAndGridCol(station.getZoneId(),
                request.gridRow(), request.gridCol())) {
            throw new ApiException(HttpStatus.CONFLICT, "Another station is already at that position");
        }
        if (renamed && stations.existsByZoneIdAndLabelIgnoreCase(station.getZoneId(), request.label().trim())) {
            throw new ApiException(HttpStatus.CONFLICT, "Another station already has that label");
        }
        station.update(request.label(), request.deviceType(), request.tier(), request.specs(),
                request.gridRow(), request.gridCol());
        stations.flush();
        return CatalogQueryService.toDto(station);
    }

    /** Switches a station off. Slots already opened for sale keep their snapshot of it. */
    public void deactivateStation(Long id) {
        catalogChanged("station deactivated");
        Station station = findStation(id);
        if (station.getStatus() == StationStatus.ACTIVE) {
            station.deactivate();
        }
    }

    // ---- games ----

    public GameDto createGame(GameRequest request) {
        catalogChanged("game created");
        if (games.existsByTitleIgnoreCase(request.title().trim())) {
            throw new ApiException(HttpStatus.CONFLICT, "A game with this title already exists");
        }
        return CatalogQueryService.toDto(games.save(new Game(request.title(), request.genre(),
                request.deviceType(), request.description())));
    }

    public GameDto updateGame(Long id, GameRequest request) {
        catalogChanged("game updated");
        Game game = queries.findGame(id);
        if (game.getDeviceType() != request.deviceType()) {
            // Slots were created for the old device type; changing it would make them lie.
            throw new ApiException(HttpStatus.CONFLICT, "A game's device type cannot be changed");
        }
        game.update(request.title(), request.genre(), request.deviceType(), request.description());
        games.flush();
        return CatalogQueryService.toDto(game);
    }

    // ---- slots ----

    /**
     * Creates back-to-back one-hour slots. A slot that would overlap an existing slot of the same
     * zone and device type is skipped, which is what keeps one station out of two slots at once.
     */
    public GenerateSlotsResult generateSlots(GenerateSlotsRequest request) {
        catalogChanged("slots generated");
        Zone zone = queries.findZone(request.zoneId());
        Game game = queries.findGame(request.gameId());
        Instant first = request.firstStart();
        if (first.getNano() != 0 || first.getEpochSecond() % 1800 != 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "firstStart must be on the hour or the half hour");
        }
        if (!first.isAfter(Instant.now())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "firstStart must be in the future");
        }
        Map<String, BigDecimal> prices = validatePrices(request.prices());
        boolean hasStations = !stations.findByZoneIdAndDeviceTypeAndStatusOrderByGridRowAscGridColAsc(
                zone.getId(), game.getDeviceType(), StationStatus.ACTIVE).isEmpty();
        if (!hasStations) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    zone.getName() + " has no active " + game.getDeviceType() + " stations");
        }

        List<Long> ids = new ArrayList<>();
        int skipped = 0;
        for (int i = 0; i < request.count(); i++) {
            Instant start = first.plus(Slot.LENGTH.multipliedBy(i));
            if (slots.existsOverlapping(zone.getId(), game.getDeviceType(), start, start.plus(Slot.LENGTH))) {
                skipped++;
                continue;
            }
            ids.add(slots.save(new Slot(zone.getId(), game.getId(), game.getDeviceType(), start, prices)).getId());
        }
        return new GenerateSlotsResult(ids.size(), skipped, ids);
    }

    // ---- helpers ----

    /**
     * Every write calls this first. The public catalog caches are then cleared once (and only if)
     * the transaction commits; see CatalogCacheEvictor.
     */
    private void catalogChanged(String what) {
        events.publishEvent(new CatalogChanged(what));
    }

    private Map<String, BigDecimal> validatePrices(Map<String, BigDecimal> given) {
        Map<String, BigDecimal> clean = new HashMap<>();
        for (Map.Entry<String, BigDecimal> e : given.entrySet()) {
            try {
                Tier.valueOf(e.getKey());
            } catch (IllegalArgumentException ex) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Unknown tier '" + e.getKey() + "'");
            }
            if (e.getValue() == null || e.getValue().signum() < 0
                    || e.getValue().compareTo(new BigDecimal("100000")) > 0) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Price for " + e.getKey() + " must be 0 to 100000");
            }
            clean.put(e.getKey(), e.getValue().setScale(2, RoundingMode.HALF_UP));
        }
        return clean;
    }

    private void requireFreeSpot(Long zoneId, String label, int row, int col) {
        if (stations.existsByZoneIdAndLabelIgnoreCase(zoneId, label.trim())) {
            throw new ApiException(HttpStatus.CONFLICT, "Station label '" + label.trim() + "' is already used");
        }
        if (stations.existsByZoneIdAndGridRowAndGridCol(zoneId, row, col)) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Position row " + row + ", column " + col + " is already taken");
        }
    }

    private Station findStation(Long id) {
        return stations.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Station not found"));
    }
}
