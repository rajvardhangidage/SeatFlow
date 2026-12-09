package com.seatflow.notification.config;

import io.micrometer.observation.ObservationPredicate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.observation.ServerRequestObservationContext;

/**
 * Keeps Zipkin readable: requests to /actuator (Prometheus scrapes every 15 s, Docker health checks
 * every 10 s) are not traced or counted. Scheduled jobs and Spring Security's internal steps are
 * switched off in application.yml (management.observations.enable).
 */
@Configuration
public class ObservationConfig {

    @Bean
    ObservationPredicate skipActuatorRequests() {
        return (name, context) -> !(context instanceof ServerRequestObservationContext request
                && request.getCarrier() != null
                && request.getCarrier().getRequestURI().startsWith("/actuator"));
    }
}
