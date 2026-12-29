package pl.well_eater;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.mysql.MySQLContainer;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

/** One MySQL container and one application context shared by all integration tests; Ryuk removes the container. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Import(IntegrationTest.FastPasswords.class)
abstract class IntegrationTest {
    private static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
            .withDatabaseName("well_eater_test");
    private static final KeyPair JWT_KEYS = generateKeys();

    static {
        MYSQL.start();
    }

    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) {
        properties.add("database.host", MYSQL::getHost);
        properties.add("database.port", () -> MYSQL.getMappedPort(3306));
        properties.add("database.name", MYSQL::getDatabaseName);
        properties.add("database.username", MYSQL::getUsername);
        properties.add("database.password", MYSQL::getPassword);
        properties.add("jwt.public-key", () -> Base64.getEncoder().encodeToString(JWT_KEYS.getPublic().getEncoded()));
        properties.add("jwt.private-key", () -> Base64.getEncoder().encodeToString(JWT_KEYS.getPrivate().getEncoded()));
    }

    /** Real BCrypt with the lowest cost; the default one dominates the test time. */
    @TestConfiguration
    static class FastPasswords {
        @Bean
        @Primary
        PasswordEncoder testPasswordEncoder() {
            return new BCryptPasswordEncoder(4);
        }
    }

    private static KeyPair generateKeys() {
        try {
            var generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            return generator.generateKeyPair();
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot generate test JWT keys", exception);
        }
    }
}
