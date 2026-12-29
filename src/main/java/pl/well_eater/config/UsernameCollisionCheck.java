package pl.well_eater.config;

import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

/**
 * Looks for accounts that V13 would give the same name, e.g. "Jan" and "jan", before any migration starts.
 * A migration that fails halfway would leave a record in Flyway that blocks the next starts until it is repaired.
 */
@Configuration(proxyBeanMethods = false)
class UsernameCollisionCheck {

    private static final MigrationVersion UNIFYING_MIGRATION = MigrationVersion.fromVersion("13");
    private static final String COLLISIONS = """
            SELECT LOWER(TRIM(username)) AS new_name, GROUP_CONCAT(id ORDER BY id SEPARATOR ', ') AS ids
            FROM users GROUP BY new_name HAVING COUNT(*) > 1""";

    @Bean
    FlywayMigrationStrategy checkUsernamesBeforeMigration() {
        return flyway -> {
            MigrationInfo current = flyway.info().current();
            if (current != null && current.getVersion().compareTo(UNIFYING_MIGRATION) < 0) {
                List<String> collisions = new JdbcTemplate(flyway.getConfiguration().getDataSource()).query(COLLISIONS,
                        (row, index) -> "Accounts with id %s would all be named '%s'; rename all but one, see README.md, section \"Zasady kont\""
                                .formatted(row.getString("ids"), row.getString("new_name")));
                if (!collisions.isEmpty()) {
                    throw new InvalidConfigurationException(collisions);
                }
            }
            flyway.migrate();
        };
    }
}
