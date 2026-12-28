package pl.well_eater;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.User;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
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
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class WellEaterApplicationTests {
    @Container
    static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4")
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
    @Autowired MockMvc mvc;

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

    @ParameterizedTest
    @ValueSource(strings = {"system", "SYSTEM", " system ", "syst\u00e9m", "Admin"})
    void rejectsSignupWithReservedUsername(String username) throws Exception {
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(credentials(username)))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select count(*) from users where username = ?", Integer.class, username)).isZero();
    }

    @Test
    void allowsSignupWithNameThatOnlyContainsReservedWord() throws Exception {
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(credentials("systemowy-jan")))
                .andExpect(status().isCreated());
    }

    @Test
    void onlyAdminCanChangeSystemProductEvenIfSystemAccountExists() throws Exception {
        long foodId = insertFood("system");
        var legacySystemUser = user("system").roles("USER");

        mvc.perform(put("/api/user/food/update/{id}", foodId).with(legacySystemUser)
                .contentType(MediaType.APPLICATION_JSON).content(CHANGED_FOOD)).andExpect(status().isUnauthorized());
        mvc.perform(patch("/api/user/food/to-delete/mark/{id}", foodId).with(legacySystemUser))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select name from foods where id = ? and to_delete = false", String.class, foodId))
                .isEqualTo("Jogurt");

        mvc.perform(put("/api/user/food/update/{id}", foodId).with(user("boss").roles("USER", "ADMIN"))
                .contentType(MediaType.APPLICATION_JSON).content(CHANGED_FOOD)).andExpect(status().isOk());
    }

    @Test
    void userCanStillEditOwnProduct() throws Exception {
        mvc.perform(put("/api/user/food/update/{id}", insertFood("jan")).with(user("jan").roles("USER"))
                .contentType(MediaType.APPLICATION_JSON).content(CHANGED_FOOD)).andExpect(status().isOk());
    }

    @Test
    void answersBrowserPreflightForProtectedEndpointWithoutLogin() throws Exception {
        mvc.perform(options("/api/user/diet-day/get/1")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "authorization"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }

    private static final String CHANGED_FOOD = """
            {"name":"Kefir","category":"MILK","type":"SIMPLE_PRODUCT","unit":"G","kcal":50,"proteins":3,"fats":2,"carbs":5}
            """;

    private static String credentials(String username) {
        return "{\"username\":\"%s\",\"password\":\"test-password\"}".formatted(username);
    }

    private long insertFood(String addedBy) {
        jdbc.update("insert into macronutrients (kcal, proteins, fats, carbs) values (60, 4, 2, 6)");
        Long macroId = jdbc.queryForObject("select max(id) from macronutrients", Long.class);
        jdbc.update("insert into foods (name, category, type, unit, added_by, macronutrients_id) values ('Jogurt', 'MILK', 'SIMPLE_PRODUCT', 'G', ?, ?)", addedBy, macroId);
        return jdbc.queryForObject("select max(id) from foods", Long.class);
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
