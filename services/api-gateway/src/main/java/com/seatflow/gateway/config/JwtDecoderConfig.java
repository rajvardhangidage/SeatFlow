package com.seatflow.gateway.config;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.client.RestTemplate;

/**
 * Checks login tokens with auth-service's public key, fetched from its JWKS endpoint.
 * Spring's default decoder fetches the key with no timeout, so a hung auth-service could freeze
 * requests here forever. This one gives up after a couple of seconds and the request fails with 401.
 * The key is cached after the first fetch, so this only matters on startup or after a key change.
 */
@Configuration
public class JwtDecoderConfig {

    @Bean
    JwtDecoder jwtDecoder(@Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwkSetUri,
                          @Value("${jwks.connect-timeout-ms:2000}") long connectTimeoutMs,
                          @Value("${jwks.read-timeout-ms:2000}") long readTimeoutMs) {
        return build(jwkSetUri, Duration.ofMillis(connectTimeoutMs), Duration.ofMillis(readTimeoutMs));
    }

    static JwtDecoder build(String jwkSetUri, Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return NimbusJwtDecoder.withJwkSetUri(jwkSetUri).restOperations(new RestTemplate(factory)).build();
    }
}
