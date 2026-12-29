package pl.well_eater.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Loads the real application*.yml files, without a database. */
class ConfigurationCheckTest {
    private static final KeyPair KEYS = keys("secp256r1");
    private static final String LEAKED_PUBLIC_KEY =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEh+rjdJXaMWbLxGCAjCiyahNjRr72VQQeIUVKMGRbUpwATSr6zYxBQlkIWskdmFgRkvGNp89Z/zmKF6ncch7v6w==";

    @Test
    void acceptsCompleteProductionConfiguration() {
        assertThat(failure("prod", Map.of())).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"WELL_EATER_DATABASE_HOST", "WELL_EATER_DATABASE_PORT", "WELL_EATER_DATABASE",
            "WELL_EATER_DATABASE_USER", "WELL_EATER_DATABASE_PASSWORD", "WELL_EATER_JWT_PRIVATE_KEY",
            "WELL_EATER_JWT_PUBLIC_KEY", "WELL_EATER_CORS_ALLOWED_ORIGINS"})
    void namesMissingVariable(String variable) {
        assertThat(failure("prod", Map.of(variable, ""))).contains(variable + " is not set");
        assertThat(failure("", Map.of(variable, ""))).contains(variable + " is not set");
    }

    @Test
    void reportsAllProblemsAtOnce() {
        assertThat(failure("prod", Map.of("WELL_EATER_DATABASE_HOST", "", "WELL_EATER_JWT_PRIVATE_KEY", "",
                "WELL_EATER_CORS_ALLOWED_ORIGINS", "")))
                .contains("WELL_EATER_DATABASE_HOST", "WELL_EATER_JWT_PRIVATE_KEY", "WELL_EATER_CORS_ALLOWED_ORIGINS");
    }

    @Test
    void rejectsMalformedKeysWithoutPrintingThem() {
        assertThat(failure("prod", Map.of("WELL_EATER_JWT_PRIVATE_KEY", "secret-text")))
                .contains("WELL_EATER_JWT_PRIVATE_KEY is not a Base64").doesNotContain("secret-text");
        assertThat(failure("prod", Map.of("WELL_EATER_JWT_PUBLIC_KEY", "AAAA")))
                .contains("WELL_EATER_JWT_PUBLIC_KEY is not a Base64").doesNotContain("AAAA");
    }

    @Test
    void rejectsKeysForOtherCurve() {
        KeyPair other = keys("secp384r1");
        assertThat(failure("prod", Map.of("WELL_EATER_JWT_PRIVATE_KEY", encode(other.getPrivate().getEncoded()),
                "WELL_EATER_JWT_PUBLIC_KEY", encode(other.getPublic().getEncoded())))).contains("P-256");
    }

    @Test
    void rejectsKeysThatAreNotPair() {
        String otherPublic = encode(keys("secp256r1").getPublic().getEncoded());
        assertThat(failure("prod", Map.of("WELL_EATER_JWT_PUBLIC_KEY", otherPublic))).contains("are not a pair");
        assertThat(failure("prod", Map.of("jwt.public-key", otherPublic))).contains("are not a pair", "JWT_PUBLICKEY");
    }

    @Test
    void rejectsLeakedKeyInEveryProfile() {
        assertThat(failure("prod", Map.of("WELL_EATER_JWT_PUBLIC_KEY", LEAKED_PUBLIC_KEY))).contains("leaked");
        assertThat(failure("local", Map.of("WELL_EATER_JWT_PUBLIC_KEY", LEAKED_PUBLIC_KEY))).contains("leaked");
    }

    @ParameterizedTest
    @ValueSource(strings = {"rootroot", "local-well-eater"})
    void rejectsPasswordPublishedInRepositoryOutsideLocalProfile(String password) {
        assertThat(failure("prod", Map.of("WELL_EATER_DATABASE_PASSWORD", password)))
                .contains("default password").doesNotContain(password);
        assertThat(failure("", Map.of("WELL_EATER_DATABASE_PASSWORD", password))).contains("default password");
        assertThat(failure("local", Map.of("WELL_EATER_DATABASE_PASSWORD", password))).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"*", "https://*.example.com", "https://example.com/", "https://example.com/app", "example.com",
            "https://ok.example,http://example.com"})
    void rejectsUnsafeOrMalformedOrigins(String origins) {
        assertThat(failure("prod", Map.of("WELL_EATER_CORS_ALLOWED_ORIGINS", origins))).contains("WELL_EATER_CORS_ALLOWED_ORIGINS contains");
    }

    @Test
    void acceptsSeveralOrigins() {
        assertThat(failure("prod", Map.of("WELL_EATER_CORS_ALLOWED_ORIGINS", "https://a.example, https://b.example:8443"))).isNull();
    }

    @Test
    void localProfileNeedsOnlyKeys() {
        assertThat(run("local", Map.of("WELL_EATER_JWT_PRIVATE_KEY", encode(KEYS.getPrivate().getEncoded()),
                "WELL_EATER_JWT_PUBLIC_KEY", encode(KEYS.getPublic().getEncoded())))).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod,local", "local,prod"})
    void rejectsProductionAndLocalProfilesTogether(String profiles) {
        assertThat(failure(profiles, Map.of())).contains("cannot be active together");
    }

    @Test
    void acceptsInitialAdmin() {
        assertThat(failure("prod", admin("admin", "long-enough-password"))).isNull();
    }

    @Test
    void rejectsIncompleteOrWeakInitialAdmin() {
        assertThat(failure("prod", admin("boss", ""))).contains("must be set together");
        assertThat(failure("prod", admin("", "long-enough-password"))).contains("must be set together");
        assertThat(failure("prod", admin("boss", "short-pass"))).contains("at least 12").doesNotContain("short-pass");
        assertThat(failure("prod", admin("boss", "ż".repeat(37)))).contains("at most 72");
        assertThat(failure("prod", admin("System", "long-enough-password"))).contains("must not be 'system'");
    }

    @Test
    void checksNameOfClientAddressHeader() {
        assertThat(failure("prod", Map.of("WELL_EATER_CLIENT_IP_HEADER", "CF-Connecting-IP"))).isNull();
        assertThat(failure("prod", Map.of("WELL_EATER_CLIENT_IP_HEADER", "CF Connecting: IP"))).contains("WELL_EATER_CLIENT_IP_HEADER");
        assertThat(failure("prod", Map.of("WELL_EATER_CLIENT_IP_HEADER", "X-Forwarded-For"))).contains("single address");
    }

    private static Map<String, String> admin(String username, String password) {
        return Map.of("WELL_EATER_ADMIN_USERNAME", username, "WELL_EATER_ADMIN_PASSWORD", password);
    }

    @Test
    void neverExposesSecretsInText() {
        String privateKey = encode(KEYS.getPrivate().getEncoded());
        assertThat(new JwtProperties(privateKey, "public", null).toString()).doesNotContain(privateKey);
        assertThat(new DatabaseProperties("h", "1", "n", "u", "top-secret", false).toString()).doesNotContain("top-secret");
        assertThat(new InitialAdminProperties("boss", "top-secret").toString()).doesNotContain("top-secret");
    }

    /** Changes a correct configuration, then checks it. */
    private static String failure(String profiles, Map<String, String> changes) {
        Map<String, String> values = new HashMap<>(Map.of(
                "WELL_EATER_DATABASE_HOST", "db.example",
                "WELL_EATER_DATABASE_PORT", "3306",
                "WELL_EATER_DATABASE", "well_eater",
                "WELL_EATER_DATABASE_USER", "app",
                "WELL_EATER_DATABASE_PASSWORD", "a-private-password",
                "WELL_EATER_JWT_PRIVATE_KEY", encode(KEYS.getPrivate().getEncoded()),
                "WELL_EATER_JWT_PUBLIC_KEY", encode(KEYS.getPublic().getEncoded()),
                "WELL_EATER_CORS_ALLOWED_ORIGINS", "https://example.com"));
        values.putAll(changes);
        return run(profiles, values);
    }

    /** Starts only the configuration check; returns its message, or null when the configuration is accepted. */
    private static String run(String profiles, Map<String, String> values) {
        String[] message = new String[1];
        new ApplicationContextRunner()
                .withPropertyValues(values.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).toArray(String[]::new))
                .withPropertyValues("spring.profiles.active=" + profiles)
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withUserConfiguration(ConfigurationCheck.class)
                .run(context -> {
                    if (context.getStartupFailure() != null) {
                        assertThat(context.getStartupFailure()).isInstanceOf(InvalidConfigurationException.class);
                        message[0] = context.getStartupFailure().getMessage();
                    }
                });
        return message[0];
    }

    private static String encode(byte[] key) {
        return Base64.getEncoder().encodeToString(key);
    }

    private static KeyPair keys(String curve) {
        try {
            var generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec(curve));
            return generator.generateKeyPair();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
