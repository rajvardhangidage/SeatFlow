package com.seatflow.auth.web;

import com.seatflow.auth.service.AuthService;
import com.seatflow.auth.service.AuthService.Session;
import com.seatflow.auth.config.AuthProperties;
import com.seatflow.auth.web.AuthDtos.AuthResponse;
import com.seatflow.auth.web.AuthDtos.LoginRequest;
import com.seatflow.auth.web.AuthDtos.RegisterRequest;
import com.seatflow.auth.web.AuthDtos.UserDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Auth", description = "Register, log in, refresh, log out")
public class AuthController {

    static final String REFRESH_COOKIE = "refresh_token";

    private final AuthService authService;
    private final AuthProperties props;

    public AuthController(AuthService authService, AuthProperties props) {
        this.authService = authService;
        this.props = props;
    }

    @PostMapping("/register")
    @Operation(summary = "Create a customer account and log in")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        Session session = authService.register(request.email(), request.password(), request.displayName());
        return withSession(HttpStatus.CREATED, session);
    }

    @PostMapping("/login")
    @Operation(summary = "Log in with email and password")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return withSession(HttpStatus.OK, authService.login(request.email(), request.password()));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Get a new access token using the refresh cookie (the cookie is rotated)")
    public ResponseEntity<AuthResponse> refresh(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken) {
        return withSession(HttpStatus.OK, authService.refresh(refreshToken));
    }

    @PostMapping("/logout")
    @Operation(summary = "Revoke the refresh token and clear the cookie")
    public ResponseEntity<Void> logout(@CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken) {
        authService.logout(refreshToken);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString())
                .build();
    }

    @GetMapping("/me")
    @Operation(summary = "The logged-in user", security = @SecurityRequirement(name = "bearerAuth"))
    public UserDto me(@AuthenticationPrincipal Jwt jwt) {
        return UserDto.from(authService.getUser(Long.valueOf(jwt.getSubject())));
    }

    private ResponseEntity<AuthResponse> withSession(HttpStatus status, Session session) {
        AuthResponse body = new AuthResponse(session.accessToken(), "Bearer", session.expiresInSeconds(),
                UserDto.from(session.user()));
        return ResponseEntity.status(status)
                .header(HttpHeaders.SET_COOKIE,
                        cookie(session.refreshToken(), Duration.ofSeconds(session.refreshTtlSeconds())).toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(body);
    }

    /** HttpOnly so scripts cannot read it; limited to /api/auth so it is sent nowhere else. */
    private ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(REFRESH_COOKIE, value)
                .httpOnly(true)
                .secure(props.cookie().secure())
                .sameSite("Lax")
                .path("/api/auth")
                .maxAge(maxAge)
                .build();
    }
}
