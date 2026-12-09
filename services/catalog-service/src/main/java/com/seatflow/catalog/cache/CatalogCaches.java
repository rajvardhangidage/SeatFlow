package com.seatflow.catalog.cache;

import java.util.List;

/** Names of the catalog caches. Every key in Redis starts with "catalog:" plus one of these. */
public final class CatalogCaches {

    public static final String ZONES = "zones";
    public static final String ZONE = "zone";
    public static final String ZONE_STATIONS = "zone-stations";
    public static final String GAMES = "games";
    public static final String GAME = "game";
    public static final String SLOT = "slot";
    public static final String SLOT_SEARCH = "slot-search";

    public static final List<String> ALL = List.of(ZONES, ZONE, ZONE_STATIONS, GAMES, GAME, SLOT, SLOT_SEARCH);

    private CatalogCaches() {
    }
}
