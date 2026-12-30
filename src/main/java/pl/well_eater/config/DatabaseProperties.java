package pl.well_eater.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@ConfigurationProperties("database")
public record DatabaseProperties(String host, String port, String name, String username, String password,
                                 boolean allowPublicPassword) {

    /** Passwords published in this repository, now or in its history. */
    private static final Set<String> PUBLIC_PASSWORDS = Set.of("rootroot", "local-well-eater");

    List<String> problems() {
        List<String> problems = new ArrayList<>();
        ConfigurationCheck.requireValue(problems, "WELL_EATER_DATABASE_HOST", host);
        ConfigurationCheck.requireValue(problems, "WELL_EATER_DATABASE_PORT", port);
        ConfigurationCheck.requireValue(problems, "WELL_EATER_DATABASE", name);
        ConfigurationCheck.requireValue(problems, "WELL_EATER_DATABASE_USER", username);
        ConfigurationCheck.requireValue(problems, "WELL_EATER_DATABASE_PASSWORD", password);
        if (!allowPublicPassword && password != null && PUBLIC_PASSWORDS.contains(password)) {
            problems.add("WELL_EATER_DATABASE_PASSWORD is a default password published in the repository; change it in the database and here");
        }
        return problems;
    }

    @Override
    public String toString() {
        return "DatabaseProperties[host=%s, port=%s, name=%s]".formatted(host, port, name);
    }
}
