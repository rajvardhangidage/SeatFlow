package com.seatflow.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.seatflow.auth.config.AuthProperties;
import com.seatflow.auth.token.RefreshToken;
import com.seatflow.auth.token.RefreshTokenRepository;
import com.seatflow.auth.user.Role;
import com.seatflow.auth.user.User;
import com.seatflow.auth.user.UserRepository;
import com.seatflow.auth.web.ApiException;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository users;
    @Mock
    private RefreshTokenRepository refreshTokens;
    @Mock
    private JwtService jwtService;

    // Cost 4 keeps the test fast; production uses the default cost.
    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private AuthService service;

    @BeforeEach
    void setUp() {
        AuthProperties props = new AuthProperties(
                new AuthProperties.Jwt("seatflow-auth", 900, ""),
                new AuthProperties.Refresh(604800),
                new AuthProperties.Cookie(false),
                new AuthProperties.Admin("", ""));
        service = new AuthService(users, refreshTokens, encoder, jwtService, props);
    }

    @Test
    void registerRejectsAnEmailThatAlreadyExists() {
        when(users.existsByEmail("taken@example.com")).thenReturn(true);

        assertThatThrownBy(() -> service.register("Taken@Example.com", "Passw0rd!!", "Taken"))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void registerLowercasesTheEmailAndStoresOnlyAPasswordHash() {
        when(users.existsByEmail("new@example.com")).thenReturn(false);
        when(users.saveAndFlush(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(jwtService.createAccessToken(any(User.class))).thenReturn("access-token");

        AuthService.Session session = service.register("  New@Example.com ", "Passw0rd!!", " New Player ");

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getEmail()).isEqualTo("new@example.com");
        assertThat(saved.getValue().getDisplayName()).isEqualTo("New Player");
        assertThat(saved.getValue().getRole()).isEqualTo(Role.USER);
        assertThat(saved.getValue().getPasswordHash()).isNotEqualTo("Passw0rd!!");
        assertThat(encoder.matches("Passw0rd!!", saved.getValue().getPasswordHash())).isTrue();
        assertThat(session.accessToken()).isEqualTo("access-token");
        assertThat(session.refreshToken()).isNotBlank();
        verify(refreshTokens).save(any(RefreshToken.class));
    }

    @Test
    void loginFailsForAWrongPassword() {
        User user = new User("a@example.com", encoder.encode("right-password"), "A", Role.USER);
        when(users.findByEmail("a@example.com")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.login("a@example.com", "wrong-password"))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void loginFailsForAnUnknownEmailWithTheSameMessage() {
        when(users.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.login("nobody@example.com", "whatever-pass"))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
                    assertThat(e.getMessage()).isEqualTo("Invalid email or password");
                });
    }

    @Test
    void refreshRotatesTheToken() {
        User user = new User("a@example.com", "hash", "A", Role.USER);
        RefreshToken stored = new RefreshToken(5L, AuthService.hash("raw-token"), Instant.now().plusSeconds(600));
        when(refreshTokens.findByTokenHash(AuthService.hash("raw-token"))).thenReturn(Optional.of(stored));
        when(users.findById(5L)).thenReturn(Optional.of(user));
        when(jwtService.createAccessToken(user)).thenReturn("new-access");

        AuthService.Session session = service.refresh("raw-token");

        assertThat(stored.isRevoked()).as("the old token is single-use").isTrue();
        assertThat(session.refreshToken()).isNotEqualTo("raw-token");
        verify(refreshTokens).save(any(RefreshToken.class));
    }

    @Test
    void replayingARevokedRefreshTokenEndsEverySessionOfThatUser() {
        RefreshToken stolen = new RefreshToken(5L, AuthService.hash("used-token"), Instant.now().plusSeconds(600));
        stolen.revoke(Instant.now());
        when(refreshTokens.findByTokenHash(AuthService.hash("used-token"))).thenReturn(Optional.of(stolen));

        assertThatThrownBy(() -> service.refresh("used-token"))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED));
        verify(refreshTokens).revokeAllForUser(org.mockito.ArgumentMatchers.eq(5L), any(Instant.class));
    }

    @Test
    void refreshRejectsExpiredAndMissingTokens() {
        RefreshToken expired = new RefreshToken(5L, AuthService.hash("old"), Instant.now().minusSeconds(1));
        when(refreshTokens.findByTokenHash(AuthService.hash("old"))).thenReturn(Optional.of(expired));

        assertThatThrownBy(() -> service.refresh("old")).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.refresh(null)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> service.refresh("  ")).isInstanceOf(ApiException.class);
    }
}
