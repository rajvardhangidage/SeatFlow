package com.seatflow.payment.config;

import com.seatflow.payment.web.ProblemJson;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * This service checks tokens itself (it trusts auth-service's public key, not the gateway):
 * users can only read their own payments. Charging and refunding happen through Kafka events, not HTTP.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())   // stateless bearer-token API, no cookies
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        // Only served on the management port, which only the Docker network can reach.
                        .requestMatchers("/actuator/prometheus").permitAll()
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**",
                                "/api/payment/v3/api-docs", "/api/payment/v3/api-docs/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/payment/payments/mine").authenticated()
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint((req, res, ex) ->
                                ProblemJson.write(res, HttpStatus.UNAUTHORIZED, "Unauthorized",
                                        "Missing or invalid access token"))
                        .accessDeniedHandler((req, res, ex) ->
                                ProblemJson.write(res, HttpStatus.FORBIDDEN, "Forbidden",
                                        "You do not have permission to do this")))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) ->
                                ProblemJson.write(res, HttpStatus.UNAUTHORIZED, "Unauthorized",
                                        "Missing or invalid access token"))
                        .accessDeniedHandler((req, res, ex) ->
                                ProblemJson.write(res, HttpStatus.FORBIDDEN, "Forbidden",
                                        "You do not have permission to do this")));
        return http.build();
    }

    private JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName("roles");
        authorities.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }
}
