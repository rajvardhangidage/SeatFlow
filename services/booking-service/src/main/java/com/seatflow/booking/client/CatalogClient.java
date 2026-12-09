package com.seatflow.booking.client;

import com.seatflow.booking.config.ClientProperties;
import com.seatflow.booking.web.ApiException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Reads a slot (its stations and prices) from catalog-service. Called only the first time
 * booking-service sees a slot; after that the local copy is used, so holds on slots that are
 * already open keep working while catalog-service is down.
 *
 * <p>The call goes through a circuit breaker. While catalog-service keeps failing, the breaker is
 * "open" and we answer 503 at once instead of making every user wait for the timeout. That also
 * gives catalog-service room to recover instead of being hit by every retry. A 404 does not count
 * as a failure: "this slot does not exist" is a healthy answer.
 */
public class CatalogClient {

    private static final Logger log = LoggerFactory.getLogger(CatalogClient.class);

    static final String UNAVAILABLE = "The catalog is not reachable right now. Please try again in a moment.";

    public record CatalogStation(Long id, String label, String tier, int gridRow, int gridCol, BigDecimal price) {
    }

    public record CatalogSlot(Long slotId, Long zoneId, String zoneName, Long gameId, String gameTitle,
                              String deviceType, Instant startTime, Instant endTime, String status,
                              List<CatalogStation> stations) {
    }

    /** catalog-service could not give an answer (down, too slow, 5xx). The only thing the breaker counts. */
    static class CatalogUnavailableException extends RuntimeException {
        CatalogUnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final RestClient client;
    private final CircuitBreaker breaker;

    public CatalogClient(RestClient client, CircuitBreaker breaker) {
        this.client = client;
        this.breaker = breaker;
    }

    /** Builds the breaker from the settings under clients.catalog.circuit-breaker. */
    public static CircuitBreaker circuitBreaker(ClientProperties.Breaker settings) {
        return circuitBreaker(settings, CircuitBreakerRegistry.ofDefaults());
    }

    /** Created in the registry so its state and calls show up as metrics (see ClientConfig). */
    public static CircuitBreaker circuitBreaker(ClientProperties.Breaker settings, CircuitBreakerRegistry registry) {
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(settings.windowSize())
                .minimumNumberOfCalls(settings.minimumCalls())
                .failureRateThreshold(settings.failureRatePercent())
                .waitDurationInOpenState(Duration.ofSeconds(settings.openSeconds()))
                .permittedNumberOfCallsInHalfOpenState(settings.halfOpenCalls())
                // Only "catalog could not answer" is a failure. A 404 or a closed slot is a normal answer.
                .recordExceptions(CatalogUnavailableException.class)
                .build();
        CircuitBreaker breaker = registry.circuitBreaker("catalog", config);
        breaker.getEventPublisher().onStateTransition(e ->
                log.warn("catalog circuit breaker: {}", e.getStateTransition()));
        return breaker;
    }

    public CatalogSlot fetchSlot(long slotId) {
        try {
            return breaker.executeSupplier(() -> call(slotId));
        } catch (CallNotPermittedException e) {
            // Open breaker: we did not even try. Same message as a failed call, but instant.
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, UNAVAILABLE);
        } catch (CatalogUnavailableException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, UNAVAILABLE);
        }
    }

    public CircuitBreaker.State breakerState() {
        return breaker.getState();
    }

    private CatalogSlot call(long slotId) {
        try {
            CatalogSlot slot = client.get().uri("/internal/catalog/slots/{id}", slotId)
                    .retrieve().body(CatalogSlot.class);
            if (slot == null) {
                throw new CatalogUnavailableException("catalog-service returned an empty body", null);
            }
            return slot;
        } catch (HttpClientErrorException.NotFound e) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Slot not found");
        } catch (RestClientException e) {
            log.warn("catalog-service call failed: {}", e.toString());
            throw new CatalogUnavailableException("catalog-service call failed", e);
        }
    }
}
