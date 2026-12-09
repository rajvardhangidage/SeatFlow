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

/** Builds the client for catalog-service, with connect and read timeouts. */
@Configuration
public class ClientConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    CatalogClient catalogClient(ClientProperties props, @Value("${internal.api-key:}") String apiKey) {
        return new CatalogClient(restClient(props.catalog(), apiKey),
                CatalogClient.circuitBreaker(props.catalog().circuitBreaker()));
    }

    private static RestClient restClient(ClientProperties.Target target, String apiKey) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(target.connectTimeoutMs()))
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofMillis(target.readTimeoutMs()));
        return RestClient.builder()
                .baseUrl(target.baseUrl())
                .requestFactory(factory)
                .defaultHeader("X-Internal-Key", apiKey)
                .build();
    }
}
