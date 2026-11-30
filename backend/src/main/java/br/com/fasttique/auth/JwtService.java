package br.com.fasttique.auth;

import br.com.fasttique.auth.domain.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

/**
 * Issues and verifies HS256 JWTs (12 h, no refresh in the MVP — plan.md D12).
 * Claims: {@code sub} (user id), {@code role}, {@code organization_id},
 * {@code display_name} and {@code email}.
 */
@Service
public class JwtService {

    private static final String ISSUER = "fasttique";

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final Duration ttl;

    public JwtService(JwtEncoder encoder,
                      JwtDecoder decoder,
                      @Value("${app.security.jwt-ttl:PT12H}") Duration ttl) {
        this.encoder = encoder;
        this.decoder = decoder;
        this.ttl = ttl;
    }

    public String generateToken(User user) {
        Instant now = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .subject(user.getId().toString())
                .claim("email", user.getEmail())
                .claim("display_name", user.getDisplayName())
                .claim("role", user.getRole().name());

        if (user.getOrganizationId() != null) {
            claims.claim("organization_id", user.getOrganizationId().toString());
        }

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }

    public Jwt decode(String token) {
        return decoder.decode(token);
    }

    public Duration ttl() {
        return ttl;
    }

    public Instant expiresAt() {
        return Instant.now().plus(ttl);
    }
}
