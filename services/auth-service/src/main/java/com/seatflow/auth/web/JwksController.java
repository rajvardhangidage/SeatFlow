package com.seatflow.auth.web;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Publishes the public key. Other services verify access tokens with it. */
@RestController
@Tag(name = "Keys")
public class JwksController {

    private final RSAKey rsaKey;

    public JwksController(RSAKey rsaKey) {
        this.rsaKey = rsaKey;
    }

    @GetMapping("/.well-known/jwks.json")
    @Operation(summary = "JSON Web Key Set with the token signing public key")
    public Map<String, Object> jwks() {
        // toPublicJWK() drops the private parts, so nothing secret can leak here.
        return new JWKSet(rsaKey.toPublicJWK()).toJSONObject();
    }
}
