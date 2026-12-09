package com.seatflow.catalog.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import com.seatflow.catalog.web.CatalogDtos.GenerateSlotsRequest;
import com.seatflow.catalog.web.CatalogDtos.GenerateSlotsResult;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import com.seatflow.catalog.cache.CatalogChanged;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class CatalogAdminServiceTest {

    @Mock
    private ZoneRepository zones;
    @Mock
    private StationRepository stations;
    @Mock
    private GameRepository games;
    @Mock
    private SlotRepository slots;
    @Mock
    private ApplicationEventPublisher events;

    private CatalogAdminService admin;
    private Zone zone;
    private Game game;

    @BeforeEach
    void setUp() {
        CatalogQueryService queries = new CatalogQueryService(zones, stations, games, slots);
        admin = new CatalogAdminService(zones, stations, games, slots, queries, events);
        zone = new Zone("Neon Arena", "Pune", "FC Road", "desc");
        ReflectionTestUtils.setField(zone, "id", 1L);
        game = new Game("Valorant", "FPS", DeviceType.PC, "desc");
        ReflectionTestUtils.setField(game, "id", 2L);
    }

    private void zoneAndGameExist() {
        when(zones.findById(1L)).thenReturn(Optional.of(zone));
        when(games.findById(2L)).thenReturn(Optional.of(game));
    }

    private static Instant inTwoHoursOnTheHour() {
        // Half-hour aligned so it is valid in both UTC and IST based setups.
        return Instant.now().plus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.HOURS);
    }

    @Test
    void generateSlotsCreatesBackToBackHourlySlots() {
        zoneAndGameExist();
        Station pc = new Station(1L, "PC-01", DeviceType.PC, Tier.STANDARD, "", 1, 1);
        when(stations.findByZoneIdAndDeviceTypeAndStatusOrderByGridRowAscGridColAsc(
                1L, DeviceType.PC, StationStatus.ACTIVE)).thenReturn(List.of(pc));
        when(slots.existsOverlapping(eq(1L), eq(DeviceType.PC), any(), any())).thenReturn(false);
        when(slots.save(any(Slot.class))).thenAnswer(i -> i.getArgument(0));
        Instant first = inTwoHoursOnTheHour();

        GenerateSlotsResult result = admin.generateSlots(new GenerateSlotsRequest(
                1L, 2L, first, 3, Map.of("STANDARD", new BigDecimal("100"), "PREMIUM", new BigDecimal("150.5"))));

        assertThat(result.created()).isEqualTo(3);
        assertThat(result.skipped()).isZero();
        ArgumentCaptor<Slot> saved = ArgumentCaptor.forClass(Slot.class);
        verify(slots, org.mockito.Mockito.times(3)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(Slot::getStartTime)
                .containsExactly(first, first.plus(1, ChronoUnit.HOURS), first.plus(2, ChronoUnit.HOURS));
        Slot one = saved.getAllValues().get(0);
        assertThat(one.getEndTime()).isEqualTo(first.plus(1, ChronoUnit.HOURS));
        assertThat(one.getDeviceType()).as("a slot takes the device type of its game").isEqualTo(DeviceType.PC);
        assertThat(one.getPrices().get("PREMIUM")).isEqualByComparingTo("150.50");
        // The public catalog caches are cleared after this write commits.
        verify(events).publishEvent(new CatalogChanged("slots generated"));
    }

    @Test
    void generateSlotsSkipsSlotsThatOverlapAnExistingOne() {
        zoneAndGameExist();
        Station pc = new Station(1L, "PC-01", DeviceType.PC, Tier.STANDARD, "", 1, 1);
        when(stations.findByZoneIdAndDeviceTypeAndStatusOrderByGridRowAscGridColAsc(
                1L, DeviceType.PC, StationStatus.ACTIVE)).thenReturn(List.of(pc));
        Instant first = inTwoHoursOnTheHour();
        // The middle hour is already taken (by a slot of another game on the same PCs).
        when(slots.existsOverlapping(eq(1L), eq(DeviceType.PC), eq(first), any())).thenReturn(false);
        when(slots.existsOverlapping(eq(1L), eq(DeviceType.PC), eq(first.plus(1, ChronoUnit.HOURS)), any()))
                .thenReturn(true);
        when(slots.existsOverlapping(eq(1L), eq(DeviceType.PC), eq(first.plus(2, ChronoUnit.HOURS)), any()))
                .thenReturn(false);
        when(slots.save(any(Slot.class))).thenAnswer(i -> i.getArgument(0));

        GenerateSlotsResult result = admin.generateSlots(new GenerateSlotsRequest(
                1L, 2L, first, 3, Map.of("STANDARD", new BigDecimal("100"))));

        assertThat(result.created()).isEqualTo(2);
        assertThat(result.skipped()).isEqualTo(1);
    }

    @Test
    void generateSlotsRejectsAStartInThePast() {
        zoneAndGameExist();

        assertThatThrownBy(() -> admin.generateSlots(new GenerateSlotsRequest(
                1L, 2L, Instant.now().minus(3, ChronoUnit.HOURS).truncatedTo(ChronoUnit.HOURS), 1,
                Map.of("STANDARD", BigDecimal.TEN))))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(slots, never()).save(any());
    }

    @Test
    void generateSlotsRejectsAnOddStartMinute() {
        zoneAndGameExist();
        Instant odd = inTwoHoursOnTheHour().plus(7, ChronoUnit.MINUTES);

        assertThatThrownBy(() -> admin.generateSlots(new GenerateSlotsRequest(
                1L, 2L, odd, 1, Map.of("STANDARD", BigDecimal.TEN))))
                .isInstanceOf(ApiException.class).hasMessageContaining("hour");
    }

    @Test
    void generateSlotsRejectsAnUnknownTierAndANegativePrice() {
        zoneAndGameExist();
        Instant first = inTwoHoursOnTheHour();

        assertThatThrownBy(() -> admin.generateSlots(new GenerateSlotsRequest(
                1L, 2L, first, 1, Map.of("GOLD", BigDecimal.TEN))))
                .isInstanceOf(ApiException.class).hasMessageContaining("Unknown tier");
        assertThatThrownBy(() -> admin.generateSlots(new GenerateSlotsRequest(
                1L, 2L, first, 1, Map.of("STANDARD", new BigDecimal("-1")))))
                .isInstanceOf(ApiException.class).hasMessageContaining("Price");
    }

    @Test
    void generateSlotsNeedsStationsOfTheGamesDeviceType() {
        zoneAndGameExist();
        when(stations.findByZoneIdAndDeviceTypeAndStatusOrderByGridRowAscGridColAsc(
                1L, DeviceType.PC, StationStatus.ACTIVE)).thenReturn(List.of());

        assertThatThrownBy(() -> admin.generateSlots(new GenerateSlotsRequest(
                1L, 2L, inTwoHoursOnTheHour(), 1, Map.of("STANDARD", BigDecimal.TEN))))
                .isInstanceOf(ApiException.class).hasMessageContaining("no active PC stations");
    }

    @Test
    void stationBlockNumbersLabelsAndFillsTheGrid() {
        when(zones.findById(1L)).thenReturn(Optional.of(zone));
        when(stations.existsByZoneIdAndLabelIgnoreCase(eq(1L), any())).thenReturn(false);
        when(stations.existsByZoneIdAndGridRowAndGridCol(eq(1L), anyInt(), anyInt())).thenReturn(false);
        when(stations.saveAll(any())).thenAnswer(i -> i.getArgument(0));

        var created = admin.createStationBlock(1L,
                new BulkStationsRequest(DeviceType.PC, Tier.STANDARD, "PC", 2, 3, 4, "specs"));

        assertThat(created).hasSize(6);
        assertThat(created).extracting(s -> s.label())
                .containsExactly("PC-01", "PC-02", "PC-03", "PC-04", "PC-05", "PC-06");
        assertThat(created.get(0).gridRow()).isEqualTo(4);
        assertThat(created.get(0).gridCol()).isEqualTo(1);
        assertThat(created.get(5).gridRow()).isEqualTo(5);
        assertThat(created.get(5).gridCol()).isEqualTo(3);
    }

    @Test
    void stationBlockFailsWithConflictWhenAPositionIsTaken() {
        when(zones.findById(1L)).thenReturn(Optional.of(zone));
        when(stations.existsByZoneIdAndLabelIgnoreCase(eq(1L), any())).thenReturn(false);
        when(stations.existsByZoneIdAndGridRowAndGridCol(1L, 1, 1)).thenReturn(true);

        assertThatThrownBy(() -> admin.createStationBlock(1L,
                new BulkStationsRequest(DeviceType.PC, Tier.STANDARD, "PC", 1, 2, 1, "")))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(stations, never()).saveAll(any());
    }

    @Test
    void aGamesDeviceTypeCannotBeChanged() {
        when(games.findById(2L)).thenReturn(Optional.of(game));

        assertThatThrownBy(() -> admin.updateGame(2L,
                new com.seatflow.catalog.web.CatalogDtos.GameRequest("Valorant", "FPS", DeviceType.VR, "x")))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
    }
}
