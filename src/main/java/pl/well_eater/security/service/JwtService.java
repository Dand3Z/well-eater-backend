package pl.well_eater.security.service;

import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import pl.well_eater.config.JwtProperties;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
@RequiredArgsConstructor
public class JwtService {

    /** The key of the account at the time of login; missing for accounts without a key. */
    public static final String SESSION_KEY = "key";

    private static final JwsHeader HEADER = JwsHeader.with(SignatureAlgorithm.ES256).build();

    private final JwtEncoder encoder;
    private final JwtProperties properties;

    public Jwt issueToken(String username, String sessionKey) {
        // Tokens store whole seconds, so the returned expiration time must not be more precise.
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .subject(username)
                .issuedAt(now)
                .expiresAt(now.plus(properties.expirationTime()));
        if (sessionKey != null) {
            claims.claim(SESSION_KEY, sessionKey);
        }
        return encoder.encode(JwtEncoderParameters.from(HEADER, claims.build()));
    }
}
