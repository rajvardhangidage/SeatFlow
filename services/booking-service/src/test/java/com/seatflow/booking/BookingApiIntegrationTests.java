package com.seatflow.booking;

import static com.seatflow.booking.ConcurrencyTestSupport.catalogSlot;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import com.seatflow.booking.client.CatalogClient;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

/** The HTTP layer: who may call what, and that the user id comes from the token. */
@SpringBootTest(properties = "booking.expiry.enabled=false")
@WithoutKafka
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class BookingApiIntegrationTests {

    private static final AtomicLong SLOT_IDS = new AtomicLong(90_000);

    @Autowired
    private MockMvcTester mvc;

    @MockitoBean
    private CatalogClient catalog;

    private long newSlot() {
        long slotId = SLOT_IDS.incrementAndGet();
        when(catalog.fetchSlot(slotId)).thenReturn(catalogSlot(slotId, 3));
        return slotId;
    }

    private static String holdJson(long slotId, String stationIds) {
        return "{\"slotId\":" + slotId + ",\"stationIds\":" + stationIds + "}";
    }

    @Test
    void theFloorPlanIsPublic() {
        long slotId = newSlot();

        var response = assertThat(mvc.get().uri("/api/booking/slots/" + slotId + "/stations"))
                .hasStatusOk().bodyJson();
        response.extractingPath("$.stations.length()").isEqualTo(3);
        response.extractingPath("$.stations[0].state").isEqualTo("AVAILABLE");
    }

    @Test
    void holdingNeedsALogin() {
        long slotId = newSlot();

        assertThat(mvc.post().uri("/api/booking/holds").contentType(MediaType.APPLICATION_JSON)
                .content(holdJson(slotId, "[1]"))).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void aLoggedInUserCanHoldAndTheBookingBelongsToTheTokensUser() {
        long slotId = newSlot();
        var user = jwt().jwt(j -> j.subject("4242"));

        var created = assertThat(mvc.post().uri("/api/booking/holds").contentType(MediaType.APPLICATION_JSON)
                .content(holdJson(slotId, "[1,2]")).with(user)).hasStatus(HttpStatus.CREATED).bodyJson();
        created.extractingPath("$.status").isEqualTo("PENDING_PAYMENT");
        created.extractingPath("$.userId").isEqualTo(4242);
        created.extractingPath("$.totalAmount").isEqualTo(200.0);

        assertThat(mvc.get().uri("/api/booking/bookings").with(user)).hasStatusOk().bodyJson()
                .extractingPath("$[0].slot.gameTitle").isEqualTo("Valorant");
        assertThat(mvc.get().uri("/api/booking/slots/" + slotId + "/stations")).hasStatusOk().bodyJson()
                .extractingPath("$.stations[0].state").isEqualTo("HELD");
    }

    @Test
    void payingReturns202AndTheBookingWaitsForTheAnswer() {
        long slotId = newSlot();
        var user = jwt().jwt(j -> j.subject("51").claim("email", "p@example.com"));
        var created = mvc.post().uri("/api/booking/holds").contentType(MediaType.APPLICATION_JSON)
                .content(holdJson(slotId, "[1]")).with(user).exchange();
        String id = com.jayway.jsonpath.JsonPath.read(
                new String(created.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8),
                "$.id").toString();

        var paid = assertThat(mvc.post().uri("/api/booking/bookings/" + id + "/pay").with(user)
                .contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"UPI\"}"))
                .hasStatus(HttpStatus.ACCEPTED).bodyJson();
        paid.extractingPath("$.status").isEqualTo("PAYMENT_PROCESSING");
    }

    @Test
    void anEmptyStationListIsABadRequest() {
        long slotId = newSlot();

        assertThat(mvc.post().uri("/api/booking/holds").contentType(MediaType.APPLICATION_JSON)
                .content(holdJson(slotId, "[]")).with(jwt().jwt(j -> j.subject("1"))))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void takenStationsAreAConflictForTheSecondUser() {
        long slotId = newSlot();
        var first = jwt().jwt(j -> j.subject("11"));
        var second = jwt().jwt(j -> j.subject("12"));
        assertThat(mvc.post().uri("/api/booking/holds").contentType(MediaType.APPLICATION_JSON)
                .content(holdJson(slotId, "[3]")).with(first)).hasStatus(HttpStatus.CREATED);

        assertThat(mvc.post().uri("/api/booking/holds").contentType(MediaType.APPLICATION_JSON)
                .content(holdJson(slotId, "[3]")).with(second)).hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void someoneElsesBookingIsNotFound() {
        long slotId = newSlot();
        var owner = jwt().jwt(j -> j.subject("21"));
        var other = jwt().jwt(j -> j.subject("22"));
        var created = mvc.post().uri("/api/booking/holds").contentType(MediaType.APPLICATION_JSON)
                .content(holdJson(slotId, "[1]")).with(owner).exchange();
        String id = com.jayway.jsonpath.JsonPath.read(new String(created.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8), "$.id").toString();

        assertThat(mvc.get().uri("/api/booking/bookings/" + id).with(owner)).hasStatusOk();
        assertThat(mvc.get().uri("/api/booking/bookings/" + id).with(other)).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(mvc.post().uri("/api/booking/bookings/" + id + "/cancel").with(other))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    @Test
    void adminEndpointsNeedTheAdminRole() {
        assertThat(mvc.get().uri("/api/booking/admin/bookings")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/api/booking/admin/bookings")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER")))).hasStatus(HttpStatus.FORBIDDEN);
        assertThat(mvc.get().uri("/api/booking/admin/bookings")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))).hasStatusOk();
    }
}
