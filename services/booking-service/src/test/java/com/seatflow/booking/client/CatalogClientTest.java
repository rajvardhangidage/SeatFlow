package com.seatflow.booking.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seatflow.booking.config.ClientProperties;
import com.seatflow.booking.web.ApiException;
import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** The circuit breaker around catalog-service, against a small fake catalog we can make fail. */
class CatalogClientTest {

    enum Mode { OK, ERROR_500, NOT_FOUND, SLOW }

    private static final String SLOT_JSON = """
            {"slotId":1,"zoneId":2,"zoneName":"Zone","gameId":3,"gameTitle":"Game","deviceType":"PC",
             "startTime":"2030-01-01T10:00:00Z","endTime":"2030-01-01T11:00:00Z","status":"OPEN","stations":[]}
            """;

    private final AtomicReference<Mode> mode = new AtomicReference<>(Mode.OK);
    private final AtomicInteger hits = new AtomicInteger();
    private HttpServer catalog;
    private CatalogClient client;

    @BeforeEach
    void start() throws IOException {
        catalog = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        catalog.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        catalog.createContext("/", exchange -> {
            hits.incrementAndGet();
            Mode m = mode.get();
            if (m == Mode.SLOW) {
                try {
                    Thread.sleep(2_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            int status = switch (m) {
                case ERROR_500 -> 500;
                case NOT_FOUND -> 404;
                default -> 200;
            };
            byte[] body = (status == 200 ? SLOT_JSON : "{}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        catalog.start();

        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofMillis(500)).build());
        factory.setReadTimeout(Duration.ofMillis(300));
        RestClient rest = RestClient.builder().baseUrl("http://127.0.0.1:" + catalog.getAddress().getPort())
                .requestFactory(factory).build();
        // Small numbers so the test is quick: judge after 4 calls, open for 1 second, 2 trial calls.
        CircuitBreaker breaker = CatalogClient.circuitBreaker(new ClientProperties.Breaker(10, 4, 50, 1, 2));
        client = new CatalogClient(rest, breaker);
    }

    @AfterEach
    void stop() {
        catalog.stop(0);
    }

    private void failTimes(int n) {
        for (int i = 0; i < n; i++) {
            assertThatThrownBy(() -> client.fetchSlot(1)).isInstanceOfSatisfying(ApiException.class,
                    e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        }
    }

    @Test
    void aHealthyCatalogAnswersNormally() {
        assertThat(client.fetchSlot(1).gameTitle()).isEqualTo("Game");
        assertThat(client.breakerState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void repeatedFailuresOpenTheBreakerAndLaterCallsFailAtOnceWithoutReachingTheCatalog() {
        mode.set(Mode.ERROR_500);
        failTimes(4);
        assertThat(client.breakerState()).isEqualTo(CircuitBreaker.State.OPEN);
        int before = hits.get();

        long start = System.nanoTime();
        failTimes(5);
        long tookMs = (System.nanoTime() - start) / 1_000_000;

        assertThat(hits.get()).as("an open breaker does not call the catalog").isEqualTo(before);
        assertThat(tookMs).as("and answers at once").isLessThan(200);
    }

    @Test
    void timeoutsCountAsFailures() {
        mode.set(Mode.SLOW);
        failTimes(4);
        assertThat(client.breakerState()).isEqualTo(CircuitBreaker.State.OPEN);
    }

    @Test
    void notFoundIsAHealthyAnswerAndNeverOpensTheBreaker() {
        mode.set(Mode.NOT_FOUND);
        for (int i = 0; i < 8; i++) {
            assertThatThrownBy(() -> client.fetchSlot(1)).isInstanceOfSatisfying(ApiException.class,
                    e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        }
        assertThat(client.breakerState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void afterTheOpenPeriodTrialCallsCloseTheBreakerWhenTheCatalogIsBack() throws InterruptedException {
        mode.set(Mode.ERROR_500);
        failTimes(4);
        assertThat(client.breakerState()).isEqualTo(CircuitBreaker.State.OPEN);

        mode.set(Mode.OK);
        Thread.sleep(1_200);   // the open period (1 s in this test) is over

        client.fetchSlot(1);
        client.fetchSlot(1);
        assertThat(client.breakerState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }
}
