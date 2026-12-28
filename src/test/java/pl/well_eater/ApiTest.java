package pl.well_eater;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import pl.well_eater.security.model.UserEntity;
import pl.well_eater.security.service.UserService;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.PATCH;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

/**
 * Current HTTP contract, checked over a real connection with real tokens.
 * Constants named *_UNTIL_T06 record known wrong statuses; T06 replaces them with the ones from ADR 0001.
 */
class ApiTest extends IntegrationTest {
    private static final String PASSWORD = "test-password";
    private static final AtomicInteger SEQUENCE = new AtomicInteger();
    private static final int VALIDATION_ERROR_UNTIL_T06 = 401;
    private static final int MISSING_ROLE_UNTIL_T06 = 401;
    private static final int FOREIGN_RESOURCE_UNTIL_T06 = 401;
    private static final int SWALLOWED_ERROR_UNTIL_T06 = 500;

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
        assertStatus(callWithExampleData(endpoint, null), 401);
    }

    @ParameterizedTest
    @MethodSource("adminEndpoints")
    void regularUserIsRejectedFromAdministration(Endpoint endpoint) {
        assertStatus(callWithExampleData(endpoint, annaToken), MISSING_ROLE_UNTIL_T06);
    }

    @Test
    void damagedTokenIsRejected() {
        String tampered = annaToken.substring(0, annaToken.lastIndexOf('.') + 1) + bartekToken.substring(bartekToken.lastIndexOf('.') + 1);
        assertStatus(call(GET, "/api/user/food/get-all", null, tampered), 401);
        assertStatus(call(GET, "/api/user/food/get-all", null, "not-a-token"), 401);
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
        assertStatus(signUp(anna, PASSWORD), 400);
        assertStatus(signUp(unique("ola"), " "), VALIDATION_ERROR_UNTIL_T06);
    }

    @Test
    void loginRejectsWrongPasswordAndUnknownUserInTheSameWay() {
        var wrongPassword = callText(POST, "/api/auth/login", Map.of("username", anna, "password", "wrong"), null);
        var unknownUser = callText(POST, "/api/auth/login", Map.of("username", unique("nikt"), "password", "wrong"), null);
        assertStatus(wrongPassword, 401);
        assertStatus(unknownUser, 401);
        assertThat(wrongPassword.getBody()).isEqualTo(unknownUser.getBody());
    }

    // --- catalogue ----------------------------------------------------------------------------

    @Test
    void createdProductIsNormalisedStoredAndReadable() {
        var created = call(POST, "/api/user/food/create", food("jOGURT", 60), annaToken);
        assertStatus(created, 201);
        assertThat(created.getBody().get("name").asText()).isEqualTo("Jogurt");
        assertThat(created.getBody().get("addedBy").asText()).isEqualTo(anna);

        var loaded = call(GET, "/api/user/food/get/" + id(created), null, bartekToken);
        assertStatus(loaded, 200);
        assertThat(loaded.getBody()).isEqualTo(created.getBody());
        assertStatus(call(GET, "/api/user/food/get/999999999", null, annaToken), 404);
    }

    @Test
    void onlyAuthorAndAdminCanEditProduct() {
        long foodId = createFood("Kefir", 50);
        String path = "/api/user/food/update/" + foodId;

        assertStatus(call(PUT, path, food("Podmiana", 1), bartekToken), FOREIGN_RESOURCE_UNTIL_T06);
        assertThat(foodName(foodId)).isEqualTo("Kefir");

        assertStatus(call(PUT, path, food("Kefir naturalny", 55), annaToken), 200);
        var byAdmin = call(PUT, path, food("Kefir owocowy", 70), adminToken);
        assertStatus(byAdmin, 200);
        assertThat(byAdmin.getBody().at("/macros/kcal").asDouble()).isEqualTo(70);
        assertStatus(call(PUT, "/api/user/food/update/999999999", food("Nic", 1), annaToken), 404);
    }

    @Test
    void guestCanSearchCatalogueInAllPublicWays() {
        String name = unique("Szukany");
        long foodId = createFood(name, 60);
        for (String query : List.of("by-text?text=" + name.toUpperCase(), "by-type?type=SIMPLE_PRODUCT&size=1000",
                "by-category?category=MILK&size=1000", "by-category-and-type?category=MILK&type=SIMPLE_PRODUCT&size=1000")) {
            var found = call(GET, "/api/user/food/search/" + query, null, null);
            assertStatus(found, 200);
            assertThat(ids(found)).as(query).contains(foodId);
        }
        assertThat(ids(call(GET, "/api/user/food/search/by-category?category=MEAT&size=1000", null, null))).doesNotContain(foodId);
        assertThat(ids(call(GET, "/api/user/food/get-all?size=1000", null, annaToken))).contains(foodId);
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

        assertStatus(call(PATCH, mark, null, bartekToken), FOREIGN_RESOURCE_UNTIL_T06);
        assertThat(searchIds(name)).containsExactly(foodId);

        assertStatus(call(PATCH, mark, null, annaToken), 200);
        assertThat(searchIds(name)).isEmpty();
        assertThat(ids(call(GET, "/api/admin/food/get-all-to-delete?size=1000", null, adminToken))).contains(foodId);

        assertStatus(call(PUT, "/api/admin/food/to-delete/unmark/" + foodId, food(name, 61), adminToken), 200);
        assertThat(searchIds(name)).containsExactly(foodId);
        assertThat(jdbc.queryForObject("select added_by from foods where id = ?", String.class, foodId)).isEqualTo("system");
    }

    @Test
    void adminCanDeleteUnusedProduct() {
        long foodId = createFood("Zbedny", 60);
        assertStatus(call(DELETE, "/api/admin/food/delete/" + foodId, null, adminToken), 204);
        assertStatus(call(GET, "/api/user/food/get/" + foodId, null, annaToken), 404);
    }

    // --- diary --------------------------------------------------------------------------------

    @Test
    void createdDayHasAllMealsAndCannotBeDuplicated() {
        var day = call(POST, "/api/user/diet-day/create", Map.of("dietDate", "2026-12-28"), annaToken);
        assertStatus(day, 201);
        assertThat(day.getBody().get("date").asText()).isEqualTo("2026-12-28");
        assertThat(day.getBody().get("meals")).extracting(meal -> meal.get("mealType").asText())
                .containsExactlyInAnyOrder("BREAKFAST", "LUNCH", "DINNER", "SNACK", "SUPPER");
        assertStatus(call(POST, "/api/user/diet-day/create", Map.of("dietDate", "2026-12-28"), annaToken), SWALLOWED_ERROR_UNTIL_T06);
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
        assertStatus(call(POST, "/api/user/meal/add-food", Map.of("mealId", mealId, "foodId", foodId, "amount", 1), annaToken), SWALLOWED_ERROR_UNTIL_T06);
        long mealFoodId = added.getBody().at("/foods/0/mealFoodId").asLong();

        var edited = call(PATCH, "/api/user/meal/edit-food/" + mealFoodId, Map.of("amount", 200), annaToken);
        assertStatus(edited, 201);
        assertThat(edited.getBody().at("/stats/kcal").asDouble()).isEqualTo(120);
        assertThat(call(GET, "/api/user/diet-day/get/" + dayId(day), null, annaToken).getBody().at("/stats/stats/kcal").asDouble()).isEqualTo(120);
        assertThat(call(GET, "/api/user/diet-day/get/" + dayId(day) + "/stats", null, annaToken).getBody().at("/stats/kcal").asDouble()).isEqualTo(120);

        var removed = call(DELETE, "/api/user/meal/delete-food/" + mealFoodId, null, annaToken);
        assertStatus(removed, 200);
        assertThat(removed.getBody().get("foods")).isEmpty();
        assertThat(call(GET, "/api/user/meal/get/" + mealId, null, annaToken).getBody().at("/stats/kcal").asDouble()).isZero();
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

        assertStatus(call(GET, "/api/user/diet-day/get/" + dayId(day), null, bartekToken), FOREIGN_RESOURCE_UNTIL_T06);
        assertStatus(call(GET, "/api/user/diet-day/get/" + dayId(day) + "/stats", null, bartekToken), FOREIGN_RESOURCE_UNTIL_T06);
        assertStatus(call(DELETE, "/api/user/diet-day/delete/" + dayId(day), null, bartekToken), FOREIGN_RESOURCE_UNTIL_T06);
        assertStatus(call(GET, "/api/user/meal/get/" + mealId, null, bartekToken), FOREIGN_RESOURCE_UNTIL_T06);
        assertStatus(call(DELETE, "/api/user/meal/delete-food/" + mealFoodId, null, bartekToken), FOREIGN_RESOURCE_UNTIL_T06);
        assertStatus(call(PATCH, "/api/user/meal/edit-food/" + mealFoodId, Map.of("amount", 1), bartekToken), SWALLOWED_ERROR_UNTIL_T06);
        assertStatus(call(POST, "/api/user/meal/add-food", Map.of("mealId", mealId, "foodId", otherFoodId, "amount", 1), bartekToken), SWALLOWED_ERROR_UNTIL_T06);

        assertThat(call(GET, "/api/user/meal/get/" + mealId, null, annaToken).getBody()).isEqualTo(meal.getBody());
        assertStatus(call(GET, "/api/user/diet-day/get/" + dayId(day), null, adminToken), 200);
    }

    @Test
    void ownerCanDeleteDayWithItsMeals() {
        var day = createDay("2026-12-28");
        assertStatus(call(DELETE, "/api/user/diet-day/delete/" + dayId(day), null, annaToken), 204);
        assertStatus(call(GET, "/api/user/diet-day/get/" + dayId(day), null, annaToken), 404);
        assertThat(jdbc.queryForObject("select count(*) from meals where diet_day_id = ?", Integer.class, dayId(day))).isZero();
    }

    @Test
    void missingDiaryResourcesAreNotFound() {
        assertStatus(call(GET, "/api/user/meal/get/999999999", null, annaToken), 404);
        assertStatus(call(DELETE, "/api/user/meal/delete-food/999999999", null, annaToken), 404);
        assertStatus(call(DELETE, "/api/user/diet-day/delete/999999999", null, annaToken), 404);
        assertStatus(call(GET, "/api/user/diet-day/get/999999999/stats", null, annaToken), 404);
    }

    // --- helpers ------------------------------------------------------------------------------

    /** Valid parameters, so that a rejection comes from access rules and not from an incomplete request. */
    private ResponseEntity<String> callWithExampleData(Endpoint endpoint, String token) {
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
        return callText(endpoint.method(), path, body, token);
    }

    private static String unique(String name) {
        return name + "x" + SEQUENCE.incrementAndGet() + "x";
    }

    private static Map<String, Object> food(String name, double kcal) {
        return Map.of("name", name, "category", "MILK", "type", "SIMPLE_PRODUCT", "unit", "G",
                "kcal", kcal, "proteins", 4, "fats", 2, "carbs", 6);
    }

    private ResponseEntity<String> signUp(String username, String password) {
        return callText(POST, "/api/auth/signup", Map.of("username", username, "password", password), null);
    }

    private ResponseEntity<JsonNode> logIn(String username) {
        return call(POST, "/api/auth/login", Map.of("username", username, "password", PASSWORD), null);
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

    private ResponseEntity<String> callText(HttpMethod method, String path, Object body, String token) {
        return http.exchange(path, method, request(body, token), String.class);
    }

    private static HttpEntity<Object> request(Object body, String token) {
        var headers = new HttpHeaders();
        if (token != null) {
            headers.setBearerAuth(token);
        }
        return new HttpEntity<>(body, headers);
    }

    private static void assertStatus(ResponseEntity<?> response, int expected) {
        assertThat(response.getStatusCode().value()).as("%s", response.getBody()).isEqualTo(expected);
    }
}
