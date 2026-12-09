package com.seatflow.catalog.service;

import com.seatflow.catalog.domain.DeviceType;
import com.seatflow.catalog.domain.Game;
import com.seatflow.catalog.domain.Slot;
import com.seatflow.catalog.domain.SlotStatus;
import com.seatflow.catalog.domain.Station;
import com.seatflow.catalog.domain.StationStatus;
import com.seatflow.catalog.domain.Zone;
import com.seatflow.catalog.repository.GameRepository;
import com.seatflow.catalog.repository.SlotRepository;
import com.seatflow.catalog.repository.StationCount;
import com.seatflow.catalog.repository.StationRepository;
import com.seatflow.catalog.repository.ZoneRepository;
import com.seatflow.catalog.web.ApiException;
import com.seatflow.catalog.web.CatalogDtos.GameDto;
import com.seatflow.catalog.web.CatalogDtos.InternalSlotDto;
import com.seatflow.catalog.web.CatalogDtos.InternalStationDto;
import com.seatflow.catalog.web.CatalogDtos.SlotDto;
import com.seatflow.catalog.web.CatalogDtos.StationDto;
import com.seatflow.catalog.web.CatalogDtos.ZoneDto;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read side of the catalog: everything customers browse. */
@Service
@Transactional(readOnly = true)
public class CatalogQueryService {

    static final Duration DEFAULT_WINDOW = Duration.ofDays(7);
    static final Duration MAX_WINDOW = Duration.ofDays(14);

    private final ZoneRepository zones;
    private final StationRepository stations;
    private final GameRepository games;
    private final SlotRepository slots;

    public CatalogQueryService(ZoneRepository zones, StationRepository stations,
                               GameRepository games, SlotRepository slots) {
        this.zones = zones;
        this.stations = stations;
        this.games = games;
        this.slots = slots;
    }

    public List<ZoneDto> listZones() {
        Map<Long, Map<String, Long>> counts = stationCountsByZone();
        return zones.findAll().stream()
                .sorted((a, b) -> a.getName().compareToIgnoreCase(b.getName()))
                .map(z -> toDto(z, counts.getOrDefault(z.getId(), Map.of())))
                .toList();
    }

    public ZoneDto getZone(Long id) {
        Zone zone = findZone(id);
        return toDto(zone, stationCountsByZone().getOrDefault(id, Map.of()));
    }

    public List<StationDto> listStations(Long zoneId) {
        findZone(zoneId);
        return stations.findByZoneIdAndStatusOrderByGridRowAscGridColAsc(zoneId, StationStatus.ACTIVE).stream()
                .map(CatalogQueryService::toDto)
                .toList();
    }

    public List<GameDto> listGames(DeviceType deviceType) {
        List<Game> found = deviceType == null
                ? games.findAllByOrderByTitleAsc()
                : games.findByDeviceTypeOrderByTitleAsc(deviceType);
        return found.stream().map(CatalogQueryService::toDto).toList();
    }

    public GameDto getGame(Long id) {
        return toDto(findGame(id));
    }

    /** Open slots that start inside [from, to). Defaults to the next 7 days; at most 14 days at once. */
    public List<SlotDto> searchSlots(Instant from, Instant to, Long zoneId, Long gameId, DeviceType deviceType) {
        Instant start = from == null ? Instant.now() : from;
        Instant end = to == null ? start.plus(DEFAULT_WINDOW) : to;
        if (!end.isAfter(start)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "'to' must be after 'from'");
        }
        if (Duration.between(start, end).compareTo(MAX_WINDOW) > 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Ask for at most 14 days at a time");
        }
        List<Slot> found = slots.findOpenBetween(SlotStatus.OPEN, start, end).stream()
                .filter(s -> zoneId == null || s.getZoneId().equals(zoneId))
                .filter(s -> gameId == null || s.getGameId().equals(gameId))
                .filter(s -> deviceType == null || s.getDeviceType() == deviceType)
                .toList();
        return toSlotDtos(found);
    }

    public SlotDto getSlot(Long id) {
        Slot slot = findSlot(id);
        return toSlotDtos(List.of(slot)).get(0);
    }

    /** What booking-service needs to open a slot for sale: the slot and every station it covers, priced. */
    public InternalSlotDto getInternalSlot(Long id) {
        Slot slot = findSlot(id);
        Zone zone = findZone(slot.getZoneId());
        Game game = findGame(slot.getGameId());
        List<InternalStationDto> forSale = new ArrayList<>();
        for (Station s : stations.findByZoneIdAndDeviceTypeAndStatusOrderByGridRowAscGridColAsc(
                slot.getZoneId(), slot.getDeviceType(), StationStatus.ACTIVE)) {
            BigDecimal price = slot.getPrices().get(s.getTier().name());
            if (price != null) {   // a tier without a price is simply not on sale in this slot
                forSale.add(new InternalStationDto(s.getId(), s.getLabel(), s.getTier(),
                        s.getGridRow(), s.getGridCol(), price));
            }
        }
        return new InternalSlotDto(slot.getId(), zone.getId(), zone.getName(), game.getId(), game.getTitle(),
                slot.getDeviceType(), slot.getStartTime(), slot.getEndTime(), slot.getStatus().name(), forSale);
    }

    // ---- helpers ----

    private List<SlotDto> toSlotDtos(List<Slot> found) {
        if (found.isEmpty()) {
            return List.of();
        }
        Map<Long, Zone> zoneById = zones.findAllById(
                found.stream().map(Slot::getZoneId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Zone::getId, Function.identity()));
        Map<Long, Game> gameById = games.findAllById(
                found.stream().map(Slot::getGameId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(Game::getId, Function.identity()));
        Map<String, Long> countByKey = new HashMap<>();
        for (StationCount c : stations.countActiveByZoneAndDevice(StationStatus.ACTIVE)) {
            countByKey.put(c.zoneId() + "|" + c.deviceType(), c.count());
        }
        return found.stream().map(s -> {
            Zone zone = Objects.requireNonNull(zoneById.get(s.getZoneId()));
            Game game = Objects.requireNonNull(gameById.get(s.getGameId()));
            return new SlotDto(s.getId(), zone.getId(), zone.getName(), zone.getCity(), game.getId(),
                    game.getTitle(), game.getGenre(), s.getDeviceType(), s.getStartTime(), s.getEndTime(),
                    new TreeMap<>(s.getPrices()), countByKey.getOrDefault(zone.getId() + "|" + s.getDeviceType(), 0L));
        }).toList();
    }

    private Map<Long, Map<String, Long>> stationCountsByZone() {
        Map<Long, Map<String, Long>> result = new HashMap<>();
        for (StationCount c : stations.countActiveByZoneAndDevice(StationStatus.ACTIVE)) {
            result.computeIfAbsent(c.zoneId(), k -> new TreeMap<>()).put(c.deviceType().name(), c.count());
        }
        return result;
    }

    Zone findZone(Long id) {
        return zones.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Zone not found"));
    }

    Game findGame(Long id) {
        return games.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Game not found"));
    }

    Slot findSlot(Long id) {
        return slots.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Slot not found"));
    }

    public static ZoneDto toDto(Zone z, Map<String, Long> counts) {
        return new ZoneDto(z.getId(), z.getName(), z.getCity(), z.getAddress(), z.getDescription(), counts);
    }

    public static StationDto toDto(Station s) {
        return new StationDto(s.getId(), s.getZoneId(), s.getLabel(), s.getDeviceType(), s.getTier(),
                s.getSpecs(), s.getGridRow(), s.getGridCol(), s.getStatus().name());
    }

    public static GameDto toDto(Game g) {
        return new GameDto(g.getId(), g.getTitle(), g.getGenre(), g.getDeviceType(), g.getDescription());
    }
}
