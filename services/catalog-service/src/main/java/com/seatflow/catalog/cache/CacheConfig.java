package com.seatflow.catalog.cache;

import com.seatflow.catalog.web.CatalogDtos.GameDto;
import com.seatflow.catalog.web.CatalogDtos.SlotDto;
import com.seatflow.catalog.web.CatalogDtos.StationDto;
import com.seatflow.catalog.web.CatalogDtos.ZoneDto;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.interceptor.LoggingCacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.BatchStrategies;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;

/**
 * Redis caching for the public catalog reads. Three rules:
 * <ol>
 *   <li>Redis is a speed-up, never a requirement: every cache error is logged and the read goes to
 *       MySQL as if there were no cache (see errorHandler).</li>
 *   <li>Each cache stores one known type as readable JSON, so "redis-cli GET" shows what is in it.</li>
 *   <li>Entries expire on their own (TTL) even if an eviction is missed.</li>
 * </ol>
 */
@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {

    @Bean
    RedisCacheManager cacheManager(RedisConnectionFactory connections, JsonMapper json,
                                   @Value("${catalog.cache.ttl:10m}") Duration ttl,
                                   @Value("${catalog.cache.slot-search-ttl:60s}") Duration slotSearchTtl) {
        RedisCacheConfiguration defaults = RedisCacheConfiguration.defaultCacheConfig()
                .prefixCacheNameWith("catalog:")      // keys look like catalog:zones::SimpleKey []
                .disableCachingNullValues()
                .entryTtl(ttl);

        Map<String, RedisCacheConfiguration> caches = new HashMap<>();
        caches.put(CatalogCaches.ZONES, typed(defaults, json, listOf(json, ZoneDto.class)));
        caches.put(CatalogCaches.ZONE, typed(defaults, json, type(json, ZoneDto.class)));
        caches.put(CatalogCaches.ZONE_STATIONS, typed(defaults, json, listOf(json, StationDto.class)));
        caches.put(CatalogCaches.GAMES, typed(defaults, json, listOf(json, GameDto.class)));
        caches.put(CatalogCaches.GAME, typed(defaults, json, type(json, GameDto.class)));
        caches.put(CatalogCaches.SLOT, typed(defaults, json, type(json, SlotDto.class)));
        // Slot searches depend on "now" when no window is given, so they live only briefly.
        caches.put(CatalogCaches.SLOT_SEARCH, typed(defaults, json, listOf(json, SlotDto.class)).entryTtl(slotSearchTtl));

        // SCAN (not KEYS) when clearing a cache, so clearing never blocks Redis for everyone else.
        RedisCacheWriter writer = RedisCacheWriter.nonLockingRedisCacheWriter(connections, BatchStrategies.scan(100));
        return RedisCacheManager.builder(writer)
                .cacheDefaults(defaults)
                .withInitialCacheConfigurations(caches)
                .disableCreateOnMissingCache()   // a typo in a cache name fails loudly instead of creating a new cache
                .build();
    }

    /** Redis down or slow: log one line and carry on without the cache. */
    @Override
    public CacheErrorHandler errorHandler() {
        return new LoggingCacheErrorHandler(LogFactory.getLog("com.seatflow.catalog.cache"), false);
    }

    private static RedisCacheConfiguration typed(RedisCacheConfiguration base, JsonMapper json, JavaType type) {
        return base.serializeValuesWith(SerializationPair.fromSerializer(new JacksonJsonRedisSerializer<>(json, type)));
    }

    private static JavaType type(JsonMapper json, Class<?> type) {
        return json.constructType(type);
    }

    private static JavaType listOf(JsonMapper json, Class<?> element) {
        return json.getTypeFactory().constructCollectionType(List.class, element);
    }
}
