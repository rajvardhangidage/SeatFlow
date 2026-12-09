package com.seatflow.catalog.web;

import com.seatflow.catalog.service.CatalogAdminService;
import com.seatflow.catalog.web.CatalogDtos.BulkStationsRequest;
import com.seatflow.catalog.web.CatalogDtos.GameDto;
import com.seatflow.catalog.web.CatalogDtos.GameRequest;
import com.seatflow.catalog.web.CatalogDtos.GenerateSlotsRequest;
import com.seatflow.catalog.web.CatalogDtos.GenerateSlotsResult;
import com.seatflow.catalog.web.CatalogDtos.StationDto;
import com.seatflow.catalog.web.CatalogDtos.StationRequest;
import com.seatflow.catalog.web.CatalogDtos.ZoneDto;
import com.seatflow.catalog.web.CatalogDtos.ZoneRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Catalog management. SecurityConfig requires the ADMIN role for everything under /admin. */
@RestController
@RequestMapping("/api/catalog/admin")
@Tag(name = "Admin", description = "Manage zones, stations, games and slots (ADMIN role)")
@SecurityRequirement(name = "bearerAuth")
public class AdminCatalogController {

    private final CatalogAdminService admin;

    public AdminCatalogController(CatalogAdminService admin) {
        this.admin = admin;
    }

    @PostMapping("/zones")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a zone")
    public ZoneDto createZone(@Valid @RequestBody ZoneRequest request) {
        return admin.createZone(request);
    }

    @PutMapping("/zones/{id}")
    @Operation(summary = "Update a zone")
    public ZoneDto updateZone(@PathVariable Long id, @Valid @RequestBody ZoneRequest request) {
        return admin.updateZone(id, request);
    }

    @PostMapping("/zones/{id}/stations")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add one station at a floor position")
    public StationDto createStation(@PathVariable Long id, @Valid @RequestBody StationRequest request) {
        return admin.createStation(id, request);
    }

    @PostMapping("/zones/{id}/stations/block")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add a rows x cols block of stations (PREFIX-01, PREFIX-02, ...)")
    public List<StationDto> createStationBlock(@PathVariable Long id,
                                               @Valid @RequestBody BulkStationsRequest request) {
        return admin.createStationBlock(id, request);
    }

    @PutMapping("/stations/{id}")
    @Operation(summary = "Update a station")
    public StationDto updateStation(@PathVariable Long id, @Valid @RequestBody StationRequest request) {
        return admin.updateStation(id, request);
    }

    @DeleteMapping("/stations/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Switch a station off (it is kept so old bookings stay valid)")
    public void deactivateStation(@PathVariable Long id) {
        admin.deactivateStation(id);
    }

    @PostMapping("/games")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a game")
    public GameDto createGame(@Valid @RequestBody GameRequest request) {
        return admin.createGame(request);
    }

    @PutMapping("/games/{id}")
    @Operation(summary = "Update a game")
    public GameDto updateGame(@PathVariable Long id, @Valid @RequestBody GameRequest request) {
        return admin.updateGame(id, request);
    }

    @PostMapping("/slots/generate")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create back-to-back one-hour slots for a game in a zone")
    public GenerateSlotsResult generateSlots(@Valid @RequestBody GenerateSlotsRequest request) {
        return admin.generateSlots(request);
    }
}
