package pl.well_eater;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import pl.well_eater.security.model.UserEntity;
import pl.well_eater.security.service.UserService;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.Signature;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.PATCH;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

/**
 * Current HTTP contract, checked over a real connection with real tokens.
 * Errors follow ADR 0001 in the frontend repository.
 */
class ApiTest extends IntegrationTest {
    private static final String PASSWORD = "test-password";
    private static final ExecutorService THREADS = Executors.newFixedThreadPool(6);
    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    enum Access { PUBLIC, USER, ADMIN }

    record Endpoint(HttpMethod method, String path, Access access) {
        String key() {
            return method + " " + path;
        }
    }

    private static final List<Endpoint> ENDPOINTS = List.of(
            new Endpoint(POST, "/api/auth/signup", Access.PUBLIC),
            new Endpoint(POST, "/api/auth/login", Access.PUBLIC),
            new Endpoint(GET, "/api/user/food/search/by-text", Access.PUBLIC),
            new Endpoint(GET, "/api/user/food/search/by-type", Access.PUBLIC),
            new Endpoint(GET, "/api/user/food/search/by-category", Access.PUBLIC),
            new Endpoint(GET, "/api/user/food/search/by-category-and-type", Access.PUBLIC),
            new Endpoint(GET, "/api/user/food/search/created-by-me", Access.USER),
            new Endpoint(GET, "/api/user/food/get-all", Access.USER),
            new Endpoint(GET, "/api/user/food/get/{foodId}", Access.USER),
            new Endpoint(POST, "/api/user/food/create", Access.USER),
            new Endpoint(PUT, "/api/user/food/update/{foodId}", Access.USER),
            new Endpoint(PATCH, "/api/user/food/to-delete/mark/{foodId}", Access.USER),
            new Endpoint(POST, "/api/user/account/change-password", Access.USER),
            new Endpoint(POST, "/api/user/account/delete", Access.USER),
            new Endpoint(POST, "/api/user/diet-day/create", Access.USER),
            new Endpoint(GET, "/api/user/diet-day/get/{dietDayId}", Access.USER),
            new Endpoint(GET, "/api/user/diet-day/get/{dietDayId}/stats", Access.USER),
            new Endpoint(GET, "/api/user/diet-day/get/by-date", Access.USER),
            new Endpoint(GET, "/api/user/diet-day/get/by-date/stats", Access.USER),
            new Endpoint(DELETE, "/api/user/diet-day/delete/{dietDayId}", Access.USER),
            new Endpoint(POST, "/api/user/meal/add-food", Access.USER),
            new Endpoint(PATCH, "/api/user/meal/edit-food/{mealFoodId}", Access.USER),
            new Endpoint(DELETE, "/api/user/meal/delete-food/{mealFoodId}", Access.USER),
            new Endpoint(GET, "/api/user/meal/get/{mealId}", Access.USER),
            new Endpoint(GET, "/api/admin/food/get-all-to-delete", Access.ADMIN),
            new Endpoint(PUT, "/api/admin/food/to-delete/unmark/{foodId}", Access.ADMIN),
            new Endpoint(DELETE, "/api/admin/food/delete/{foodId}", Access.ADMIN));

    @Autowired TestRestTemplate http;
    @Autowired UserService users;
    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mappings;

    private String anna;
    private String annaToken;
    private String bartekToken;
    private String adminToken;

    @BeforeEach
    void createAccounts() {
        anna = unique("anna");
        annaToken = signUpAndLogIn(anna);
        bartekToken = signUpAndLogIn(unique("bartek"));
        var admin = new UserEntity();
        admin.setUsername(unique("boss"));
        admin.setPassword(PASSWORD);
        users.signUpAdmin(admin);
        adminToken = logIn(admin.getUsername()).getBody().get("token").asText();
    }

    // --- access rules -------------------------------------------------------------------------

    @Test
    void everyEndpointHasDeclaredAccessRule() {
        var actual = new TreeSet<String>();
        mappings.getHandlerMethods().forEach((info, handler) -> {
            if (handler.getBeanType().getPackageName().startsWith("pl.well_eater")) {
                info.getMethodsCondition().getMethods().forEach(method ->
                        info.getPatternValues().forEach(path -> actual.add(method + " " + path)));
            }
        });
        assertThat(actual).containsExactlyInAnyOrderElementsOf(ENDPOINTS.stream().map(Endpoint::key).toList());
    }

    static Stream<Endpoint> protectedEndpoints() {
        return ENDPOINTS.stream().filter(endpoint -> endpoint.access() != Access.PUBLIC);
    }

    static Stream<Endpoint> adminEndpoints() {
        return ENDPOINTS.stream().filter(endpoint -> endpoint.access() == Access.ADMIN);
    }

    @ParameterizedTest
    @MethodSource("protectedEndpoints")
    void guestIsRejected(Endpoint endpoint) {
        assertProblem(callWithExampleData(endpoint, null), 401, "AUTHENTICATION_REQUIRED");
    }

    @ParameterizedTest
    @MethodSource("adminEndpoints")
    void regularUserIsRejectedFromAdministration(Endpoint endpoint) {
        assertProblem(callWithExampleData(endpoint, annaToken), 403, "ACCESS_DENIED");
    }

    @Test
    void addressesOutsideTheListAreClosedForEveryone() {
        for (String path : List.of("/api/auth/unknown", "/api/user/food/search/unknown", "/unknown", "/error", "/logout")) {
            assertProblem(call(GET, path, null, null), 401, "AUTHENTICATION_REQUIRED");
        }
        assertProblem(call(DELETE, "/api/user/food/search/by-text", null, null), 401, "AUTHENTICATION_REQUIRED");
        assertProblem(call(GET, "/unknown", null, adminToken), 403, "ACCESS_DENIED");
        assertProblem(call(GET, "/api/user/unknown", null, annaToken), 404, "RESOURCE_NOT_FOUND");
    }

    @Test
    void passwordCannotReplaceToken() {
        var headers = new HttpHeaders();
        headers.setBasicAuth(anna, PASSWORD);
        var response = http.exchange("/api/user/food/get-all", GET, new HttpEntity<>(headers), JsonNode.class);
        assertProblem(response, 401, "AUTHENTICATION_REQUIRED");
    }

    @Test
    void damagedTokenIsRejected() {
        String tampered = annaToken.substring(0, annaToken.lastIndexOf('.') + 1) + bartekToken.substring(bartekToken.lastIndexOf('.') + 1);
        assertProblem(call(GET, "/api/user/food/get-all", null, tampered), 401, "INVALID_TOKEN");
        assertProblem(call(GET, "/api/user/food/get-all", null, "not-a-token"), 401, "INVALID_TOKEN");
    }

    @Test
    void loginReturnsExpirationTimeEqualToTheOneInToken() throws Exception {
        var before = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        var login = logIn(anna).getBody();
        var claims = new ObjectMapper().readTree(Base64.getUrlDecoder().decode(login.get("token").asText().split("\\.")[1]));

        assertThat(login.get("expiresAt").asText()).matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\dZ");
        var expiresAt = Instant.parse(login.get("expiresAt").asText());
        assertThat(expiresAt.getEpochSecond()).isEqualTo(claims.get("exp").asLong());
        assertThat(expiresAt).isBetween(before.plus(12, ChronoUnit.HOURS), Instant.now().plus(12, ChronoUnit.HOURS));
        assertThat(claims.get("sub").asText()).isEqualTo(anna);
    }

    @Test
    void loginWithDifferentLetterCaseGivesWorkingToken() {
        String token = logIn(anna.toUpperCase()).getBody().get("token").asText();
        var created = call(POST, "/api/user/food/create", food("Twarozek", 1), token);
        assertStatus(created, 201);
        assertThat(authorOf(created.getBody().get("id").asLong())).isEqualTo(anna);
    }

    /** Header and claims written by version 1.0, so that its sessions survive the upgrade. */
    @Test
    void tokenIssuedByPreviousVersionStillWorks() throws Exception {
        jdbc.update("update users set session_key = null where username = ?", anna);
        assertStatus(callWithToken(token("{\"alg\":\"ES256\"}", anna, 60, JWT_KEYS.getPrivate())), 200);
    }

    @Test
    void expiredForeignAndForgedTokensAreRejected() throws Exception {
        String es256 = "{\"alg\":\"ES256\"}";
        var publicKey = JWT_KEYS.getPublic().getEncoded();
        String hmacInput = encode("{\"alg\":\"HS256\"}".getBytes()) + "." + claims(anna, 60);
        var hmac = Mac.getInstance("HmacSHA256");
        hmac.init(new SecretKeySpec(publicKey, "HmacSHA256"));

        var rejected = new ArrayList<ResponseEntity<JsonNode>>();
        for (String token : List.of(
                token(es256, anna, -1, JWT_KEYS.getPrivate()),
                token(es256, anna, 60, generateKeys().getPrivate()),
                encode("{\"alg\":\"none\"}".getBytes()) + "." + claims(anna, 60) + ".",
                hmacInput + "." + encode(hmac.doFinal(hmacInput.getBytes())),
                "", "null")) {
            var response = callWithToken(token);
            assertProblem(response, 401, "INVALID_TOKEN");
            assertThat(response.getHeaders().get("WWW-Authenticate")).containsExactly("Bearer");
            rejected.add(response);
        }
        assertThat(rejected).extracting(response -> response.getBody().get("detail")).containsOnly(rejected.get(0).getBody().get("detail"));
    }

    @Test
    void deletedAccountAndRemovedRoleLoseAccessImmediately() {
        jdbc.update("update users set roles = 'ROLE_USER' where roles like '%ROLE_ADMIN%'");
        assertProblem(call(GET, "/api/admin/food/get-all-to-delete", null, adminToken), 403, "ACCESS_DENIED");

        jdbc.update("delete from users where username = ?", anna);
        assertProblem(callWithToken(annaToken), 401, "INVALID_TOKEN");
    }

    // --- accounts -----------------------------------------------------------------------------

    @Test
    void newAccountIsRegularUserAndPasswordIsHashed() {
        var login = logIn(anna);
        assertStatus(login, 200);
        assertThat(login.getBody().get("roles")).extracting(JsonNode::asText).containsExactly("ROLE_USER");
        assertThat(jdbc.queryForObject("select password from users where username = ?", String.class, anna))
                .startsWith("$2").doesNotContain(PASSWORD);
    }

    @Test
    void signupRejectsTakenNameAndBlankData() {
        assertProblem(signUp(anna, PASSWORD), 409, "USERNAME_TAKEN");

        var blank = call(POST, "/api/auth/signup", Map.of("username", " ", "password", ""), null);
        assertProblem(blank, 400, "VALIDATION_FAILED");
        assertThat(blank.getBody().get("fieldErrors")).extracting(error -> error.get("field").asText() + " " + error.get("code").asText())
                .containsExactlyInAnyOrder("username REQUIRED", "password REQUIRED");
    }

    @ParameterizedTest
    @CsvSource({"anna, test-password, username TOO_SHORT", "'  anna  ', test-password, username TOO_SHORT",
            "x51, test-password, username TOO_LONG", "nowakonto, 1234567, password TOO_SHORT",
            "nowakonto, x73, password TOO_LONG", "nowakonto, ą37, password TOO_LONG"})
    void newAccountMustFollowLengthRules(String username, String password, String expected) {
        var response = signUp(repeated(username), repeated(password));
        assertProblem(response, 400, "VALIDATION_FAILED");
        assertThat(fieldErrors(response)).containsExactly(expected);
        assertThat(response.toString()).doesNotContain(repeated(password));
    }

    @ParameterizedTest
    @CsvSource({"x5, x8", "x50, x72", "ż50, ą36"})
    void newAccountCanUseShortestAndLongestValues(String username, String password) {
        assertStatus(signUp(repeated(username), repeated(password)), 201);
        assertStatus(logIn(repeated(username), repeated(password)), 200);
        jdbc.update("delete from users where username = ?", repeated(username));
    }

    /** "x51" means 51 letters x; other values stay unchanged. */
    private static String repeated(String value) {
        return value.matches("[xąż]\\d+") ? value.substring(0, 1).repeat(Integer.parseInt(value.substring(1))) : value;
    }

    @Test
    void nameIsStoredInLowerCaseWithoutOuterSpaces() {
        String name = unique("Żaneta");
        assertStatus(signUp("  " + name + " ", PASSWORD), 201);
        assertThat(jdbc.queryForList("select username from users where username = ?", String.class, name)).containsExactly(name.toLowerCase());
        assertProblem(signUp(name.toUpperCase(), PASSWORD), 409, "USERNAME_TAKEN");
        assertStatus(logIn(" " + name.toUpperCase()), 200);
    }

    @Test
    void existingAccountWithOldShortOrVeryLongPasswordStillLogsIn() {
        for (String password : List.of("abc", "x".repeat(100))) {
            String name = unique("ola");
            jdbc.update("insert into users (username, password, roles) values (?, ?, 'ROLE_USER')", name,
                    BCrypt.hashpw(password.substring(0, Math.min(72, password.length())), BCrypt.gensalt(4)));
            assertStatus(logIn(name, password), 200);
        }
    }

    @Test
    void simultaneousSignupsCreateOneAccount() {
        String name = unique("rownolegly");
        var responses = IntStream.range(0, 4).parallel().mapToObj(i -> signUp(name, PASSWORD)).toList();

        assertThat(responses).filteredOn(response -> response.getStatusCode().value() == 201).hasSize(1);
        assertThat(responses).filteredOn(response -> response.getStatusCode().value() == 409).hasSize(3);
    }


    @Test
    void newPasswordReplacesTheOldOneAndEndsOtherSessions() {
        String otherSession = logIn(anna).getBody().get("token").asText();
        var changed = changePassword(PASSWORD, "nowe-haslo", annaToken);
        assertStatus(changed, 200);
        assertThat(changed.getBody().get("roles")).extracting(JsonNode::asText).containsExactly("ROLE_USER");
        assertThat(changed.getBody().has("expiresAt")).isTrue();

        assertStatus(callWithToken(changed.getBody().get("token").asText()), 200);
        assertProblem(callWithToken(annaToken), 401, "INVALID_TOKEN");
        assertProblem(callWithToken(otherSession), 401, "INVALID_TOKEN");
        assertStatus(callWithToken(bartekToken), 200);
        assertProblem(logIn(anna, PASSWORD), 401, "INVALID_CREDENTIALS");
        assertStatus(callWithToken(logIn(anna, "nowe-haslo").getBody().get("token").asText()), 200);
    }

    @Test
    void newPasswordMustFollowTheRules() {
        for (String[] example : new String[][] {{"1234567", "TOO_SHORT"}, {" ".repeat(9), "REQUIRED"}, {"ą".repeat(37), "TOO_LONG"}}) {
            var response = changePassword(PASSWORD, example[0], annaToken);
            assertProblem(response, 400, "VALIDATION_FAILED");
            assertThat(fieldErrors(response)).containsExactly("newPassword " + example[1]);
        }
        assertStatus(callWithToken(annaToken), 200);
        assertStatus(logIn(anna), 200);
    }

    @Test
    void accountOperationsNeedCurrentPasswordAndLimitGuessing() {
        for (int i = 0; i < 5; i++) {
            var response = i % 2 == 0 ? changePassword("wrong", "nowe-haslo", annaToken) : deleteAccount("wrong", annaToken);
            // Not 401, which would mean the end of the session.
            assertProblem(response, 400, "VALIDATION_FAILED");
            assertThat(fieldErrors(response)).containsExactly("currentPassword INVALID");
        }
        assertProblem(changePassword(PASSWORD, "nowe-haslo", annaToken), 429, "TOO_MANY_ATTEMPTS");
        assertProblem(deleteAccount(PASSWORD, annaToken), 429, "TOO_MANY_ATTEMPTS");
        assertStatus(callWithToken(annaToken), 200);
    }

    @Test
    void deletedAccountTakesItsDiaryAndLeavesProductsWithoutTheName() {
        long foodId = createFood("Zupa", 40);
        var day = createDay("2026-12-28");
        call(POST, "/api/user/meal/add-food", Map.of("mealId", mealId(day, "LUNCH"), "foodId", foodId, "amount", 100), annaToken);
        var bartekDay = call(POST, "/api/user/diet-day/create", Map.of("dietDate", "2026-12-28"), bartekToken).getBody();
        call(POST, "/api/user/meal/add-food", Map.of("mealId", mealId(bartekDay, "LUNCH"), "foodId", foodId, "amount", 50), bartekToken);
        long otherMeals = jdbc.queryForObject("select count(*) from meals where diet_day_id <> ?", Long.class, dayId(day));

        assertStatus(deleteAccount(PASSWORD, annaToken), 204);

        assertProblem(callWithToken(annaToken), 401, "INVALID_TOKEN");
        assertProblem(logIn(anna), 401, "INVALID_CREDENTIALS");
        assertThat(jdbc.queryForObject("select count(*) from diet_days where username = ?", Integer.class, anna)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from meals", Long.class)).isEqualTo(otherMeals);
        assertThat(jdbc.queryForObject("select added_by from foods where id = ?", String.class, foodId)).isEqualTo("system");
        assertThat(call(GET, "/api/user/meal/get/" + mealId(bartekDay, "LUNCH"), null, bartekToken).getBody().at("/foods/0/name").asText()).isEqualTo("Zupa");
    }

    @Test
    void nextOwnerOfTheNameGetsNothingFromThePreviousOne() {
        assertStatus(deleteAccount(PASSWORD, annaToken), 204);
        // Left by a request that was still running, or by an account deleted directly in the database.
        jdbc.update("insert into diet_days (username, diet_date) values (?, '2026-12-28')", anna);
        assertStatus(signUp(anna, PASSWORD), 201);

        assertProblem(callWithToken(annaToken), 401, "INVALID_TOKEN");
        String token = logIn(anna).getBody().get("token").asText();
        assertThat(call(GET, "/api/user/diet-day/get/by-date?startDate=2026-12-28&endDate=2026-12-28", null, token).getBody()).isEmpty();
    }

    @Test
    void administratorCannotBeDeleted() {
        assertProblem(deleteAccount(PASSWORD, adminToken), 403, "ACCESS_DENIED");
        assertStatus(callWithToken(adminToken), 200);
    }

    @Test
    void productsDoNotRevealWhoAddedThem() {
        String name = "Autorski " + anna.replaceAll("\\D", "");
        var created = call(POST, "/api/user/food/create", food(name, 40), annaToken);
        String id = created.getBody().get("id").asText();
        var responses = new ArrayList<>(List.of(created,
                call(PUT, "/api/user/food/update/" + id, food(name, 41), annaToken),
                call(GET, "/api/user/food/get/" + id, null, bartekToken),
                call(GET, "/api/user/food/get-all?size=100", null, bartekToken),
                call(GET, "/api/user/food/search/created-by-me", null, annaToken),
                call(GET, "/api/user/food/search/by-text?text=" + name, null, null),
                call(GET, "/api/user/food/search/by-category?size=100&category=" + created.getBody().get("category").asText(), null, null),
                call(GET, "/api/user/food/search/by-type?size=100&type=" + created.getBody().get("type").asText(), null, null)));
        call(PATCH, "/api/user/food/to-delete/mark/" + id, null, annaToken);
        responses.add(call(GET, "/api/admin/food/get-all-to-delete?size=100", null, adminToken));

        assertThat(responses).allSatisfy(response -> {
            assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
            assertThat(response.getBody().toString()).contains("\"kcal\"").doesNotContain("addedBy", anna);
        });
    }

    private String authorOf(long foodId) {
        return jdbc.queryForObject("select added_by from foods where id = ?", String.class, foodId);
    }

    private ResponseEntity<JsonNode> changePassword(String current, String next, String token) {
        return call(POST, "/api/user/account/change-password", Map.of("currentPassword", current, "newPassword", next), token);
    }

    private ResponseEntity<JsonNode> deleteAccount(String password, String token) {
        return call(POST, "/api/user/account/delete", Map.of("currentPassword", password), token);
    }

    @Test
    void loginRejectsWrongPasswordAndUnknownUserInTheSameWay() {
        var wrongPassword = call(POST, "/api/auth/login", Map.of("username", anna, "password", "wrong"), null);
        var unknownUser = call(POST, "/api/auth/login", Map.of("username", unique("nikt"), "password", "wrong"), null);
        assertProblem(wrongPassword, 401, "INVALID_CREDENTIALS");
        assertProblem(unknownUser, 401, "INVALID_CREDENTIALS");
        for (var response : List.of(wrongPassword, unknownUser)) {
            ((ObjectNode) response.getBody()).remove("requestId");
        }
        assertThat(wrongPassword.getBody().toString()).isEqualTo(unknownUser.getBody().toString());
    }

    @Test
    void repeatedWrongPasswordBlocksAccountForSomeTime() {
        for (int i = 0; i < 5; i++) {
            // Different spellings of one name share the limit.
            assertProblem(logIn(i % 2 == 0 ? anna : " " + anna.toUpperCase(), "wrong"), 401, "INVALID_CREDENTIALS");
        }
        for (String password : List.of("wrong", PASSWORD)) {
            var blocked = logIn(anna, password);
            assertProblem(blocked, 429, "TOO_MANY_ATTEMPTS");
            assertThat(Integer.parseInt(blocked.getHeaders().getFirst("Retry-After"))).isBetween(800, 900);
        }
        assertStatus(callWithToken(annaToken), 200);
        assertStatus(logIn(unique("nikt")), 401);
    }

    /** The database treats these names as equal, which would give each spelling a separate limit. */
    @Test
    void nameWithDifferentAccentsIsAnotherAccount() {
        assertProblem(logIn(anna.replace("a", "\u00e1")), 401, "INVALID_CREDENTIALS");
    }

    // --- catalogue ----------------------------------------------------------------------------

    @Test
    void createdProductIsNormalisedStoredAndReadable() {
        var created = call(POST, "/api/user/food/create", food("jOGURT", 60), annaToken);
        assertStatus(created, 201);
        assertThat(created.getBody().get("name").asText()).isEqualTo("Jogurt");
        assertThat(authorOf(created.getBody().get("id").asLong())).isEqualTo(anna);

        var loaded = call(GET, "/api/user/food/get/" + id(created), null, bartekToken);
        assertStatus(loaded, 200);
        assertThat(loaded.getBody()).isEqualTo(created.getBody());
        assertProblem(call(GET, "/api/user/food/get/999999999", null, annaToken), 404, "RESOURCE_NOT_FOUND");
    }

    @Test
    void invalidProductIsRejectedWithListOfFieldsAndNotStored() {
        long foodId = createFood("Twarog", 100);
        int products = count("foods");
        int macros = count("macronutrients");
        var invalid = new HashMap<String, Object>(Map.of("name", "  ", "kcal", -1, "proteins", "NaN", "fats", "Infinity", "carbs", ""));

        for (var response : List.of(call(POST, "/api/user/food/create", invalid, annaToken),
                call(PUT, "/api/user/food/update/" + foodId, invalid, annaToken),
                call(PUT, "/api/admin/food/to-delete/unmark/" + foodId, invalid, adminToken))) {
            assertProblem(response, 400, "VALIDATION_FAILED");
            assertThat(fieldErrors(response)).containsExactlyInAnyOrder("name REQUIRED", "category REQUIRED", "type REQUIRED",
                    "unit REQUIRED", "kcal NOT_NEGATIVE_REQUIRED", "proteins NOT_NEGATIVE_REQUIRED", "proteins INVALID", "fats INVALID", "carbs REQUIRED");
        }
        assertThat(count("foods")).isEqualTo(products);
        assertThat(count("macronutrients")).isEqualTo(macros);
        assertThat(foodName(foodId)).isEqualTo("Twarog");
    }

    @Test
    void productNameIsTrimmedAndLimitedTo60Characters() {
        var longest = call(POST, "/api/user/food/create", food("  " + "ż".repeat(60) + " ", 0), annaToken);
        assertStatus(longest, 201);
        assertThat(longest.getBody().get("name").asText()).isEqualTo("Ż" + "ż".repeat(59));

        var tooLong = call(POST, "/api/user/food/create", food("a".repeat(61), 0), annaToken);
        assertProblem(tooLong, 400, "VALIDATION_FAILED");
        assertThat(fieldErrors(tooLong)).containsExactly("name TOO_LONG");
    }

    @Test
    void enumCannotBeGivenAsNumber() {
        var product = new HashMap<>(food("Numer", 1));
        product.put("category", 0);
        assertProblem(call(POST, "/api/user/food/create", product, annaToken), 400, "MALFORMED_REQUEST");
    }

    @Test
    void onlyAuthorAndAdminCanEditProduct() {
        long foodId = createFood("Kefir", 50);
        String path = "/api/user/food/update/" + foodId;

        assertProblem(call(PUT, path, food("Podmiana", 1), bartekToken), 404, "RESOURCE_NOT_FOUND");
        assertThat(foodName(foodId)).isEqualTo("Kefir");

        assertStatus(call(PUT, path, food("Kefir naturalny", 55), annaToken), 200);
        var byAdmin = call(PUT, path, food("Kefir owocowy", 70), adminToken);
        assertStatus(byAdmin, 200);
        assertThat(byAdmin.getBody().at("/macros/kcal").asDouble()).isEqualTo(70);
        assertProblem(call(PUT, "/api/user/food/update/999999999", food("Nic", 1), annaToken), 404, "RESOURCE_NOT_FOUND");
    }

    @Test
    void guestCanSearchCatalogueInAllPublicWays() {
        String name = unique("Szukany");
        long foodId = createFood(name, 60);
        for (String query : List.of("by-text?text=" + name.toUpperCase(), "by-type?type=SIMPLE_PRODUCT",
                "by-category?category=MILK", "by-category-and-type?category=MILK&type=SIMPLE_PRODUCT")) {
            assertThat(allIds("/api/user/food/search/" + query, null)).as(query).contains(foodId);
        }
        assertThat(allIds("/api/user/food/search/by-category?category=MEAT", null)).doesNotContain(foodId);
        assertThat(allIds("/api/user/food/get-all?", annaToken)).contains(foodId);
    }

    @Test
    void searchIsPagedAndSortedByName() {
        String prefix = unique("Strona");
        long second = createFood(prefix + " b", 1);
        long first = createFood(prefix + " a", 1);

        var firstPage = call(GET, "/api/user/food/search/by-text?size=1&text=" + prefix, null, null);
        assertThat(ids(firstPage)).containsExactly(first);
        assertThat(firstPage.getBody().get("first").asBoolean()).isTrue();
        assertThat(firstPage.getBody().get("last").asBoolean()).isFalse();
        var lastPage = call(GET, "/api/user/food/search/by-text?size=1&page=1&text=" + prefix, null, null);
        assertThat(ids(lastPage)).containsExactly(second);
        assertThat(lastPage.getBody().get("last").asBoolean()).isTrue();
    }

    @Test
    void ownProductsContainOnlyProductsOfCurrentUser() {
        long annas = createFood("Ser", 300);
        assertThat(ids(call(GET, "/api/user/food/search/created-by-me", null, annaToken))).containsExactly(annas);
        assertThat(ids(call(GET, "/api/user/food/search/created-by-me", null, bartekToken))).isEmpty();
    }

    @Test
    void productReportedForDeletionCanBeRestoredByAdmin() {
        String name = unique("Zgloszony");
        long foodId = createFood(name, 60);
        String mark = "/api/user/food/to-delete/mark/" + foodId;

        assertProblem(call(PATCH, mark, null, bartekToken), 404, "RESOURCE_NOT_FOUND");
        assertThat(searchIds(name)).containsExactly(foodId);

        assertStatus(call(PATCH, mark, null, annaToken), 200);
        assertThat(searchIds(name)).isEmpty();
        assertThat(allIds("/api/admin/food/get-all-to-delete?", adminToken)).contains(foodId);

        assertStatus(call(PUT, "/api/admin/food/to-delete/unmark/" + foodId, food(name, 61), adminToken), 200);
        assertThat(searchIds(name)).containsExactly(foodId);
        assertThat(jdbc.queryForObject("select added_by from foods where id = ?", String.class, foodId)).isEqualTo("system");
    }

    @Test
    void archivedProductStaysInSavedMealsOfAllUsers() {
        String name = unique("Archiwalny");
        long foodId = createFood(name, 60);
        var annasDay = createDay("2026-12-28");
        var bartekDay = call(POST, "/api/user/diet-day/create", Map.of("dietDate", "2026-12-28"), bartekToken).getBody();
        var annasMeal = addToBreakfast(annasDay, foodId, annaToken);
        assertStatus(annasMeal, 201);
        assertStatus(addToBreakfast(bartekDay, foodId, bartekToken), 201);
        String annasPath = "/api/user/diet-day/get/" + dayId(annasDay);
        String bartekPath = "/api/user/diet-day/get/" + dayId(bartekDay);
        var annasBefore = storedDay(annasPath, annaToken);
        var bartekBefore = storedDay(bartekPath, bartekToken);

        archive(foodId);
        archive(foodId);

        assertThat(annasBefore.toString()).contains(name);
        assertThat(bartekBefore.toString()).contains(name);
        assertThat(storedDay(annasPath, annaToken)).isEqualTo(annasBefore);
        assertThat(storedDay(bartekPath, bartekToken)).isEqualTo(bartekBefore);
        assertThat(call(GET, "/api/user/food/get/" + foodId, null, annaToken).getBody().get("archived").asBoolean()).isTrue();

        String position = "/" + annasMeal.getBody().at("/foods/0/mealFoodId").asLong();
        assertThat(call(PATCH, "/api/user/meal/edit-food" + position, Map.of("amount", 200), annaToken).getBody().at("/stats/kcal").asDouble()).isEqualTo(120);
        assertStatus(call(DELETE, "/api/user/meal/delete-food" + position, null, annaToken), 200);
        assertThat(storedDay(bartekPath, bartekToken)).isEqualTo(bartekBefore);
        assertProblem(call(DELETE, "/api/admin/food/delete/999999999", null, adminToken), 404, "RESOURCE_NOT_FOUND");
    }

    @Test
    void unavailableProductIsNotListedAndCannotBeAddedToMeal() {
        var day = createDay("2026-12-28");
        String name = unique("Niedostepny");
        long reported = createFood(name + " a", 60);
        long archived = createFood(name + " b", 60);
        long both = createFood(name + " c", 60);
        for (long foodId : List.of(reported, both)) {
            assertStatus(call(PATCH, "/api/user/food/to-delete/mark/" + foodId, null, annaToken), 200);
        }
        archive(archived);
        archive(both);

        for (String path : List.of("search/by-text?text=" + name, "search/by-type?type=SIMPLE_PRODUCT", "search/by-category?category=MILK",
                "search/by-category-and-type?category=MILK&type=SIMPLE_PRODUCT", "search/created-by-me?", "get-all?")) {
            assertThat(allIds("/api/user/food/" + path, annaToken)).as(path).doesNotContain(reported, archived, both);
        }
        assertThat(allIds("/api/admin/food/get-all-to-delete?", adminToken)).contains(reported).doesNotContain(archived, both);
        for (long foodId : List.of(reported, archived, both)) {
            assertProblem(addToBreakfast(day, foodId, annaToken), 409, "PRODUCT_UNAVAILABLE");
        }
    }

    @Test
    void archivedProductCannotBeChanged() {
        long foodId = createFood("Zamkniety", 60);
        archive(foodId);
        String before = storedProduct(foodId);

        assertProblem(call(PUT, "/api/user/food/update/" + foodId, food("Zmiana", 99), annaToken), 409, "PRODUCT_UNAVAILABLE");
        assertProblem(call(PUT, "/api/user/food/update/" + foodId, food("Zmiana", 99), adminToken), 409, "PRODUCT_UNAVAILABLE");
        assertProblem(call(PATCH, "/api/user/food/to-delete/mark/" + foodId, null, annaToken), 409, "PRODUCT_UNAVAILABLE");
        assertProblem(call(PUT, "/api/admin/food/to-delete/unmark/" + foodId, food("Zmiana", 99), adminToken), 409, "PRODUCT_UNAVAILABLE");
        assertProblem(call(PUT, "/api/user/food/update/" + foodId, food("Zmiana", 99), bartekToken), 404, "RESOURCE_NOT_FOUND");
        assertThat(storedProduct(foodId)).isEqualTo(before);
    }

    @Test
    void productChangeAffectsOnlyLaterMeals() {
        long foodId = createFood("Jogurt", 60);
        var day = createDay("2026-12-28");
        String dayPath = "/api/user/diet-day/get/" + dayId(day);
        var added = addToBreakfast(day, foodId, annaToken);
        assertStatus(added, 201);
        var before = storedDay(dayPath, annaToken);

        Map<String, Object> changed = Map.of("name", "Zupa", "category", "MEAT", "type", "COMPLEX_MEAL", "unit", "ML",
                "kcal", 90, "proteins", 7, "fats", 8, "carbs", 9);
        assertStatus(call(PUT, "/api/user/food/update/" + foodId, changed, annaToken), 200);

        assertThat(storedDay(dayPath, annaToken)).isEqualTo(before);
        assertThat(call(GET, dayPath + "/stats", null, annaToken).getBody().at("/stats/kcal").asDouble()).isEqualTo(60);
        assertThat(call(GET, "/api/user/diet-day/get/by-date/stats?startDate=2026-12-28&endDate=2026-12-28", null, annaToken)
                .getBody().at("/stats/kcal").asDouble()).isEqualTo(60);

        String position = "/" + added.getBody().at("/foods/0/mealFoodId").asLong();
        var edited = call(PATCH, "/api/user/meal/edit-food" + position, Map.of("amount", 200), annaToken).getBody();
        assertThat(edited.at("/foods/0/name").asText()).isEqualTo("Jogurt");
        assertThat(edited.at("/stats/kcal").asDouble()).isEqualTo(120);

        var later = addToBreakfast(createDay("2026-12-29"), foodId, annaToken).getBody();
        var food = later.at("/foods/0");
        assertThat(List.of(food.get("foodId").asLong(), food.get("name").asText(), food.get("category").asText(), food.get("foodType").asText(), food.get("unit").asText()))
                .isEqualTo(List.of(foodId, "Zupa", "MEAT", "COMPLEX_MEAL", "ML"));
        assertThat(food.get("macros")).extracting(JsonNode::asDouble).containsExactly(90.0, 7.0, 8.0, 9.0);
        assertThat(later.at("/stats/kcal").asDouble()).isEqualTo(90);

        assertStatus(call(DELETE, "/api/user/meal/delete-food" + position, null, annaToken), 200);
        assertThat(addToBreakfast(day, foodId, annaToken).getBody().at("/stats/kcal").asDouble()).isEqualTo(90);
    }

    /** A meal must not mix the old name with the new calories. */
    @Test
    void productAddedDuringItsChangeHasOnlyNewValues() {
        var day = createDay("2026-12-28");
        long foodId = createFood("Stary", 60);
        var transaction = new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
        var waiting = transaction.execute(status -> {
            jdbc.update("update foods set name = 'Nowy' where id = ?", foodId);
            var response = CompletableFuture.supplyAsync(() -> addToBreakfast(day, foodId, annaToken), THREADS);
            assertThatThrownBy(() -> response.get(400, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            jdbc.update("update macronutrients set kcal = 90 where id = (select macronutrients_id from foods where id = ?)", foodId);
            return response;
        });
        var added = waiting.join();
        assertStatus(added, 201);
        assertThat(added.getBody().at("/foods/0/name").asText()).isEqualTo("Nowy");
        assertThat(added.getBody().at("/foods/0/macros/kcal").asDouble()).isEqualTo(90);
        assertThat(call(GET, "/api/user/meal/get/" + mealId(day, "BREAKFAST"), null, annaToken).getBody()).isEqualTo(added.getBody());
    }

    /** The other request starts while the archiving transaction is still open. */
    @Test
    void requestsDuringArchivingWaitForItsResult() {
        var day = createDay("2026-12-28");
        var transaction = new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()));
        List<Function<Long, ResponseEntity<JsonNode>>> requests = List.of(
                foodId -> addToBreakfast(day, foodId, annaToken),
                foodId -> call(PUT, "/api/user/food/update/" + foodId, food("Zmiana", 99), annaToken),
                foodId -> call(PATCH, "/api/user/food/to-delete/mark/" + foodId, null, annaToken));
        for (var request : requests) {
            long foodId = createFood("Wyscig", 60);
            var waiting = transaction.execute(status -> {
                jdbc.update("update foods set archived = true where id = ?", foodId);
                var response = CompletableFuture.supplyAsync(() -> request.apply(foodId), THREADS);
                assertThatThrownBy(() -> response.get(400, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                return response;
            });
            assertProblem(waiting.join(), 409, "PRODUCT_UNAVAILABLE");
            assertThat(jdbc.queryForObject("select archived from foods where id = ?", Boolean.class, foodId)).isTrue();
        }
    }

    /** MariaDB refuses to change a row that another transaction changed after it was read; it is a conflict, not a failure. */
    @Test
    void changesOfTheSameRowAtOnceAreNotServerErrors() {
        var day = createDay("2026-12-28");
        long position = addToBreakfast(day, createFood("Rownoczesny", 60), annaToken).getBody().at("/foods/0/mealFoodId").asLong();
        Supplier<ResponseEntity<JsonNode>> edit = () -> call(PATCH, "/api/user/meal/edit-food/" + position, Map.of("amount", 200), annaToken);

        var edited = whileRowIsLocked("update meal_foods set amount = 150 where id = " + position, edit);
        assertStatus(edited, 200);
        assertThat(edited.getBody().at("/foods/0/amount").asDouble()).isEqualTo(200);

        assertProblem(whileRowIsLocked("update meal_foods set amount = 150 where id = " + position,
                () -> call(DELETE, "/api/user/meal/delete-food/" + position, null, annaToken)), 409, "CONCURRENT_CHANGE");
        assertProblem(whileRowIsLocked("delete from meal_foods where id = " + position, edit), 409, "CONCURRENT_CHANGE");

        long dayId = day.get("dietDayId").asLong();
        assertProblem(whileRowIsLocked("update diet_days set diet_date = '2026-12-30' where id = " + dayId,
                () -> call(DELETE, "/api/user/diet-day/delete/" + dayId, null, annaToken)), 409, "CONCURRENT_CHANGE");
        assertStatus(call(DELETE, "/api/user/diet-day/delete/" + dayId, null, annaToken), 204);
    }

    /** The request starts while another transaction has changed the row but not finished. */
    private ResponseEntity<JsonNode> whileRowIsLocked(String change, Supplier<ResponseEntity<JsonNode>> request) {
        return new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource())).execute(status -> {
            assertThat(jdbc.update(change)).isEqualTo(1);
            var response = CompletableFuture.supplyAsync(request, THREADS);
            assertThatThrownBy(() -> response.get(400, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            return response;
        }).join();
    }

    /** Meals have no fixed order in the response. */
    private Map<String, Object> storedDay(String path, String token) {
        var response = call(GET, path, null, token);
        assertStatus(response, 200);
        var meals = new HashSet<JsonNode>();
        response.getBody().get("meals").forEach(meals::add);
        return Map.of("meals", meals, "stats", response.getBody().get("stats"), "date", response.getBody().get("date"));
    }

    private void archive(long foodId) {
        var response = call(DELETE, "/api/admin/food/delete/" + foodId, null, adminToken);
        assertStatus(response, 204);
        assertThat(response.getBody()).isNull();
    }

    private ResponseEntity<JsonNode> addToBreakfast(JsonNode day, long foodId, String token) {
        return call(POST, "/api/user/meal/add-food", Map.of("mealId", mealId(day, "BREAKFAST"), "foodId", foodId, "amount", 100), token);
    }

    // --- database failure in the middle of a save ------------------------------------------------

    @Test
    void dayIsNotStoredWithoutAllMeals() {
        whileDatabaseRejects("INSERT ON meals", "(SELECT COUNT(*) FROM meals WHERE diet_day_id = NEW.diet_day_id) = 3", () ->
                assertProblem(call(POST, "/api/user/diet-day/create", Map.of("dietDate", "2026-12-28"), annaToken), 500, "INTERNAL_ERROR"));

        assertThat(jdbc.queryForObject("select count(*) from diet_days where username = ?", Integer.class, anna)).isZero();
        assertThat(createDay("2026-12-28").get("meals")).hasSize(5);
    }

    @Test
    void nutritionValuesAreNotStoredWithoutProduct() {
        int macros = count("macronutrients");
        whileDatabaseRejects("INSERT ON foods", "NEW.name = 'Awaria'", () ->
                assertProblem(call(POST, "/api/user/food/create", food("Awaria", 60), annaToken), 500, "INTERNAL_ERROR"));
        assertThat(count("macronutrients")).isEqualTo(macros);
    }

    @Test
    void failedProductChangeLeavesOldValues() {
        long foodId = createFood("Kefir", 50);
        assertStatus(call(PATCH, "/api/user/food/to-delete/mark/" + foodId, null, annaToken), 200);
        String before = storedProduct(foodId);

        whileDatabaseRejects("UPDATE ON foods", "NEW.name = 'Awaria'", () ->
                assertProblem(call(PUT, "/api/user/food/update/" + foodId, food("Awaria", 99), annaToken), 500, "INTERNAL_ERROR"));
        assertThat(storedProduct(foodId)).isEqualTo(before);

        whileDatabaseRejects("UPDATE ON foods", "NEW.added_by = 'system'", () ->
                assertProblem(call(PUT, "/api/admin/food/to-delete/unmark/" + foodId, food("Zmiana", 99), adminToken), 500, "INTERNAL_ERROR"));
        assertThat(storedProduct(foodId)).isEqualTo(before);
    }

    private String storedProduct(long foodId) {
        return jdbc.queryForMap("select f.name, f.added_by, f.to_delete, m.kcal from foods f join macronutrients m on m.id = f.macronutrients_id where f.id = ?", foodId).toString();
    }

    private static void whileDatabaseRejects(String operation, String condition, Runnable action) {
        // Only root may create triggers when the binary log is enabled.
        var root = new JdbcTemplate(new DriverManagerDataSource(DATABASE.getJdbcUrl(), "root", DATABASE.getPassword()));
        root.execute("CREATE TRIGGER forced_failure BEFORE " + operation + " FOR EACH ROW BEGIN IF " + condition
                + " THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'forced failure'; END IF; END");
        try {
            action.run();
        } finally {
            root.execute("DROP TRIGGER forced_failure");
        }
    }

    // --- errors -------------------------------------------------------------------------------

    @Test
    void unreadableRequestsAreRejectedWithoutTechnicalDetails() {
        for (var response : List.of(
                call(POST, "/api/user/food/create", "{\"name\":", annaToken),
                call(POST, "/api/user/food/create", Map.of("name", "X", "category", "SECRET-VALUE"), annaToken),
                call(POST, "/api/user/diet-day/create", Map.of("dietDate", "SECRET-VALUE"), annaToken),
                call(GET, "/api/user/food/get/SECRET-VALUE", null, annaToken),
                call(GET, "/api/user/food/search/by-type?type=SECRET-VALUE", null, null),
                call(GET, "/api/user/diet-day/get/by-date?startDate=2026-12-28", null, annaToken))) {
            assertProblem(response, 400, "MALFORMED_REQUEST");
            assertThat(response.getBody().get("detail").asText()).doesNotContain("SECRET-VALUE", "Exception", "pl.well_eater");
        }
    }

    @Test
    void pageNumberAndSizeMustBeValid() {
        for (String path : List.of("/api/user/food/get-all?", "/api/user/food/search/by-text?text=a&", "/api/user/food/search/by-type?type=SIMPLE_PRODUCT&",
                "/api/user/food/search/by-category?category=MILK&", "/api/user/food/search/by-category-and-type?category=MILK&type=SIMPLE_PRODUCT&",
                "/api/user/food/search/created-by-me?", "/api/admin/food/get-all-to-delete?")) {
            assertInvalidField(path + "page=-1", "page NOT_NEGATIVE_REQUIRED");
            assertInvalidField(path + "size=0", "size POSITIVE_REQUIRED");
            assertInvalidField(path + "size=101", "size TOO_LARGE");
            assertInvalidField(path + "size=100&page=2147483647", "page TOO_LARGE");
            assertStatus(call(GET, path + "size=100", null, adminToken), 200);
        }
    }

    @Test
    void searchedTextCannotBeLongerThanProductName() {
        assertInvalidField("/api/user/food/search/by-text?text=" + "a".repeat(61), "text TOO_LONG");
        assertStatus(call(GET, "/api/user/food/search/by-text?text=" + "a".repeat(60), null, null), 200);
    }

    @Test
    void dateRangeIsLimitedTo31Days() {
        for (String path : List.of("/api/user/diet-day/get/by-date", "/api/user/diet-day/get/by-date/stats")) {
            assertStatus(call(GET, path + "?startDate=2026-12-01&endDate=2026-12-31", null, annaToken), 200);
            assertStatus(call(GET, path + "?startDate=2026-12-01&endDate=2026-12-01", null, annaToken), 200);
            assertInvalidField(path + "?startDate=2026-12-01&endDate=2027-01-01", "endDate TOO_LARGE");
            assertInvalidField(path + "?startDate=2026-12-02&endDate=2026-12-01", "endDate INVALID");
            assertInvalidField(path + "?startDate=0999-12-31&endDate=1000-01-01", "startDate INVALID");
            assertInvalidField(path + "?startDate=9999-12-31&endDate=%2B10000-01-01", "endDate INVALID");
        }
    }

    private void assertInvalidField(String path, String expected) {
        var response = http.exchange(URI.create(path), GET, request(null, adminToken), JsonNode.class);
        assertProblem(response, 400, "VALIDATION_FAILED");
        assertThat(fieldErrors(response)).as(path).containsExactly(expected);
    }

    @Test
    void errorsRaisedOutsideControllersUseTheSameFormat() {
        assertProblem(call(PUT, "/api/user/food/create", Map.of(), annaToken), 405, "MALFORMED_REQUEST");
        assertProblem(call(GET, "/api/user/food/get/1;x=1", null, annaToken), 400, "MALFORMED_REQUEST");
        assertProblem(call(GET, "/api/unknown", null, null), 401, "AUTHENTICATION_REQUIRED");
    }

    @Test
    void problemPointsToPathWithoutQueryAndAsksForBearerToken() {
        var response = call(GET, "/api/user/food/get-all?page=0", null, null);
        assertThat(response.getBody().get("instance").asText()).isEqualTo("/api/user/food/get-all");
        assertThat(response.getHeaders().getFirst("WWW-Authenticate")).isEqualTo("Bearer");
    }

    @Test
    void createdResourcesPointToTheirAddress() {
        var food = call(POST, "/api/user/food/create", food("Adres", 1), annaToken);
        var day = call(POST, "/api/user/diet-day/create", Map.of("dietDate", "2026-12-28"), annaToken);
        var meal = call(POST, "/api/user/meal/add-food", Map.of("mealId", mealId(day.getBody(), "LUNCH"), "foodId", id(food), "amount", 1), annaToken);
        for (var created : List.of(food, day, meal)) {
            assertStatus(call(GET, created.getHeaders().getLocation().getPath(), null, annaToken), 200);
        }
    }

    // --- diary --------------------------------------------------------------------------------

    @Test
    void createdDayHasAllMealsAndCannotBeDuplicated() {
        var day = call(POST, "/api/user/diet-day/create", Map.of("dietDate", "2026-12-28"), annaToken);
        assertStatus(day, 201);
        assertThat(day.getBody().get("date").asText()).isEqualTo("2026-12-28");
        assertThat(day.getBody().get("meals")).extracting(meal -> meal.get("mealType").asText())
                .containsExactlyInAnyOrder("BREAKFAST", "LUNCH", "DINNER", "SNACK", "SUPPER");
        assertProblem(call(POST, "/api/user/diet-day/create", Map.of("dietDate", "2026-12-28"), annaToken), 409, "RESOURCE_CONFLICT");
        assertStatus(call(POST, "/api/user/diet-day/create", Map.of("dietDate", "2026-12-28"), bartekToken), 201);
    }

    @Test
    void mealTotalsFollowAddingEditingAndRemovingFood() {
        var day = createDay("2026-12-28");
        long mealId = mealId(day, "BREAKFAST");
        long foodId = createFood("Owsianka", 60);

        var added = call(POST, "/api/user/meal/add-food", Map.of("mealId", mealId, "foodId", foodId, "amount", 150), annaToken);
        assertStatus(added, 201);
        assertThat(added.getBody().at("/stats/kcal").asDouble()).isEqualTo(90);
        assertThat(added.getBody().at("/stats/proteins").asDouble()).isEqualTo(6);
        assertProblem(call(POST, "/api/user/meal/add-food", Map.of("mealId", mealId, "foodId", foodId, "amount", 1), annaToken), 409, "RESOURCE_CONFLICT");
        long mealFoodId = added.getBody().at("/foods/0/mealFoodId").asLong();

        var edited = call(PATCH, "/api/user/meal/edit-food/" + mealFoodId, Map.of("amount", 200), annaToken);
        assertStatus(edited, 200);
        assertThat(edited.getBody().at("/stats/kcal").asDouble()).isEqualTo(120);
        assertThat(call(GET, "/api/user/diet-day/get/" + dayId(day), null, annaToken).getBody().at("/stats/stats/kcal").asDouble()).isEqualTo(120);
        assertThat(call(GET, "/api/user/diet-day/get/" + dayId(day) + "/stats", null, annaToken).getBody().at("/stats/kcal").asDouble()).isEqualTo(120);

        var removed = call(DELETE, "/api/user/meal/delete-food/" + mealFoodId, null, annaToken);
        assertStatus(removed, 200);
        assertThat(removed.getBody().get("foods")).isEmpty();
        assertThat(call(GET, "/api/user/meal/get/" + mealId, null, annaToken).getBody().at("/stats/kcal").asDouble()).isZero();
    }

    @Test
    void dayRequiresDateThatCanBeStored() {
        int days = count("diet_days");
        var missing = call(POST, "/api/user/diet-day/create", Map.of(), annaToken);
        assertProblem(missing, 400, "VALIDATION_FAILED");
        assertThat(fieldErrors(missing)).containsExactly("dietDate REQUIRED");
        for (String date : List.of("0999-12-31", "+10000-01-01")) {
            var outOfRange = call(POST, "/api/user/diet-day/create", Map.of("dietDate", date), annaToken);
            assertProblem(outOfRange, 400, "VALIDATION_FAILED");
            assertThat(fieldErrors(outOfRange)).containsExactly("dietDate INVALID");
        }
        assertProblem(call(POST, "/api/user/diet-day/create", Map.of("dietDate", "2026-02-30"), annaToken), 400, "MALFORMED_REQUEST");
        assertThat(count("diet_days")).isEqualTo(days);
    }

    @Test
    void amountMustBePositiveNumber() {
        long mealId = mealId(createDay("2026-12-28"), "BREAKFAST");
        long foodId = createFood("Kasza", 60);

        var empty = call(POST, "/api/user/meal/add-food", Map.of(), annaToken);
        assertProblem(empty, 400, "VALIDATION_FAILED");
        assertThat(fieldErrors(empty)).containsExactlyInAnyOrder("mealId REQUIRED", "foodId REQUIRED", "amount REQUIRED");

        var added = call(POST, "/api/user/meal/add-food", Map.of("mealId", mealId, "foodId", foodId, "amount", "0.5"), annaToken);
        assertStatus(added, 201);
        String edit = "/api/user/meal/edit-food/" + added.getBody().at("/foods/0/mealFoodId").asLong();
        long otherFoodId = createFood("Mleko", 60);
        Map<Object, List<String>> cases = Map.of(0, List.of("amount POSITIVE_REQUIRED"), -5, List.of("amount POSITIVE_REQUIRED"),
                "NaN", List.of("amount POSITIVE_REQUIRED", "amount INVALID"), "Infinity", List.of("amount INVALID"), "", List.of("amount REQUIRED"));
        cases.forEach((amount, errors) -> {
            for (var response : List.of(
                    call(POST, "/api/user/meal/add-food", Map.of("mealId", mealId, "foodId", otherFoodId, "amount", amount), annaToken),
                    call(PATCH, edit, Map.of("amount", amount), annaToken))) {
                assertProblem(response, 400, "VALIDATION_FAILED");
                assertThat(fieldErrors(response)).as("%s", amount).containsExactlyInAnyOrderElementsOf(errors);
            }
        });
        assertThat(call(GET, "/api/user/meal/get/" + mealId, null, annaToken).getBody()).isEqualTo(added.getBody());
    }

    @Test
    void simultaneousRequestsDoNotCreateDuplicates() {
        for (int round = 1; round <= 5; round++) {
            String date = "2026-11-0" + round;
            assertThat(statusesOfParallel(() -> call(POST, "/api/user/diet-day/create", Map.of("dietDate", date), annaToken)))
                    .containsExactlyInAnyOrder(201, 409, 409, 409, 409, 409);
        }

        long mealId = mealId(createDay("2026-12-28"), "BREAKFAST");
        for (int round = 1; round <= 5; round++) {
            long foodId = createFood("Rownolegly " + round, 60);
            assertThat(statusesOfParallel(() -> call(POST, "/api/user/meal/add-food", Map.of("mealId", mealId, "foodId", foodId, "amount", 10), annaToken)))
                    .containsExactlyInAnyOrder(201, 409, 409, 409, 409, 409);
        }
        assertThat(call(GET, "/api/user/meal/get/" + mealId, null, annaToken).getBody().get("foods")).hasSize(5);
    }

    private static List<Integer> statusesOfParallel(Supplier<ResponseEntity<JsonNode>> request) {
        var start = new CountDownLatch(1);
        var requests = IntStream.range(0, 6).mapToObj(i -> CompletableFuture.supplyAsync(() -> {
            try {
                start.await();
            } catch (InterruptedException exception) {
                throw new IllegalStateException(exception);
            }
            return request.get().getStatusCode().value();
        }, THREADS)).toList();
        start.countDown();
        return requests.stream().map(CompletableFuture::join).toList();
    }

    @Test
    void weekContainsOnlyOwnDaysAndAveragesCreatedOnes() {
        long foodId = createFood("Ryz", 100);
        var monday = createDay("2026-12-28");
        createDay("2026-12-29");
        createDay("2027-01-04");
        call(POST, "/api/user/meal/add-food", Map.of("mealId", mealId(monday, "DINNER"), "foodId", foodId, "amount", 300), annaToken);
        String range = "?startDate=2026-12-28&endDate=2027-01-03";

        var week = call(GET, "/api/user/diet-day/get/by-date" + range, null, annaToken);
        assertStatus(week, 200);
        assertThat(week.getBody()).extracting(day -> day.get("date").asText()).containsExactlyInAnyOrder("2026-12-28", "2026-12-29");
        var stats = call(GET, "/api/user/diet-day/get/by-date/stats" + range, null, annaToken);
        assertStatus(stats, 200);
        assertThat(stats.getBody().at("/stats/kcal").asDouble()).isEqualTo(150);

        assertThat(call(GET, "/api/user/diet-day/get/by-date" + range, null, bartekToken).getBody()).isEmpty();
        assertThat(call(GET, "/api/user/diet-day/get/by-date/stats" + range, null, bartekToken).getBody().at("/stats/kcal").asDouble()).isZero();
    }

    @Test
    void otherUserCannotReadOrChangeDiary() {
        var day = createDay("2026-12-28");
        long mealId = mealId(day, "BREAKFAST");
        long foodId = createFood("Chleb", 250);
        var meal = call(POST, "/api/user/meal/add-food", Map.of("mealId", mealId, "foodId", foodId, "amount", 100), annaToken);
        long mealFoodId = meal.getBody().at("/foods/0/mealFoodId").asLong();
        long otherFoodId = createFood("Maslo", 700);

        assertProblem(call(GET, "/api/user/diet-day/get/" + dayId(day), null, bartekToken), 404, "RESOURCE_NOT_FOUND");
        assertProblem(call(GET, "/api/user/diet-day/get/" + dayId(day) + "/stats", null, bartekToken), 404, "RESOURCE_NOT_FOUND");
        assertProblem(call(DELETE, "/api/user/diet-day/delete/" + dayId(day), null, bartekToken), 404, "RESOURCE_NOT_FOUND");
        assertProblem(call(GET, "/api/user/meal/get/" + mealId, null, bartekToken), 404, "RESOURCE_NOT_FOUND");
        assertProblem(call(DELETE, "/api/user/meal/delete-food/" + mealFoodId, null, bartekToken), 404, "RESOURCE_NOT_FOUND");
        assertProblem(call(PATCH, "/api/user/meal/edit-food/" + mealFoodId, Map.of("amount", 1), bartekToken), 404, "RESOURCE_NOT_FOUND");
        assertProblem(call(POST, "/api/user/meal/add-food", Map.of("mealId", mealId, "foodId", otherFoodId, "amount", 1), bartekToken), 404, "RESOURCE_NOT_FOUND");

        assertThat(call(GET, "/api/user/meal/get/" + mealId, null, annaToken).getBody()).isEqualTo(meal.getBody());
        assertStatus(call(GET, "/api/user/diet-day/get/" + dayId(day), null, adminToken), 200);
    }

    @Test
    void ownerCanDeleteDayWithItsMeals() {
        var day = createDay("2026-12-28");
        assertStatus(call(DELETE, "/api/user/diet-day/delete/" + dayId(day), null, annaToken), 204);
        assertProblem(call(GET, "/api/user/diet-day/get/" + dayId(day), null, annaToken), 404, "RESOURCE_NOT_FOUND");
        assertThat(jdbc.queryForObject("select count(*) from meals where diet_day_id = ?", Integer.class, dayId(day))).isZero();
    }

    @Test
    void missingDiaryResourcesAreNotFound() {
        assertProblem(call(GET, "/api/user/meal/get/999999999", null, annaToken), 404, "RESOURCE_NOT_FOUND");
        assertProblem(call(DELETE, "/api/user/meal/delete-food/999999999", null, annaToken), 404, "RESOURCE_NOT_FOUND");
        assertProblem(call(DELETE, "/api/user/diet-day/delete/999999999", null, annaToken), 404, "RESOURCE_NOT_FOUND");
        assertProblem(call(GET, "/api/user/diet-day/get/999999999/stats", null, annaToken), 404, "RESOURCE_NOT_FOUND");
    }

    // --- helpers ------------------------------------------------------------------------------

    /** Valid parameters, so that a rejection comes from access rules and not from an incomplete request. */
    private ResponseEntity<JsonNode> callWithExampleData(Endpoint endpoint, String token) {
        long foodId = createFood("Cel", 60);
        var day = createDay("2026-01-01");
        String path = endpoint.path().replace("{foodId}", "" + foodId).replace("{dietDayId}", "" + dayId(day))
                .replace("{mealId}", "" + mealId(day, "LUNCH")).replace("{mealFoodId}", "1");
        if (path.contains("by-date")) {
            path += "?startDate=2026-01-01&endDate=2026-01-02";
        }
        Object body = null;
        if (endpoint.method() != GET && endpoint.method() != DELETE) {
            body = path.contains("diet-day") ? Map.of("dietDate", "2026-01-02")
                    : path.contains("meal") ? Map.of("mealId", mealId(day, "LUNCH"), "foodId", foodId, "amount", 1)
                    : food("Podmiana", 1);
        }
        return call(endpoint.method(), path, body, token);
    }

    private ResponseEntity<JsonNode> callWithToken(String token) {
        return call(GET, "/api/user/food/get-all", null, token);
    }

    private static String token(String header, String username, long secondsToExpiration, PrivateKey key) throws GeneralSecurityException {
        String content = encode(header.getBytes()) + "." + claims(username, secondsToExpiration);
        var signature = Signature.getInstance("SHA256withECDSAinP1363Format");
        signature.initSign(key);
        signature.update(content.getBytes());
        return content + "." + encode(signature.sign());
    }

    private static String claims(String username, long secondsToExpiration) {
        long now = Instant.now().getEpochSecond();
        return encode("{\"sub\":\"%s\",\"iat\":%d,\"exp\":%d}".formatted(username, now - 60, now + secondsToExpiration).getBytes());
    }

    private static String encode(byte[] value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }

    private static String unique(String name) {
        return name + "x" + SEQUENCE.incrementAndGet() + "x";
    }

    private static Map<String, Object> food(String name, double kcal) {
        return Map.of("name", name, "category", "MILK", "type", "SIMPLE_PRODUCT", "unit", "G",
                "kcal", kcal, "proteins", 4, "fats", 2, "carbs", 6);
    }

    private ResponseEntity<JsonNode> signUp(String username, String password) {
        return call(POST, "/api/auth/signup", Map.of("username", username, "password", password), null);
    }

    private ResponseEntity<JsonNode> logIn(String username) {
        return logIn(username, PASSWORD);
    }

    private ResponseEntity<JsonNode> logIn(String username, String password) {
        return call(POST, "/api/auth/login", Map.of("username", username, "password", password), null);
    }

    private String signUpAndLogIn(String username) {
        assertStatus(signUp(username, PASSWORD), 201);
        return logIn(username).getBody().get("token").asText();
    }

    private long createFood(String name, double kcal) {
        var created = call(POST, "/api/user/food/create", food(name, kcal), annaToken);
        assertStatus(created, 201);
        return id(created);
    }

    private JsonNode createDay(String date) {
        var created = call(POST, "/api/user/diet-day/create", Map.of("dietDate", date), annaToken);
        assertStatus(created, 201);
        return created.getBody();
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }

    private static List<String> fieldErrors(ResponseEntity<JsonNode> response) {
        var errors = new ArrayList<String>();
        response.getBody().get("fieldErrors").forEach(error -> errors.add(error.get("field").asText() + " " + error.get("code").asText()));
        return errors;
    }

    private String foodName(long foodId) {
        return jdbc.queryForObject("select name from foods where id = ?", String.class, foodId);
    }

    private List<Long> searchIds(String text) {
        return ids(call(GET, "/api/user/food/search/by-text?text=" + text, null, null));
    }

    private static long id(ResponseEntity<JsonNode> response) {
        return response.getBody().get("id").asLong();
    }

    private static List<Long> ids(ResponseEntity<JsonNode> page) {
        var ids = new ArrayList<Long>();
        page.getBody().get("content").forEach(item -> ids.add(item.get("id").asLong()));
        return ids;
    }

    /** Reads all pages, because one page has at most 100 items. */
    private List<Long> allIds(String path, String token) {
        var ids = new ArrayList<Long>();
        ResponseEntity<JsonNode> page;
        int number = 0;
        do {
            page = call(GET, path + "&size=100&page=" + number++, null, token);
            assertStatus(page, 200);
            ids.addAll(ids(page));
        } while (!page.getBody().get("last").asBoolean());
        return ids;
    }

    private static long dayId(JsonNode day) {
        return day.get("dietDayId").asLong();
    }

    private static long mealId(JsonNode day, String type) {
        for (JsonNode meal : day.get("meals")) {
            if (meal.get("mealType").asText().equals(type)) {
                return meal.get("mealId").asLong();
            }
        }
        throw new AssertionError("No meal " + type);
    }

    private ResponseEntity<JsonNode> call(HttpMethod method, String path, Object body, String token) {
        return http.exchange(path, method, request(body, token), JsonNode.class);
    }

    private static HttpEntity<Object> request(Object body, String token) {
        var headers = new HttpHeaders();
        if (body != null) {
            headers.setContentType(MediaType.APPLICATION_JSON);
        }
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return new HttpEntity<>(body, headers);
    }

    private static void assertStatus(ResponseEntity<?> response, int expected) {
        assertThat(response.getStatusCode().value()).as("%s", response.getBody()).isEqualTo(expected);
    }

    private static void assertProblem(ResponseEntity<JsonNode> response, int status, String code) {
        assertStatus(response, status);
        var problem = response.getBody();
        assertThat(problem.get("code").asText()).isEqualTo(code);
        assertThat(problem.get("status").asInt()).isEqualTo(status);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(problem.fieldNames()).toIterable().containsExactlyInAnyOrder(
                "type", "title", "status", "detail", "instance", "code", "requestId", "fieldErrors");
        assertThat(problem.get("fieldErrors").isArray()).isTrue();
        assertThat(problem.get("requestId").asText()).isNotBlank().isEqualTo(response.getHeaders().getFirst("X-Request-ID"));
    }
}
