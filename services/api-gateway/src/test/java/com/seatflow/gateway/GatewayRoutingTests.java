package com.seatflow.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * A tiny fake "downstream service" stands in for all four services, so we can see which
 * requests the gateway lets through and which it stops.
 */
@SpringBootTest(properties = "management.tracing.export.zipkin.endpoint=http://127.0.0.1:1/api/v2/spans")
@AutoConfigureMockMvc
@AutoConfigureTracing   // tracing fully on, as in Compose (spans go nowhere: nothing listens on port 1)
class GatewayRoutingTests {

    private static final List<String> HITS = new CopyOnWriteArrayList<>();
    private static final List<String> TRACEPARENTS = new CopyOnWriteArrayList<>();
    private static final HttpServer DOWNSTREAM = start();

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                String traceparent = exchange.getRequestHeaders().getFirst("traceparent");
                TRACEPARENTS.add(traceparent == null ? "none" : traceparent);
                HITS.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath()
                        + " auth=" + exchange.getRequestHeaders().getFirst("Authorization"));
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
    }

    @DynamicPropertySource
    static void routes(DynamicPropertyRegistry registry) {
        String url = "http://127.0.0.1:" + DOWNSTREAM.getAddress().getPort();
        registry.add("AUTH_URL", () -> url);
        registry.add("CATALOG_URL", () -> url);
        registry.add("BOOKING_URL", () -> url);
        registry.add("PAYMENT_URL", () -> url);
    }

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @BeforeEach
    void clear() {
        HITS.clear();
        TRACEPARENTS.clear();
    }

    /** Phase 5: the gateway starts the trace and the service behind it continues it. */
    @Test
    void theGatewayStartsATraceAndPassesItOn() {
        assertThat(mvc.get().uri("/api/catalog/zones")).hasStatusOk();

        assertThat(TRACEPARENTS).singleElement().asString().matches("00-[0-9a-f]{32}-[0-9a-f]{16}-01");
    }

    @Test
    void everyAnswerTellsTheBrowserItsTraceIdEvenErrors() {
        var ok = mvc.get().uri("/api/catalog/zones").exchange();
        String traceId = ok.getResponse().getHeader("X-Trace-Id");
        assertThat(traceId).matches("[0-9a-f]{32}");
        assertThat(TRACEPARENTS).singleElement().asString().contains(traceId);

        var refused = mvc.post().uri("/api/booking/holds").contentType("application/json").content("{}").exchange();
        assertThat(refused).hasStatus(401);
        assertThat(refused.getResponse().getHeader("X-Trace-Id")).matches("[0-9a-f]{32}").isNotEqualTo(traceId);
    }

    @Test
    void publicCatalogBrowsingIsForwardedWithoutAToken() {
        assertThat(mvc.get().uri("/api/catalog/zones")).hasStatusOk().bodyJson().extractingPath("$.ok").isEqualTo(true);
        assertThat(HITS).containsExactly("GET /api/catalog/zones auth=null");
    }

    @Test
    void loginAndRegisterArePublic() {
        assertThat(mvc.post().uri("/api/auth/login").contentType("application/json").content("{}")).hasStatusOk();
        assertThat(mvc.post().uri("/api/auth/register").contentType("application/json").content("{}")).hasStatusOk();
        assertThat(HITS).hasSize(2);
    }

    @Test
    void theFloorPlanIsPublicButHoldingIsNot() {
        assertThat(mvc.get().uri("/api/booking/slots/1/stations")).hasStatusOk();
        HITS.clear();

        assertThat(mvc.post().uri("/api/booking/holds").contentType("application/json").content("{}"))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(HITS).as("the request never reached booking-service").isEmpty();
    }

    @Test
    void aTokenOpensProtectedRoutesAndIsPassedOnToTheService() {
        // A real Bearer header goes through the real token filter, so teach the (mocked) decoder this token.
        when(jwtDecoder.decode("abc")).thenReturn(
                Jwt.withTokenValue("abc").header("alg", "RS256").subject("1").build());

        assertThat(mvc.get().uri("/api/booking/bookings").header("Authorization", "Bearer abc")).hasStatusOk();

        assertThat(HITS).containsExactly("GET /api/booking/bookings auth=Bearer abc");
    }

    @Test
    void adminCatalogWritesNeedALogin() {
        assertThat(mvc.post().uri("/api/catalog/admin/zones").contentType("application/json").content("{}"))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(HITS).isEmpty();
    }

    @Test
    void internalEndpointsAreNeverReachableThroughTheGateway() {
        assertThat(mvc.post().uri("/internal/payments").contentType("application/json").content("{}"))
                .hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.post().uri("/internal/payments").contentType("application/json").content("{}")
                .with(jwt())).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(HITS).isEmpty();
    }

    @Test
    void swaggerUiIsPublic() {
        int status = mvc.get().uri("/swagger-ui.html").exchange().getResponse().getStatus();
        assertThat(status).isNotIn(HttpStatus.UNAUTHORIZED.value(), HttpStatus.FORBIDDEN.value());
    }

    @Test
    void corsAllowsTheConfiguredOriginOnly() {
        var allowed = mvc.options().uri("/api/catalog/zones").header("Origin", "http://localhost:5173")
                .header("Access-Control-Request-Method", "GET").exchange();
        assertThat(allowed.getResponse().getHeader("Access-Control-Allow-Origin")).isEqualTo("http://localhost:5173");

        var denied = mvc.options().uri("/api/catalog/zones").header("Origin", "http://evil.example")
                .header("Access-Control-Request-Method", "GET").exchange();
        assertThat(denied.getResponse().getHeader("Access-Control-Allow-Origin")).isNull();
    }
}
