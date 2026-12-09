package com.seatflow.catalog.cache;

/** Published by every admin write. The caches are cleared once the write has committed. */
public record CatalogChanged(String what) {
}
