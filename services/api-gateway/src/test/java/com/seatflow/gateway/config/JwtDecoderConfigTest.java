package com.seatflow.gateway.config;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.Date;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

class JwtDecoderConfigTest {

    @Test
    void aJwksEndpointThatNeverAnswersFailsTheTokenCheckInsteadOfHanging() throws Exception {
        RSAKey key = new RSAKeyGenerator(2048).keyID("k1").generate();
        SignedJWT token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("k1").build(),
                new JWTClaimsSet.Builder().subject("1").expirationTime(new Date(System.currentTimeMillis() + 60_000)).build());
        token.sign(new RSASSASigner(key));

        // Accepts the connection, then never sends a byte: a hung auth-service.
        try (ServerSocket hung = new ServerSocket(0)) {
            Thread acceptor = Thread.ofVirtual().start(() -> {
                try (Socket ignored = hung.accept()) {
                    Thread.sleep(30_000);
                } catch (Exception e) {
                    // test finished
                }
            });
            JwtDecoder decoder = JwtDecoderConfig.build("http://localhost:" + hung.getLocalPort() + "/.well-known/jwks.json",
                    Duration.ofMillis(500), Duration.ofMillis(500));

            assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                    assertThatThrownBy(() -> decoder.decode(token.serialize())).isInstanceOf(JwtException.class));
            acceptor.interrupt();
        }
    }
}
