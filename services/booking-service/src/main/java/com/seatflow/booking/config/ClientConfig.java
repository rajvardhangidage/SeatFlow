package com.seatflow.booking.config;

import com.seatflow.booking.client.CatalogClient;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.micrometer.tagged.TaggedCircuitBreakerMetrics;

/** Builds the client for catalog-service, with connect and read timeouts. */
@Configuration
public class ClientConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    CircuitBreakerRegistry circuitBreakerRegistry() {
        return CircuitBreakerRegistry.ofDefaults();
    }

    /** resilience4j_circuitbreaker_state / _calls metrics, labelled name="catalog". */
    @Bean
    TaggedCircuitBreakerMetrics circuitBreakerMetrics(CircuitBreakerRegistry registry) {
        return TaggedCircuitBreakerMetrics.ofCircuitBreakerRegistry(registry);
    }

    /**
     * Built from Spring's RestClient.Builder (not RestClient.builder()) so the call is traced: it
     * sends the traceparent header and catalog-service continues the same trace.
     */
    @Bean
    CatalogClient catalogClient(ClientProperties props, @Value("${internal.api-key:}") String apiKey,
                                RestClient.Builder builder, CircuitBreakerRegistry breakers) {
        return new CatalogClient(restClient(builder.clone(), props.catalog(), apiKey),
                CatalogClient.circuitBreaker(props.catalog().circuitBreaker(), breakers));
    }

    private static RestClient restClient(RestClient.Builder builder, ClientProperties.Target target, String apiKey) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(target.connectTimeoutMs()))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofMillis(target.readTimeoutMs()));
        return builder
                .baseUrl(target.baseUrl())
                .requestFactory(factory)
                .defaultHeader("X-Internal-Key", apiKey)
                .build();
    }
}
