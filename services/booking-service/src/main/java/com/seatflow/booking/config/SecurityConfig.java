package com.seatflow.booking.config;

import com.seatflow.booking.web.ProblemJson;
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
 * seeing which stations are free is public, everything else needs a login, /admin needs ADMIN.
 * The user id always comes from the token, never from the request body.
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
                                "/api/booking/v3/api-docs", "/api/booking/v3/api-docs/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/booking/slots/**").permitAll()
                        .requestMatchers("/api/booking/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/booking/**").authenticated()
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
