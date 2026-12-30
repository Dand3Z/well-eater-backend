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
import org.testcontainers.utility.DockerImageName;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

/**
 * One MariaDB container, the same version as production, and one application context shared by all integration tests;
 * Ryuk removes the container. MySQLContainer, because the application connects through MySQL Connector/J.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Import(IntegrationTest.FastPasswords.class)
abstract class IntegrationTest {
    static final MySQLContainer DATABASE = new MySQLContainer(
            DockerImageName.parse("mariadb:12.3").asCompatibleSubstituteFor("mysql"))
            .withDatabaseName("well_eater_test");
    static final KeyPair JWT_KEYS = generateKeys();

    static {
        DATABASE.start();
    }

    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) {
        properties.add("database.host", DATABASE::getHost);
        properties.add("database.port", () -> DATABASE.getMappedPort(3306));
        properties.add("database.name", DATABASE::getDatabaseName);
        properties.add("database.username", DATABASE::getUsername);
        properties.add("database.password", DATABASE::getPassword);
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

    static KeyPair generateKeys() {
        try {
            var generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            return generator.generateKeyPair();
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot generate test JWT keys", exception);
        }
    }
}
