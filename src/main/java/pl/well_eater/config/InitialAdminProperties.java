package pl.well_eater.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import pl.well_eater.security.service.ReservedUsernames;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Optional account created at startup when the database has no administrator. */
@ConfigurationProperties("initial-admin")
public record InitialAdminProperties(String username, String password) {

    public static final String USERNAME_VARIABLE = "WELL_EATER_ADMIN_USERNAME";
    public static final String PASSWORD_VARIABLE = "WELL_EATER_ADMIN_PASSWORD";
    private static final int MIN_PASSWORD_LENGTH = 12;
    /** BCrypt does not accept more. */
    private static final int MAX_PASSWORD_BYTES = 72;

    public boolean isConfigured() {
        return !isBlank(username) && !isBlank(password);
    }

    List<String> problems() {
        List<String> problems = new ArrayList<>();
        if (isBlank(username) != isBlank(password)) {
            problems.add(USERNAME_VARIABLE + " and " + PASSWORD_VARIABLE + " must be set together, or both removed");
        }
        if (!isBlank(username) && (!username.equals(username.strip()) || ReservedUsernames.isSystem(username))) {
            problems.add(USERNAME_VARIABLE + " must not be 'system' or start or end with a space");
        }
        if (!isBlank(password) && (password.length() < MIN_PASSWORD_LENGTH
                || password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES)) {
            problems.add(PASSWORD_VARIABLE + " must have at least " + MIN_PASSWORD_LENGTH + " characters and at most " + MAX_PASSWORD_BYTES + " bytes");
        }
        return problems;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    @Override
    public String toString() {
        return "InitialAdminProperties[username=%s]".formatted(username);
    }
}
