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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/** The catalog API against a real MySQL and the real security rules. */
@SpringBootTest(properties = "internal.api-key=test-internal-key")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CatalogApiIntegrationTests {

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

    private static final String ZONE_JSON =
            "{\"name\":\"%s\",\"city\":\"Pune\",\"address\":\"FC Road\",\"description\":\"d\"}";

    @Test
    void browsingIsPublic() {
        assertThat(mvc.get().uri("/api/catalog/zones")).hasStatusOk();
        assertThat(mvc.get().uri("/api/catalog/games")).hasStatusOk();
        assertThat(mvc.get().uri("/api/catalog/slots")).hasStatusOk();
    }

    @Test
    void adminEndpointsNeedTheAdminRole() {
        String body = ZONE_JSON.formatted("Zone " + System.nanoTime());

        assertThat(mvc.post().uri("/api/catalog/admin/zones").contentType(MediaType.APPLICATION_JSON).content(body))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.post().uri("/api/catalog/admin/zones").contentType(MediaType.APPLICATION_JSON).content(body)
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER"))))
                .hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.post().uri("/api/catalog/admin/zones").contentType(MediaType.APPLICATION_JSON).content(body)
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .hasStatus(HttpStatus.CREATED);
    }

    @Test
    void creatingTheSameZoneTwiceIsAConflict() {
        String body = ZONE_JSON.formatted("Dup Zone " + System.nanoTime());
        var admin = jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));

        assertThat(mvc.post().uri("/api/catalog/admin/zones").contentType(MediaType.APPLICATION_JSON)
                .content(body).with(admin)).hasStatus(HttpStatus.CREATED);
        assertThat(mvc.post().uri("/api/catalog/admin/zones").contentType(MediaType.APPLICATION_JSON)
                .content(body).with(admin)).hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void theInternalSlotEndpointNeedsTheSharedKeyAndListsPricedStations() {
        Zone zone = zones.save(new Zone("Internal Zone " + System.nanoTime(), "Pune", "Road", "d"));
        stations.save(new Station(zone.getId(), "PC-01", DeviceType.PC, Tier.STANDARD, "", 1, 1));
        stations.save(new Station(zone.getId(), "PC-02", DeviceType.PC, Tier.PREMIUM, "", 1, 2));
        stations.save(new Station(zone.getId(), "VR-01", DeviceType.VR, Tier.PREMIUM, "", 3, 1));
        Game game = games.save(new Game("Game " + System.nanoTime(), "FPS", DeviceType.PC, "d"));
        Instant start = Instant.now().plus(5, ChronoUnit.HOURS).truncatedTo(ChronoUnit.HOURS);
        Slot slot = slots.save(new Slot(zone.getId(), game.getId(), DeviceType.PC, start,
                Map.of("STANDARD", new BigDecimal("100.00"))));   // PREMIUM has no price: not on sale

        assertThat(mvc.get().uri("/internal/catalog/slots/" + slot.getId())).hasStatus(HttpStatus.FORBIDDEN);

        var response = assertThat(mvc.get().uri("/internal/catalog/slots/" + slot.getId())
                .header("X-Internal-Key", "test-internal-key")).hasStatusOk().bodyJson();
        response.extractingPath("$.stations.length()").isEqualTo(1);
        response.extractingPath("$.stations[0].label").isEqualTo("PC-01");
        response.extractingPath("$.stations[0].price").isEqualTo(100.0);
    }

    @Test
    void internalEndpointsAreNotReachableWithAWrongKey() {
        assertThat(mvc.get().uri("/internal/catalog/slots/1").header("X-Internal-Key", "wrong"))
                .hasStatus(HttpStatus.FORBIDDEN);
    }

    @Test
    void overlappingSlotsOfTheSameZoneAndDeviceAreDetected() {
        Zone zone = zones.save(new Zone("Overlap Zone " + System.nanoTime(), "Pune", "Road", "d"));
        Game game = games.save(new Game("Overlap Game " + System.nanoTime(), "FPS", DeviceType.PC, "d"));
        Instant start = Instant.now().plus(10, ChronoUnit.HOURS).truncatedTo(ChronoUnit.HOURS);
        slots.save(new Slot(zone.getId(), game.getId(), DeviceType.PC, start, Map.of("STANDARD", BigDecimal.TEN)));

        // Half-way into the existing hour overlaps; the next full hour does not.
        assertThat(slots.existsOverlapping(zone.getId(), DeviceType.PC,
                start.plus(30, ChronoUnit.MINUTES), start.plus(90, ChronoUnit.MINUTES))).isTrue();
        assertThat(slots.existsOverlapping(zone.getId(), DeviceType.PC,
                start.plus(1, ChronoUnit.HOURS), start.plus(2, ChronoUnit.HOURS))).isFalse();
        // The same hour on a different device type is a different set of stations.
        assertThat(slots.existsOverlapping(zone.getId(), DeviceType.VR, start, start.plus(1, ChronoUnit.HOURS)))
                .isFalse();
    }
}
