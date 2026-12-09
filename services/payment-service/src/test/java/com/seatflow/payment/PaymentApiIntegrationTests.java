package com.seatflow.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.seatflow.payment.domain.Payment;
import com.seatflow.payment.domain.PaymentStatus;
import com.seatflow.payment.repository.PaymentRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/** The only HTTP API left: users read their own payments. Charging and refunding are Kafka-only now. */
@SpringBootTest
@WithoutKafka
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PaymentApiIntegrationTests {

    @Autowired
    private MockMvcTester mvc;
    @Autowired
    private PaymentRepository payments;

    private void save(long booking, long user) {
        payments.save(new Payment(booking, user, new BigDecimal("250.00"), "UPI", PaymentStatus.SUCCEEDED, null,
                UUID.randomUUID().toString(), "MOCK-X", Instant.now()));
    }

    @Test
    void usersOnlySeeTheirOwnPayments() {
        save(105, 31);
        save(106, 32);

        var mine = assertThat(mvc.get().uri("/api/payment/payments/mine").with(jwt().jwt(j -> j.subject("31"))))
                .hasStatusOk().bodyJson();
        mine.extractingPath("$.length()").isEqualTo(1);
        mine.extractingPath("$[0].bookingId").isEqualTo(105);
        assertThat(mvc.get().uri("/api/payment/payments/mine")).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void theOldInternalHttpEndpointsAreGone() {
        assertThat(mvc.post().uri("/internal/payments")).hasStatus(HttpStatus.UNAUTHORIZED);
    }
}
