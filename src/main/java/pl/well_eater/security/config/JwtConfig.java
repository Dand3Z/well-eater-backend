package pl.well_eater.security.config;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import pl.well_eater.config.JwtProperties;

import java.time.Duration;

/** Tokens are signed and verified by this application only, with one ES256 key pair. */
@Configuration
public class JwtConfig {

    @Bean
    JwtEncoder jwtEncoder(JwtProperties properties) {
        return new NimbusJwtEncoder(keys(publicKey(properties).privateKey(properties.signingKey()).build()));
    }

    @Bean
    JwtDecoder jwtDecoder(JwtProperties properties) {
        DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
        processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.ES256, keys(publicKey(properties).build())));
        // Spring Security checks the time below; this library would check it again with its own tolerance.
        processor.setJWTClaimsSetVerifier((claims, context) -> { });

        NimbusJwtDecoder decoder = new NimbusJwtDecoder(processor);
        // One server issues and verifies tokens, so the default tolerance for clock differences is not needed.
        decoder.setJwtValidator(new JwtTimestampValidator(Duration.ZERO));
        return decoder;
    }

    private static ECKey.Builder publicKey(JwtProperties properties) {
        return new ECKey.Builder(Curve.P_256, properties.verificationKey());
    }

    private static ImmutableJWKSet<SecurityContext> keys(ECKey key) {
        return new ImmutableJWKSet<>(new JWKSet(key));
    }
}
