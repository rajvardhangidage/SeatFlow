package com.seatflow.auth.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.seatflow.auth.config.AuthProperties;
import com.seatflow.auth.user.Role;
import com.seatflow.auth.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.util.ReflectionTestUtils;

class JwtServiceTest {

    private static AuthProperties props() {
        return new AuthProperties(
                new AuthProperties.Jwt("seatflow-auth", 900, ""),
                new AuthProperties.Refresh(604800),
                new AuthProperties.Cookie(false),
                new AuthProperties.Admin("", ""));
    }

    @Test
    void accessTokenCarriesUserDetailsAndVerifiesWithOnlyThePublicKey() throws Exception {
        RSAKey key = new RSAKeyGenerator(2048)
                .keyUse(KeyUse.SIGNATURE).algorithm(JWSAlgorithm.RS256).keyIDFromThumbprint(true).generate();
        JwtService service = new JwtService(
                new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key))), key, props());
        User admin = new User("boss@example.com", "hash", "The Boss", Role.ADMIN);
        ReflectionTestUtils.setField(admin, "id", 7L);

        String token = service.createAccessToken(admin);

        // A decoder that only knows the PUBLIC key must accept it: this is what other services do.
        Jwt jwt = NimbusJwtDecoder.withPublicKey(key.toRSAPublicKey()).build().decode(token);
        assertThat(jwt.getSubject()).isEqualTo("7");
        // getIssuer() converts to a URL and "seatflow-auth" is not one, so read the raw claim.
        assertThat(jwt.getClaimAsString("iss")).isEqualTo("seatflow-auth");
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("ADMIN");
        assertThat(jwt.getClaimAsString("email")).isEqualTo("boss@example.com");
        assertThat(jwt.getExpiresAt()).isAfter(jwt.getIssuedAt());
        assertThat(jwt.getHeaders()).containsEntry("kid", key.getKeyID());
    }

    @Test
    void tokenSignedByAnotherKeyIsRejected() throws Exception {
        RSAKey signer = new RSAKeyGenerator(2048).keyIDFromThumbprint(true).generate();
        RSAKey other = new RSAKeyGenerator(2048).keyIDFromThumbprint(true).generate();
        JwtService service = new JwtService(
                new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(signer))), signer, props());
        User user = new User("a@example.com", "hash", "A", Role.USER);
        ReflectionTestUtils.setField(user, "id", 1L);

        String token = service.createAccessToken(user);

        var decoder = NimbusJwtDecoder.withPublicKey(other.toRSAPublicKey()).build();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(org.springframework.security.oauth2.jwt.JwtException.class);
    }
}
