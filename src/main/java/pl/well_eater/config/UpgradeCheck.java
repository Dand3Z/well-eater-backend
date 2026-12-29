package pl.well_eater.config;

import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;

/**
 * Looks for existing data that a pending migration would reject, before any migration starts, and never changes it.
 * The comment in V13 calls it UsernameCollisionCheck; an applied migration cannot be edited.
 * A migration that fails halfway would leave a record in Flyway that blocks the next starts until it is repaired.
 */
@Configuration(proxyBeanMethods = false)
class UpgradeCheck {

    private static final int REPORTED_ROWS = 20;

    /** The query returns ids and a description of rows that the given migration does not accept together. */
    private record Check(String migration, String problem, String query) {
    }

    // Names are compared as V13 will write them, because it runs before the later migrations.
    private static final List<Check> CHECKS = List.of(
            new Check("13", "Accounts with id %s would all be named '%s'", """
                    SELECT GROUP_CONCAT(id ORDER BY id SEPARATOR ', '), LOWER(TRIM(username)) AS name
                    FROM users GROUP BY name HAVING COUNT(*) > 1"""),
            new Check("14", "Rows of diet_days with id %s are the same day: %s", """
                    SELECT GROUP_CONCAT(id ORDER BY id SEPARATOR ', '), CONCAT(diet_date, ' of ', LOWER(TRIM(username))) AS day
                    FROM diet_days GROUP BY day HAVING COUNT(*) > 1"""),
            new Check("15", "Rows of meals with id %s are the same meal: %s", """
                    SELECT GROUP_CONCAT(id ORDER BY id SEPARATOR ', '), CONCAT(type, ' of day ', diet_day_id) AS meal
                    FROM meals WHERE diet_day_id IS NOT NULL GROUP BY meal HAVING COUNT(*) > 1"""),
            new Check("16", "Rows of meal_foods with id %s are the same product in a meal: %s", """
                    SELECT GROUP_CONCAT(id ORDER BY id SEPARATOR ', '), CONCAT('product ', food_id, ' in meal ', meal_id) AS position
                    FROM meal_foods GROUP BY position HAVING COUNT(*) > 1"""));

    @Bean
    FlywayMigrationStrategy checkDataBeforeMigration() {
        return flyway -> {
            MigrationInfo current = flyway.info().current();
            if (current != null) {
                List<String> problems = findProblems(current.getVersion(), new JdbcTemplate(flyway.getConfiguration().getDataSource()));
                if (!problems.isEmpty()) {
                    problems.add("Nothing was changed; see README.md, section \"Aktualizacja bazy z wersji 1.0\"");
                    throw new InvalidConfigurationException(problems);
                }
            }
            flyway.migrate();
        };
    }

    private static List<String> findProblems(MigrationVersion current, JdbcTemplate database) {
        List<String> problems = new ArrayList<>();
        for (Check check : CHECKS) {
            if (current.compareTo(MigrationVersion.fromVersion(check.migration())) < 0) {
                List<String> found = database.query(check.query(), (row, index) -> check.problem().formatted(row.getString(1), row.getString(2)));
                problems.addAll(found.subList(0, Math.min(found.size(), REPORTED_ROWS)));
                if (found.size() > REPORTED_ROWS) {
                    problems.add("... and " + (found.size() - REPORTED_ROWS) + " more like the line above");
                }
            }
        }
        return problems;
    }
}
