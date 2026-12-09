package com.seatflow.catalog.cache;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Clears the catalog caches when the catalog changes.
 *
 * <ul>
 *   <li>After an admin write COMMITS, not before: clearing earlier would let a reader put the old
 *       data back before the new data is saved. A write that rolls back clears nothing.</li>
 *   <li>Everything is cleared, not just the changed item: the data is linked (adding a station
 *       changes the station counts on the zone list) and admin writes are rare, so simple and
 *       always-correct beats clever.</li>
 *   <li>A failure (Redis down) is logged, never thrown: the write is already saved, and the TTL
 *       removes the stale entries soon anyway.</li>
 *   <li>Also at startup, in case the catalog was changed while this service was not running
 *       (e.g. the dev seed, or a database restore).</li>
 * </ul>
 */
@Component
public class CatalogCacheEvictor {

    private static final Logger log = LoggerFactory.getLogger(CatalogCacheEvictor.class);

    private final CacheManager caches;

    public CatalogCacheEvictor(CacheManager caches) {
        this.caches = caches;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onCatalogChanged(CatalogChanged event) {
        clearAll("catalog changed: " + event.what());
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        clearAll("startup");
    }

    void clearAll(String reason) {
        for (String name : CatalogCaches.ALL) {
            try {
                Cache cache = caches.getCache(name);
                if (cache != null) {
                    cache.clear();
                }
            } catch (RuntimeException e) {
                log.warn("Could not clear cache {} ({}): {}. Entries expire by themselves.", name, reason, e.toString());
            }
        }
        log.debug("Cleared catalog caches ({})", reason);
    }
}
