package com.seatflow.auth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Settings from application.yml (all overridable through environment variables). */
@ConfigurationProperties(prefix = "auth")
public record AuthProperties(
        @DefaultValue Jwt jwt,
        @DefaultValue Refresh refresh,
        @DefaultValue Cookie cookie,
        @DefaultValue Admin admin) {

    public record Jwt(
            @DefaultValue("seatflow-auth") String issuer,
            @DefaultValue("900") long accessTtlSeconds,
            @DefaultValue("") String privateKeyPem) {
    }

    public record Refresh(@DefaultValue("604800") long ttlSeconds) {
    }

    public record Cookie(@DefaultValue("false") boolean secure) {
    }

    public record Admin(@DefaultValue("") String email, @DefaultValue("") String password) {
    }
}
