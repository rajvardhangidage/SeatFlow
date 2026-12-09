package com.seatflow.catalog.web;

import com.seatflow.catalog.service.CatalogQueryService;
import com.seatflow.catalog.web.CatalogDtos.InternalSlotDto;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** For booking-service only. Never routed by the gateway; needs the X-Internal-Key header. */
@RestController
@RequestMapping("/internal/catalog")
@Hidden
public class InternalCatalogController {

    private final CatalogQueryService catalog;

    public InternalCatalogController(CatalogQueryService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/slots/{id}")
    public InternalSlotDto slot(@PathVariable Long id) {
        return catalog.getInternalSlot(id);
    }
}
