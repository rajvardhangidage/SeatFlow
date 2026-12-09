package com.seatflow.gateway.config;

import java.util.List;
import com.seatflow.gateway.ratelimit.RateLimitFilter;
import com.seatflow.gateway.ratelimit.RateLimitProperties;
import com.seatflow.gateway.ratelimit.RedisBuckets;
import com.seatflow.gateway.web.ProblemJson;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * The gateway rejects obviously unauthenticated calls early. The services still verify the
 * token themselves and enforce roles: the gateway is a convenience, not the only lock.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, RateLimitProperties rateLimits,
                                            RedisBuckets buckets) throws Exception {
        http
                .csrf(csrf -> csrf.disable())   // bearer-token API; the refresh cookie is SameSite-protected
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/internal/**").denyAll()   // never reachable from outside
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        // Only served on the management port, which only the Docker network can reach.
                        .requestMatchers("/actuator/prometheus").permitAll()
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**",
                                "/api/*/v3/api-docs", "/api/*/v3/api-docs/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login",
                                "/api/auth/refresh", "/api/auth/logout").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/.well-known/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/catalog/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/booking/slots/**").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(Customizer.withDefaults())
                        .authenticationEntryPoint((req, res, ex) -> ProblemJson.write(res, HttpStatus.UNAUTHORIZED,
                                "Unauthorized", "Missing or invalid access token"))
                        .accessDeniedHandler((req, res, ex) -> ProblemJson.write(res, HttpStatus.FORBIDDEN,
                                "Forbidden", "You do not have permission to do this")))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> ProblemJson.write(res, HttpStatus.UNAUTHORIZED,
                                "Unauthorized", "Missing or invalid access token"))
                        .accessDeniedHandler((req, res, ex) -> ProblemJson.write(res, HttpStatus.FORBIDDEN,
                                "Forbidden", "You do not have permission to do this")));
        // Rate limits run after authorization: requests security already rejected are never counted,
        // and per-user limits can read the user id from the verified token.
        http.addFilterAfter(new RateLimitFilter(rateLimits, buckets), AuthorizationFilter.class);
        return http.build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(GatewayProperties properties) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(properties.allowedOrigins() == null ? List.of() : properties.allowedOrigins());
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key"));
        cors.setAllowCredentials(true);   // the refresh token travels in a cookie
        cors.setExposedHeaders(List.of("Retry-After", "X-Trace-Id"));   // readable by the frontend
        cors.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        return source;
    }
}
