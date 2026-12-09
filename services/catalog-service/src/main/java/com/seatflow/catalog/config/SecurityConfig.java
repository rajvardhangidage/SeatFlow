package com.seatflow.catalog.config;

import com.seatflow.catalog.web.ProblemJson;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * This service checks tokens itself (it trusts auth-service's public key, not the gateway):
 * browsing is public, everything under /api/catalog/admin needs the ADMIN role.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            @Value("${internal.api-key:}") String internalApiKey) throws Exception {
        http
                .csrf(csrf -> csrf.disable())   // stateless bearer-token API, no cookies
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new InternalApiKeyFilter(internalApiKey), BearerTokenAuthenticationFilter.class)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/internal/**").permitAll()   // protected by InternalApiKeyFilter
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        // Only served on the management port, which only the Docker network can reach.
                        .requestMatchers("/actuator/prometheus").permitAll()
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**",
                                "/api/catalog/v3/api-docs", "/api/catalog/v3/api-docs/**").permitAll()
                        .requestMatchers("/api/catalog/admin/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/catalog/**").permitAll()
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
