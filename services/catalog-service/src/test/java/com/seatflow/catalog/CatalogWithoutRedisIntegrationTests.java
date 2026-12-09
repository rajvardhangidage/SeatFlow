package com.seatflow.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.seatflow.catalog.domain.Zone;
import com.seatflow.catalog.repository.ZoneRepository;
import org.junit.jupiter.api.AfterAll;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalManagementPort;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Redis is only a speed-up. With Redis stopped, browsing, admin edits and the health check must all
 * keep working; only the cache is skipped. This test owns its Redis so it can stop it.
 */
@SpringBootTest(classes = {CatalogServiceApplication.class, CatalogWithoutRedisIntegrationTests.MySqlOnly.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@AutoConfigureMockMvc
class CatalogWithoutRedisIntegrationTests {

    static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7.4.12-alpine")).withExposedPorts(6379);

    static {
        REDIS.start();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class MySqlOnly {
        @Bean
        @ServiceConnection
        MySQLContainer mysqlContainer() {
            return new MySQLContainer(DockerImageName.parse("mysql:8.4.13"));
        }
    }

    @DynamicPropertySource
    static void redis(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @AfterAll
    static void cleanUp() {
        if (REDIS.isRunning()) {
            REDIS.stop();
        }
    }

    @Autowired
    private MockMvcTester mvc;
    @Autowired
    private ZoneRepository zones;
    @LocalManagementPort
    private int managementPort;

    @Test
    void everythingKeepsWorkingWhenRedisGoesDown() throws Exception {
        Zone zone = zones.save(new Zone("No Redis " + System.nanoTime(), "Pune", "Road", "d"));
        assertThat(mvc.get().uri("/api/catalog/zones")).hasStatusOk();   // fills the cache

        REDIS.stop();

        long start = System.nanoTime();
        assertThat(mvc.get().uri("/api/catalog/zones")).hasStatusOk().bodyText().contains(zone.getName());
        assertThat(mvc.get().uri("/api/catalog/zones/" + zone.getId())).hasStatusOk();
        assertThat(mvc.get().uri("/api/catalog/games")).hasStatusOk();
        long tookMs = (System.nanoTime() - start) / 1_000_000;
        assertThat(tookMs).as("a dead Redis costs little time per request").isLessThan(5_000);

        String renamed = "Renamed without Redis " + System.nanoTime();
        assertThat(mvc.put().uri("/api/catalog/admin/zones/" + zone.getId()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + renamed + "\",\"city\":\"Pune\",\"address\":\"Road\",\"description\":\"d\"}")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"))))
                .as("the save works even though clearing the cache fails").hasStatusOk();
        assertThat(mvc.get().uri("/api/catalog/zones/" + zone.getId())).hasStatusOk().bodyText().contains(renamed);

        // Health lives on the management port (as in Compose), so ask it over real HTTP.
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> health = client.send(HttpRequest.newBuilder(
                    URI.create("http://localhost:" + managementPort + "/actuator/health")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(health.statusCode()).as("Redis down does not make this service DOWN").isEqualTo(200);
            assertThat(JsonMapper.shared().readTree(health.body()).path("status").asString()).isEqualTo("UP");
        }
    }
}
