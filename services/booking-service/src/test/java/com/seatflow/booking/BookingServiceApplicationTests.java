package com.seatflow.booking;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/**
 * Starts the whole application against a real MySQL (Testcontainers), so Flyway
 * runs and Hibernate validates the schema, then checks the health endpoint.
 */
@SpringBootTest
@WithoutKafka
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class BookingServiceApplicationTests {

    @Autowired
    private MockMvcTester mvc;

    @Test
    void healthEndpointReportsUpIncludingDatabase() {
        var response = assertThat(mvc.get().uri("/actuator/health")).hasStatusOk().bodyJson();
        response.extractingPath("$.status").isEqualTo("UP");
        response.extractingPath("$.components.db.status").isEqualTo("UP");
    }
}
