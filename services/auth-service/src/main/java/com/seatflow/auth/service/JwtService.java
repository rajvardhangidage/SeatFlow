package com.seatflow.auth.service;

import com.nimbusds.jose.jwk.RSAKey;
import com.seatflow.auth.config.AuthProperties;
import com.seatflow.auth.user.User;
import java.time.Instant;
import java.util.List;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/** Creates signed access tokens. */
@Service
public class JwtService {

    private final JwtEncoder encoder;
    private final RSAKey rsaKey;
    private final AuthProperties props;

    public JwtService(JwtEncoder encoder, RSAKey rsaKey, AuthProperties props) {
        this.encoder = encoder;
        this.rsaKey = rsaKey;
        this.props = props;
    }

    public long accessTtlSeconds() {
        return props.jwt().accessTtlSeconds();
    }

    public String createAccessToken(User user) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(props.jwt().issuer())
                .subject(String.valueOf(user.getId()))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(props.jwt().accessTtlSeconds()))
                .claim("email", user.getEmail())
                .claim("name", user.getDisplayName())
                .claim("roles", List.of(user.getRole().name()))
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).keyId(rsaKey.getKeyID()).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
