package com.seatflow.auth.service;

import com.seatflow.auth.config.AuthProperties;
import com.seatflow.auth.token.RefreshToken;
import com.seatflow.auth.token.RefreshTokenRepository;
import com.seatflow.auth.user.Role;
import com.seatflow.auth.user.User;
import com.seatflow.auth.user.UserRepository;
import com.seatflow.auth.web.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    /** What the controller needs after a successful login, register or refresh. */
    public record Session(User user, String accessToken, long expiresInSeconds,
                          String refreshToken, long refreshTtlSeconds) {
    }

    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuthProperties props;
    /** Compared against when the email is unknown, so "no such user" takes as long as "wrong password". */
    private final String dummyHash;

    public AuthService(UserRepository users, RefreshTokenRepository refreshTokens,
                       PasswordEncoder passwordEncoder, JwtService jwtService, AuthProperties props) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.props = props;
        this.dummyHash = passwordEncoder.encode("not-a-real-password");
    }

    @Transactional
    public Session register(String email, String password, String displayName) {
        String normalized = normalize(email);
        if (users.existsByEmail(normalized)) {
            throw emailTaken();
        }
        User user;
        try {
            user = users.saveAndFlush(new User(normalized, passwordEncoder.encode(password),
                    displayName.trim(), Role.USER));
        } catch (DataIntegrityViolationException ex) {
            // Two requests registered the same email at the same moment; the unique key caught it.
            throw emailTaken();
        }
        return issueSession(user);
    }

    @Transactional
    public Session login(String email, String password) {
        User user = users.findByEmail(normalize(email)).orElse(null);
        String hash = user == null ? dummyHash : user.getPasswordHash();
        boolean matches = passwordEncoder.matches(password, hash);
        if (user == null || !matches) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }
        return issueSession(user);
    }

    /**
     * Swaps a refresh token for a new access token and a new refresh token (rotation).
     * noRollbackFor: when a stolen, already-used token is replayed we must keep the
     * "revoke every session" update even though we then answer 401.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public Session refresh(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw invalidRefresh();
        }
        Instant now = Instant.now();
        RefreshToken stored = refreshTokens.findByTokenHash(hash(rawRefreshToken)).orElseThrow(this::invalidRefresh);
        if (stored.isRevoked()) {
            refreshTokens.revokeAllForUser(stored.getUserId(), now);
            throw invalidRefresh();
        }
        if (stored.isExpired(now)) {
            throw invalidRefresh();
        }
        User user = users.findById(stored.getUserId()).orElseThrow(this::invalidRefresh);
        stored.revoke(now);
        return issueSession(user);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        refreshTokens.findByTokenHash(hash(rawRefreshToken)).ifPresent(t -> t.revoke(Instant.now()));
    }

    @Transactional(readOnly = true)
    public User getUser(Long id) {
        return users.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "User not found"));
    }

    private Session issueSession(User user) {
        String accessToken = jwtService.createAccessToken(user);
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String rawRefresh = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        long refreshTtl = props.refresh().ttlSeconds();
        refreshTokens.save(new RefreshToken(user.getId(), hash(rawRefresh), Instant.now().plusSeconds(refreshTtl)));
        return new Session(user, accessToken, jwtService.accessTtlSeconds(), rawRefresh, refreshTtl);
    }

    static String hash(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private ApiException emailTaken() {
        return new ApiException(HttpStatus.CONFLICT, "An account with this email already exists");
    }

    private ApiException invalidRefresh() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "Session expired. Please log in again.");
    }
}
