package com.seatflow.catalog.seed;

import com.seatflow.catalog.domain.DeviceType;
import com.seatflow.catalog.domain.Game;
import com.seatflow.catalog.domain.Slot;
import com.seatflow.catalog.domain.SlotStatus;
import com.seatflow.catalog.domain.Tier;
import com.seatflow.catalog.domain.Zone;
import com.seatflow.catalog.repository.GameRepository;
import com.seatflow.catalog.repository.SlotRepository;
import com.seatflow.catalog.repository.StationCount;
import com.seatflow.catalog.repository.StationRepository;
import com.seatflow.catalog.repository.ZoneRepository;
import com.seatflow.catalog.service.CatalogAdminService;
import com.seatflow.catalog.web.CatalogDtos.BulkStationsRequest;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Demo data for local development (CATALOG_SEED_ENABLED=true). It creates two zones, nine games and
 * six days of hourly slots, and tops up the slots on every start so the demo never runs dry.
 * Zones and games are only created when the database has no zones yet.
 */
@Component
@ConditionalOnProperty(name = "catalog.seed.enabled", havingValue = "true")
public class DevSeedRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DevSeedRunner.class);
    private static final ZoneId LOCAL = ZoneId.of("Asia/Kolkata");
    private static final int DAYS_AHEAD = 6;
    private static final int FIRST_HOUR = 10;
    private static final int LAST_HOUR = 21;   // last slot starts at 21:00 and ends at 22:00

    private static final Map<DeviceType, Map<String, BigDecimal>> PRICES = new EnumMap<>(DeviceType.class);

    static {
        PRICES.put(DeviceType.PC, prices("100", "150"));
        PRICES.put(DeviceType.CONSOLE, prices("150", "220"));
        PRICES.put(DeviceType.VR, prices("300", "400"));
        PRICES.put(DeviceType.ARCADE, prices("60", "80"));
    }

    private final ZoneRepository zones;
    private final GameRepository games;
    private final StationRepository stations;
    private final SlotRepository slots;
    private final CatalogAdminService admin;

    public DevSeedRunner(ZoneRepository zones, GameRepository games, StationRepository stations,
                         SlotRepository slots, CatalogAdminService admin) {
        this.zones = zones;
        this.games = games;
        this.stations = stations;
        this.slots = slots;
        this.admin = admin;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (zones.count() == 0) {
            seedZonesStationsAndGames();
        }
        int created = topUpSlots();
        log.info("Dev seed: {} new slots", created);
    }

    private void seedZonesStationsAndGames() {
        Zone neon = zones.save(new Zone("Neon Arena", "Pune", "FC Road, Shivajinagar",
                "Our flagship floor: rows of tournament PCs, a console lounge, VR bays and a retro arcade wall."));
        block(neon, DeviceType.PC, Tier.STANDARD, "PC", 1, 3, 4, "Ryzen 5, RTX 4060, 165Hz");
        block(neon, DeviceType.PC, Tier.PREMIUM, "PC-X", 4, 1, 4, "Ryzen 7, RTX 4070, 240Hz");
        block(neon, DeviceType.CONSOLE, Tier.PREMIUM, "PS5", 6, 2, 4, "PS5 Pro, 4K OLED, DualSense");
        block(neon, DeviceType.VR, Tier.PREMIUM, "VR", 9, 1, 4, "Quest 3, 4m x 4m play space");
        block(neon, DeviceType.ARCADE, Tier.STANDARD, "ARC", 11, 1, 6, "Classic cabinet");

        Zone pixel = zones.save(new Zone("Pixel Paradise", "Mumbai", "Linking Road, Bandra West",
                "A cosy neon den with PCs, couch consoles and an arcade corner."));
        block(pixel, DeviceType.PC, Tier.STANDARD, "PC", 1, 2, 5, "Core i5, RTX 3060, 144Hz");
        block(pixel, DeviceType.CONSOLE, Tier.STANDARD, "XBX", 4, 1, 6, "Xbox Series X, 4K");
        block(pixel, DeviceType.ARCADE, Tier.STANDARD, "ARC", 6, 2, 4, "Classic cabinet");
        block(pixel, DeviceType.VR, Tier.PREMIUM, "VR", 9, 1, 2, "Quest 3, 3m x 3m play space");

        List<Game> seedGames = List.of(
                new Game("Valorant", "FPS", DeviceType.PC, "5v5 tactical shooter. Bring your squad."),
                new Game("Counter-Strike 2", "FPS", DeviceType.PC, "The classic bomb-defusal shooter."),
                new Game("League of Legends", "MOBA", DeviceType.PC, "Five lanes, one nexus."),
                new Game("EA Sports FC", "Sports", DeviceType.CONSOLE, "Couch football with friends."),
                new Game("Tekken 8", "Fighting", DeviceType.CONSOLE, "Heat up the 1v1 arcade fights."),
                new Game("Gran Turismo 7", "Racing", DeviceType.CONSOLE, "Hot laps on a 4K screen."),
                new Game("Beat Saber", "Rhythm", DeviceType.VR, "Slice the beat in virtual reality."),
                new Game("Half-Life: Alyx", "Adventure", DeviceType.VR, "The VR adventure everyone talks about."),
                new Game("Retro Arcade Pass", "Arcade", DeviceType.ARCADE, "Unlimited plays on the classic cabinets."));
        games.saveAll(seedGames);
    }

    private void block(Zone zone, DeviceType device, Tier tier, String prefix, int startRow,
                       int rows, int cols, String specs) {
        admin.createStationBlock(zone.getId(),
                new BulkStationsRequest(device, tier, prefix, rows, cols, startRow, specs));
    }

    /** Adds the hourly slots for the next days that do not exist yet. Returns how many were created. */
    private int topUpSlots() {
        Instant now = Instant.now();
        Instant horizon = now.plus(java.time.Duration.ofDays(DAYS_AHEAD + 2L));
        Set<String> existing = new HashSet<>();
        for (Slot s : slots.findOpenBetween(SlotStatus.OPEN, now.minusSeconds(3600), horizon)) {
            existing.add(key(s.getZoneId(), s.getDeviceType(), s.getStartTime()));
        }

        Map<Long, List<DeviceType>> devicesByZone = new java.util.HashMap<>();
        for (StationCount c : stations.countActiveByZoneAndDevice(
                com.seatflow.catalog.domain.StationStatus.ACTIVE)) {
            devicesByZone.computeIfAbsent(c.zoneId(), k -> new ArrayList<>()).add(c.deviceType());
        }

        List<Slot> toCreate = new ArrayList<>();
        LocalDate today = LocalDate.now(LOCAL);
        for (Zone zone : zones.findAll()) {
            for (DeviceType device : devicesByZone.getOrDefault(zone.getId(), List.of())) {
                List<Game> gamesForDevice = games.findByDeviceTypeOrderByTitleAsc(device);
                if (gamesForDevice.isEmpty()) {
                    continue;
                }
                for (int day = 0; day <= DAYS_AHEAD; day++) {
                    for (int hour = FIRST_HOUR; hour <= LAST_HOUR; hour++) {
                        Instant start = ZonedDateTime.of(today.plusDays(day), java.time.LocalTime.of(hour, 0), LOCAL)
                                .toInstant();
                        if (!start.isAfter(now) || existing.contains(key(zone.getId(), device, start))) {
                            continue;
                        }
                        Game game = gamesForDevice.get((hour + day + zone.getId().intValue()) % gamesForDevice.size());
                        toCreate.add(new Slot(zone.getId(), game.getId(), device, start, PRICES.get(device)));
                    }
                }
            }
        }
        slots.saveAll(toCreate);
        return toCreate.size();
    }

    private static String key(Long zoneId, DeviceType device, Instant start) {
        return zoneId + "|" + device + "|" + start;
    }

    private static Map<String, BigDecimal> prices(String standard, String premium) {
        return Map.of(Tier.STANDARD.name(), new BigDecimal(standard).setScale(2),
                Tier.PREMIUM.name(), new BigDecimal(premium).setScale(2));
    }
}
