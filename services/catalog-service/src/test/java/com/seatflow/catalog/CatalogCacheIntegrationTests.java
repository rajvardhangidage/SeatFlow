package com.seatflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.seatflow.catalog.domain.DeviceType;
import com.seatflow.catalog.domain.Game;
import com.seatflow.catalog.domain.Slot;
import com.seatflow.catalog.domain.Station;
import com.seatflow.catalog.domain.Tier;
import com.seatflow.catalog.domain.Zone;
import com.seatflow.catalog.repository.GameRepository;
import com.seatflow.catalog.repository.SlotRepository;
import com.seatflow.catalog.repository.StationRepository;
import com.seatflow.catalog.repository.ZoneRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * The catalog cache against real MySQL and Redis. To prove a read came from the cache, the tests
 * change a row straight in MySQL (behind the cache's back) and check the API still shows the old value.
 */
@SpringBootTest(properties = "internal.api-key=test-internal-key")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CatalogCacheIntegrationTests {

    private static final String ZONE_JSON =
            "{\"name\":\"%s\",\"city\":\"Pune\",\"address\":\"FC Road\",\"description\":\"d\"}";

    @Autowired
    private MockMvcTester mvc;
    @Autowired
    private ZoneRepository zones;
    @Autowired
    private StationRepository stations;
    @Autowired
    private GameRepository games;
    @Autowired
    private SlotRepository slots;
    @Autowired
    private StringRedisTemplate redis;

    private final SimpleGrantedAuthority admin = new SimpleGrantedAuthority("ROLE_ADMIN");

    private Zone newZone(String name) {
        return zones.save(new Zone(name + " " + System.nanoTime(), "Pune", "Road", "d"));
    }

    /** Renames a zone directly in MySQL, without going through the admin API (so no cache clearing). */
    private void renameBehindTheCachesBack(Long id, String name) {
        Zone z = zones.findById(id).orElseThrow();
        z.update(name, z.getCity(), z.getAddress(), z.getDescription());
        zones.save(z);
    }

    private String zoneName(Long id) {
        return new String(mvc.get().uri("/api/catalog/zones/" + id).exchange().getResponse().getContentAsByteArray(),
                java.nio.charset.StandardCharsets.UTF_8).replaceAll(".*\"name\":\"([^\"]*)\".*", "$1");
    }

    @Test
    void aSecondReadIsServedFromTheCache() {
        Zone zone = newZone("Cached");
        String original = zoneName(zone.getId());

        renameBehindTheCachesBack(zone.getId(), "Renamed directly in MySQL");

        assertThat(zoneName(zone.getId())).as("still the cached value").isEqualTo(original);
        Set<String> keys = redis.keys("catalog:zone::*");
        assertThat(keys).as("entries are stored under the catalog: prefix").isNotEmpty();
    }

    @Test
    void anAdminEditIsVisibleOnTheVeryNextRead() {
        Zone zone = newZone("Before");
        zoneName(zone.getId());                       // now cached
        mvc.get().uri("/api/catalog/zones").exchange(); // the list too

        String renamed = "After " + System.nanoTime();
        assertThat(mvc.put().uri("/api/catalog/admin/zones/" + zone.getId()).contentType(MediaType.APPLICATION_JSON)
                .content(ZONE_JSON.formatted(renamed)).with(jwt().authorities(admin))).hasStatusOk();

        assertThat(zoneName(zone.getId())).isEqualTo(renamed);
        assertThat(mvc.get().uri("/api/catalog/zones")).hasStatusOk().bodyText().contains(renamed);
    }

    @Test
    void anAdminWriteThatFailsClearsNothing() {
        Zone zone = newZone("Kept");
        String original = zoneName(zone.getId());
        renameBehindTheCachesBack(zone.getId(), "Changed in MySQL only");

        // A conflict: the transaction rolls back, so the "clear after commit" never runs.
        assertThat(mvc.post().uri("/api/catalog/admin/zones").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + zones.findById(zone.getId()).orElseThrow().getName()
                        + "\",\"city\":\"Pune\",\"address\":\"x\",\"description\":\"d\"}")
                .with(jwt().authorities(admin))).hasStatus(HttpStatus.CONFLICT);

        assertThat(zoneName(zone.getId())).isEqualTo(original);
    }

    @Test
    void theInternalEndpointThatBookingReadsPricesFromIsNeverCached() {
        Zone zone = newZone("Internal");
        stations.save(new Station(zone.getId(), "PC-01", DeviceType.PC, Tier.STANDARD, "", 1, 1));
        Game game = games.save(new Game("Cache Game " + System.nanoTime(), "FPS", DeviceType.PC, "d"));
        Slot slot = slots.save(new Slot(zone.getId(), game.getId(), DeviceType.PC,
                Instant.now().plus(5, ChronoUnit.HOURS).truncatedTo(ChronoUnit.HOURS),
                Map.of("STANDARD", new BigDecimal("100.00"))));
        mvc.get().uri("/internal/catalog/slots/" + slot.getId()).header("X-Internal-Key", "test-internal-key").exchange();

        renameBehindTheCachesBack(zone.getId(), "Fresh Name " + slot.getId());

        assertThat(mvc.get().uri("/internal/catalog/slots/" + slot.getId()).header("X-Internal-Key", "test-internal-key"))
                .hasStatusOk().bodyJson().extractingPath("$.zoneName").isEqualTo("Fresh Name " + slot.getId());
    }

    @Test
    void aMissingZoneIsNotCached() {
        assertThat(mvc.get().uri("/api/catalog/zones/987654321")).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(redis.keys("catalog:zone::987654321")).isEmpty();
    }
}
