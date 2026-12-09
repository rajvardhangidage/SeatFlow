package com.seatflow.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * What the browser sees when a service behind the gateway is stopped or too slow: a clear
 * problem+json message with Retry-After, never a stack trace or a bare 500.
 */
@SpringBootTest(properties = "spring.http.clients.read-timeout=1s")
@AutoConfigureMockMvc
class GatewayFailureTests {

    /** Answers, but only after 3 seconds: longer than the 1 second read timeout above. */
    private static final HttpServer SLOW = start();

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                try {
                    Thread.sleep(3_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                byte[] body = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.setExecutor(java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A port nothing listens on: like a stopped container. */
    private static int closedPort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @AfterAll
    static void stop() {
        SLOW.stop(0);
    }

    @DynamicPropertySource
    static void routes(DynamicPropertyRegistry registry) {
        String down = "http://127.0.0.1:" + closedPort();
        registry.add("AUTH_URL", () -> down);
        registry.add("CATALOG_URL", () -> down);
        registry.add("PAYMENT_URL", () -> down);
        registry.add("BOOKING_URL", () -> "http://127.0.0.1:" + SLOW.getAddress().getPort());
    }

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void aStoppedServiceIsA503WithAClearMessage() {
        MvcTestResult result = mvc.get().uri("/api/catalog/zones").exchange();

        assertThat(result).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(MediaType.parseMediaType(result.getResponse().getContentType())
                .isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue();
        assertThat(result).bodyJson().extractingPath("$.detail").asString()
                .contains("catalog").contains("temporarily unavailable");
        assertThat(result.getResponse().getHeader("Retry-After")).isEqualTo("10");
    }

    @Test
    void theMessageNamesTheServiceThatIsDown() {
        assertThat(mvc.post().uri("/api/auth/login").contentType("application/json").content("{}"))
                .hasStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .bodyJson().extractingPath("$.detail").asString().contains("login");
    }

    @Test
    void aServiceThatAnswersTooSlowlyIsA504WithAClearMessage() {
        MvcTestResult result = mvc.get().uri("/api/booking/slots/1/stations").exchange();

        assertThat(result).hasStatus(HttpStatus.GATEWAY_TIMEOUT);
        assertThat(MediaType.parseMediaType(result.getResponse().getContentType())
                .isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue();
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains("booking");
        assertThat(result.getResponse().getHeader("Retry-After")).isEqualTo("10");
    }
}
