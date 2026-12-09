package com.seatflow.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * Phase 5 rule: no emails, passwords or tokens in logs. Captures everything auth-service prints,
 * from startup (which seeds the admin) through register, login, a wrong password and a refresh.
 */
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(properties = {
        "auth.admin.email=hygiene-admin@seatflow.test",
        "auth.admin.password=HygieneAdmin123!",
        "logging.level.com.seatflow=DEBUG"   // even the chattiest level of our own code
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class LogHygieneIntegrationTests {

    private static final String PASSWORD = "Hygiene-Passw0rd!";

    @Autowired
    private MockMvcTester mvc;

    private MvcTestResult post(String path, String json, Cookie... cookies) {
        var request = mvc.post().uri(path).contentType(MediaType.APPLICATION_JSON).content(json);
        if (cookies.length > 0) {
            request = request.cookie(cookies);
        }
        return request.exchange();
    }

    @Test
    void noEmailPasswordOrTokenEverReachesTheLogs(CapturedOutput output) throws Exception {
        String email = "secret-player" + System.nanoTime() + "@example.com";
        MvcTestResult registered = post("/api/auth/register",
                "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\",\"displayName\":\"Hy Giene\"}");
        String accessToken = JsonPath.read(registered.getResponse().getContentAsString(StandardCharsets.UTF_8), "$.accessToken");
        Cookie refresh = registered.getResponse().getCookie("refresh_token");

        post("/api/auth/login", "{\"email\":\"" + email + "\",\"password\":\"wrong-" + PASSWORD + "\"}");
        post("/api/auth/login", "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}");
        mvc.get().uri("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken).exchange();
        post("/api/auth/refresh", "{}", refresh);

        String logs = output.getAll();
        assertThat(logs).as("the admin seed ran and was logged").contains("Created admin user with id");
        assertThat(logs).doesNotContain("hygiene-admin@seatflow.test", "HygieneAdmin123!")
                .doesNotContain(email, PASSWORD)
                .doesNotContain(accessToken, refresh.getValue())
                .doesNotContain("Bearer ");
    }
}
