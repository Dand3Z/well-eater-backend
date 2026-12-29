package pl.well_eater;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import pl.well_eater.config.InitialAdminProperties;
import pl.well_eater.config.InvalidConfigurationException;
import pl.well_eater.security.repository.UserRepository;
import pl.well_eater.security.service.InitialAdminCreator;
import pl.well_eater.security.service.UserService;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Each test starts without administrators and is rolled back. */
@Transactional
class InitialAdminTest extends IntegrationTest {
    private static final String PASSWORD = "first-admin-password";

    @Autowired UserRepository users;
    @Autowired UserService userService;
    @Autowired MockMvc mvc;

    @BeforeEach
    void removeAdmins() {
        jdbc.update("delete from users where roles like '%ROLE_ADMIN%'");
    }

    @Test
    void createsAdministratorWhoCanLogIn() throws Exception {
        start("admin", PASSWORD);

        logIn("admin", PASSWORD).andExpect(status().isOk())
                .andExpect(jsonPath("$.roles", containsInAnyOrder("ROLE_ADMIN", "ROLE_USER")));
        assertThat(jdbc.queryForObject("select password from users where username = 'admin'", String.class))
                .startsWith("$2").doesNotContain(PASSWORD);
    }

    @Test
    void ignoresVariablesWhenAdministratorExists() throws Exception {
        start("first", PASSWORD);
        start("second", PASSWORD);
        start("first", "another-long-password");

        assertThat(admins()).containsExactly("first");
        logIn("first", PASSWORD).andExpect(status().isOk());
    }

    @Test
    void doesNothingWithoutVariables() {
        start("", "");
        assertThat(admins()).isEmpty();
    }

    @Test
    void neverPromotesExistingAccount() {
        jdbc.update("insert into users (username, password, roles) values ('anna', 'hash', 'ROLE_USER')");

        assertThatThrownBy(() -> start("Anna", PASSWORD)).isInstanceOf(InvalidConfigurationException.class)
                .hasMessageContaining("WELL_EATER_ADMIN_USERNAME").hasMessageNotContaining(PASSWORD);
        assertThat(admins()).isEmpty();
        assertThat(jdbc.queryForObject("select password from users where username = 'anna'", String.class)).isEqualTo("hash");
    }

    private void start(String username, String password) {
        new InitialAdminCreator(new InitialAdminProperties(username, password), users, userService).run(null);
        users.flush();
    }

    private List<String> admins() {
        return jdbc.queryForList("select username from users where roles like '%ROLE_ADMIN%'", String.class);
    }

    private ResultActions logIn(String username, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password)));
    }
}
