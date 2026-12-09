package com.seatflow.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** The whole auth flow against a real MySQL, through the real security filter chain. */
@SpringBootTest(properties = {
        "auth.admin.email=admin@seatflow.test",
        "auth.admin.password=AdminPass123!"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuthFlowIntegrationTests {

    @Autowired
    private MockMvcTester mvc;

    private MvcTestResult post(String uri, String json, Cookie... cookies) {
        var request = mvc.post().uri(uri).contentType(MediaType.APPLICATION_JSON).content(json);
        // MockMvc rejects an empty cookie list, so only add cookies when there are some.
        if (cookies.length > 0) {
            request.cookie(cookies);
        }
        return request.exchange();
    }

    private static String registerJson(String email) {
        return "{\"email\":\"" + email + "\",\"password\":\"Passw0rd!!\",\"displayName\":\"Test Player\"}";
    }

    @Test
    void registerThenCallMeWithTheAccessToken() {
        String email = "player" + System.nanoTime() + "@example.com";

        MvcTestResult registered = post("/api/auth/register", registerJson(email));

        assertThat(registered).hasStatus(HttpStatus.CREATED);
        String token = JsonPath.read(new String(registered.getResponse().getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8), "$.accessToken");
        Cookie refresh = registered.getResponse().getCookie("refresh_token");
        assertThat(refresh).isNotNull();
        assertThat(refresh.isHttpOnly()).as("JavaScript must not be able to read the refresh token").isTrue();
        assertThat(refresh.getPath()).isEqualTo("/api/auth");

        assertThat(mvc.get().uri("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .hasStatusOk().bodyJson().extractingPath("$.email").isEqualTo(email);
    }

    @Test
    void meWithoutATokenIsUnauthorizedAsProblemJson() {
        MvcTestResult result = mvc.get().uri("/api/auth/me").exchange();
        assertThat(result).hasStatus(HttpStatus.UNAUTHORIZED);
        // The servlet container appends ";charset=UTF-8"; the media type is what matters.
        MediaType type = MediaType.parseMediaType(result.getResponse().getContentType());
        assertThat(type.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).as("content type " + type).isTrue();
    }

    @Test
    void registeringTheSameEmailTwiceIsAConflict() {
        String email = "dup" + System.nanoTime() + "@example.com";
        assertThat(post("/api/auth/register", registerJson(email))).hasStatus(HttpStatus.CREATED);

        assertThat(post("/api/auth/register", registerJson(email.toUpperCase())))
                .hasStatus(HttpStatus.CONFLICT);
    }

    @Test
    void invalidInputIsABadRequest() {
        assertThat(post("/api/auth/register",
                "{\"email\":\"not-an-email\",\"password\":\"short\",\"displayName\":\"\"}"))
                .hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void loginWithAWrongPasswordIsUnauthorized() {
        String email = "login" + System.nanoTime() + "@example.com";
        post("/api/auth/register", registerJson(email));

        assertThat(post("/api/auth/login", "{\"email\":\"" + email + "\",\"password\":\"wrong-password\"}"))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void refreshTokensAreSingleUseAndReplayEndsTheSession() {
        String email = "refresh" + System.nanoTime() + "@example.com";
        Cookie first = post("/api/auth/register", registerJson(email)).getResponse().getCookie("refresh_token");

        MvcTestResult rotated = post("/api/auth/refresh", "{}", first);
        assertThat(rotated).hasStatusOk();
        Cookie second = rotated.getResponse().getCookie("refresh_token");
        assertThat(second).isNotNull();
        assertThat(second.getValue()).isNotEqualTo(first.getValue());

        // Replaying the first token looks like theft, so it fails AND kills the newer token too.
        assertThat(post("/api/auth/refresh", "{}", first)).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(post("/api/auth/refresh", "{}", second)).hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void theSeededAdminCanLogInAndHasTheAdminRole() {
        MvcTestResult login = post("/api/auth/login",
                "{\"email\":\"admin@seatflow.test\",\"password\":\"AdminPass123!\"}");

        assertThat(login).hasStatusOk().bodyJson().extractingPath("$.user.role").isEqualTo("ADMIN");
    }

    @Test
    void jwksPublishesAPublicKeyWithoutPrivateParts() {
        assertThat(mvc.get().uri("/.well-known/jwks.json")).hasStatusOk().bodyJson()
                .extractingPath("$.keys[0].kty").isEqualTo("RSA");
        String body = new String(mvc.get().uri("/.well-known/jwks.json").exchange().getResponse()
                .getContentAsByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        assertThat(body).doesNotContain("\"d\"").doesNotContain("\"p\"").doesNotContain("\"q\"");
    }
}
