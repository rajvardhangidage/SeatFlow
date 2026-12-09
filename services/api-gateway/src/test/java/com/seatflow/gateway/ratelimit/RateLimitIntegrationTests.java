package com.seatflow.gateway.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MockMvcTester.MockMvcRequestBuilder;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

/** The rate limits from application.yml, with the buckets in a real Redis. */
@SpringBootTest
@AutoConfigureMockMvc
class RateLimitIntegrationTests {

    static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7.4.12-alpine")).withExposedPorts(6379);
    static final AtomicInteger HITS = new AtomicInteger();
    static final HttpServer DOWNSTREAM = startDownstream();
    /** A fresh IP or user per test, so tests never share a bucket. */
    static final AtomicLong IDS = new AtomicLong(1);

    static {
        REDIS.start();
    }

    private static HttpServer startDownstream() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                HITS.incrementAndGet();
                byte[] body = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @AfterAll
    static void stop() {
        DOWNSTREAM.stop(0);
        REDIS.stop();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        String url = "http://127.0.0.1:" + DOWNSTREAM.getAddress().getPort();
        registry.add("AUTH_URL", () -> url);
        registry.add("CATALOG_URL", () -> url);
        registry.add("BOOKING_URL", () -> url);
        registry.add("PAYMENT_URL", () -> url);
        registry.add("gateway.rate-limits.redis.host", REDIS::getHost);
        registry.add("gateway.rate-limits.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private static String newIp() {
        long n = IDS.incrementAndGet();
        return "10.0." + (n / 250) + "." + (n % 250 + 1);
    }

    private String tokenFor(String userId) {
        String token = "token-" + userId;
        when(jwtDecoder.decode(token)).thenReturn(
                Jwt.withTokenValue(token).header("alg", "RS256").subject(userId).build());
        return token;
    }

    private static MockMvcRequestBuilder from(MockMvcRequestBuilder request, String ip) {
        return request.with(r -> {
            r.setRemoteAddr(ip);
            return r;
        });
    }

    private MvcTestResult login(String ip) {
        return from(mvc.post().uri("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"), ip).exchange();
    }

    private MvcTestResult hold(String token) {
        return mvc.post().uri("/api/booking/holds").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{}").exchange();
    }

    @Test
    void theEleventhLoginInAMinuteFromOneIpIsRefusedWithAClearMessage() {
        String ip = newIp();
        for (int i = 0; i < 10; i++) {
            assertThat(login(ip)).hasStatusOk();
        }
        int before = HITS.get();

        MvcTestResult refused = login(ip);

        assertThat(refused).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(refused).bodyJson().extractingPath("$.detail").asString().startsWith("Too many attempts");
        assertThat(Integer.parseInt(refused.getResponse().getHeader("Retry-After"))).isBetween(1, 60);
        assertThat(HITS.get()).as("a refused login never reaches auth-service").isEqualTo(before);
        assertThat(login(newIp())).as("someone else is not affected").hasStatusOk();
    }

    @Test
    void holdsAreCountedPerUserNotPerIp() {
        String first = tokenFor("user-" + IDS.incrementAndGet());
        String second = tokenFor("user-" + IDS.incrementAndGet());
        for (int i = 0; i < 20; i++) {
            assertThat(hold(first)).hasStatusOk();
        }

        assertThat(hold(first)).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(hold(second)).as("another user from the same IP is fine").hasStatusOk();
    }

    @Test
    void payIsLimitedForEveryBookingIdInThePath() {
        String token = tokenFor("payer-" + IDS.incrementAndGet());
        for (int i = 0; i < 10; i++) {
            assertThat(mvc.post().uri("/api/booking/bookings/" + i + "/pay").header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON).content("{}")).hasStatusOk();
        }
        assertThat(mvc.post().uri("/api/booking/bookings/99/pay").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).hasStatus(HttpStatus.TOO_MANY_REQUESTS);
    }

    @Test
    void requestsThatSecurityTurnsAwayAreNotCounted() {
        // Like the real decoder: a token that does not verify is rejected.
        when(jwtDecoder.decode(org.mockito.ArgumentMatchers.startsWith("not-a-valid-token")))
                .thenThrow(new org.springframework.security.oauth2.jwt.BadJwtException("bad signature"));
        for (int i = 0; i < 25; i++) {
            assertThat(hold("not-a-valid-token-" + i)).hasStatus(HttpStatus.UNAUTHORIZED);
        }
        String token = tokenFor("after-401s-" + IDS.incrementAndGet());
        assertThat(hold(token)).hasStatusOk();
    }

    @Test
    void browsingIsNeverLimited() {
        String ip = newIp();
        for (int i = 0; i < 50; i++) {
            assertThat(from(mvc.get().uri("/api/catalog/zones"), ip)).hasStatusOk();
        }
    }
}
