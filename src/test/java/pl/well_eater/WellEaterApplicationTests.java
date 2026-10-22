package pl.well_eater;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.User;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import pl.well_eater.dto.DietDayDTO;
import pl.well_eater.model.MealType;
import pl.well_eater.request.CreateDietDayRequest;
import pl.well_eater.security.service.JwtService;
import pl.well_eater.service.DietDayFacade;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.LocalDate;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
class WellEaterApplicationTests {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.0")
            .withDatabaseName("well_eater_test");
    private static final KeyPair JWT_KEYS = generateKeys();

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
        properties.add("spring.datasource.username", MYSQL::getUsername);
        properties.add("spring.datasource.password", MYSQL::getPassword);
        properties.add("jwt.public-key", () -> Base64.getEncoder().encodeToString(JWT_KEYS.getPublic().getEncoded()));
        properties.add("WELL_EATER_JWT_PRIVATE_KEY", () -> Base64.getEncoder().encodeToString(JWT_KEYS.getPrivate().getEncoded()));
    }

    @Autowired Flyway flyway;
    @Autowired JdbcTemplate jdbc;
    @Autowired DietDayFacade diary;
    @Autowired JwtService jwt;

    @Test
    void migratesEmptyMysqlSchemaAndValidatesIt() {
        flyway.validate();
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(flyway.info().applied()).isNotEmpty();
        assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history where success = false", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select database()", String.class)).isEqualTo("well_eater_test");
    }

    @Test
    void persistsCompleteDayAndReadsItBackFromDatabase() {
        var user = User.withUsername("integration-user").password("unused").roles("USER").build();
        var date = LocalDate.of(2026, 10, 21);
        DietDayDTO created = diary.createDietDay(new CreateDietDayRequest(date), user);
        try {
            assertThat(jdbc.queryForObject("select count(*) from meals where diet_day_id = ?", Integer.class, created.getDietDayId()))
                    .isEqualTo(MealType.values().length);
            DietDayDTO loaded = diary.getDietDay(created.getDietDayId(), user);
            assertThat(loaded.getDate()).isEqualTo(date);
            assertThat(loaded.getUsername()).isEqualTo(user.getUsername());
            assertThat(loaded.getMeals()).extracting(meal -> meal.getMealType())
                    .containsExactlyInAnyOrder(MealType.values());
            assertThat(loaded.getMeals()).allSatisfy(meal -> assertThat(meal.getFoods()).isEmpty());
        } finally {
            diary.deleteDietDay(created.getDietDayId(), user);
        }
    }

    @Test
    void signsAndVerifiesJwtWithIndependentTestKeys() {
        var user = User.withUsername("jwt-test-user").password("unused").roles("USER").build();
        assertThat(jwt.validateToken(jwt.generateToken(user.getUsername()), user)).isTrue();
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
