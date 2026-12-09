package com.seatflow.notification;

import static org.assertj.core.api.Assertions.assertThat;


import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.micrometer.metrics.test.autoconfigure.AutoConfigureMetrics;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A real server: actuator (health, Prometheus) answers on the management port, which Compose does
 * not publish, and never on the normal port.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
// Boot tests switch metric export off by default; this test is about the Prometheus endpoint.
@AutoConfigureMetrics
@WithoutKafka
@Import(TestcontainersConfiguration.class)
class NotificationServiceApplicationTests {

    @LocalServerPort
    private int serverPort;
    @LocalManagementPort
    private int managementPort;

    private static HttpResponse<String> get(int port, String path) throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }

    @Test
    void healthEndpointReportsUpIncludingDatabase() throws Exception {
        HttpResponse<String> response = get(managementPort, "/actuator/health");

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode health = JsonMapper.shared().readTree(response.body());
        assertThat(health.path("status").asString()).isEqualTo("UP");
        assertThat(health.path("components").path("db").path("status").asString()).isEqualTo("UP");
    }

    @Test
    void prometheusMetricsAreOnlyServedOnTheManagementPort() throws Exception {
        HttpResponse<String> metrics = get(managementPort, "/actuator/prometheus");
        assertThat(metrics.statusCode()).isEqualTo(200);
        assertThat(metrics.body()).contains("application=\"notification-service\"");

        HttpResponse<String> onPublicPort = get(serverPort, "/actuator/prometheus");
        assertThat(onPublicPort.statusCode()).isNotEqualTo(200);
        assertThat(onPublicPort.body()).doesNotContain("# HELP");
    }
}
