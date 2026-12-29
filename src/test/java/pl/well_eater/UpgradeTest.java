package pl.well_eater;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import pl.well_eater.config.InvalidConfigurationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Upgrades separate databases that contain accounts created by version 1.0. */
class UpgradeTest extends IntegrationTest {
    @Autowired FlywayMigrationStrategy migration;

    @Test
    void renamesAccountTogetherWithItsDiaryAndProducts() {
        var old = databaseOfVersion1("renaming", "utf8mb4_0900_ai_ci");
        addAccount(old, "Jan");
        addAccount(old, "Żaneta ");
        addAccount(old, "anna");
        addProduct(old, "system");

        migration.migrate(flyway(old));

        for (String column : new String[]{"username from users", "username from diet_days", "added_by from foods where added_by <> 'system'"}) {
            assertThat(old.queryForList("select " + column, String.class)).as(column).containsExactlyInAnyOrder("jan", "żaneta", "anna");
        }
        assertThat(old.queryForObject("select count(*) from foods where cast(added_by as binary) = 'system'", Integer.class)).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"utf8mb4_0900_as_cs, Jan", "utf8mb4_0900_ai_ci, ' jan'"})
    void stopsBeforeChangingAnythingWhenNamesCollide(String collation, String secondName) {
        var old = databaseOfVersion1("collision_" + Math.abs(secondName.hashCode()), collation);
        addAccount(old, "jan");
        addAccount(old, secondName);

        for (int attempt = 0; attempt < 2; attempt++) {
            assertThatThrownBy(() -> migration.migrate(flyway(old))).isInstanceOf(InvalidConfigurationException.class)
                    .hasMessageContaining("jan").hasMessageContaining("id");
        }
        assertThat(old.queryForList("select username from users", String.class)).containsExactlyInAnyOrder("jan", secondName);
        assertThat(old.queryForObject("select max(cast(version as unsigned)) from flyway_schema_history", Integer.class)).isEqualTo(12);

        old.update("update users set username = 'jan2' where username = ?", secondName);
        old.update("update diet_days set username = 'jan2' where username = ?", secondName);
        migration.migrate(flyway(old));
        assertThat(old.queryForList("select username from users", String.class)).containsExactlyInAnyOrder("jan", "jan2");
    }

    @Test
    void reportsDuplicatesInsteadOfDeletingThem() {
        var old = databaseOfVersion1("duplicates", "utf8mb4_0900_ai_ci");
        addAccount(old, "jan");
        old.update("insert into diet_days (diet_date, username) values ('2026-12-29', 'Jan '), ('2026-12-30', 'jan')");
        old.update("insert into meals (type, diet_day_id) values ('LUNCH', 1), ('LUNCH', 1), ('DINNER', 1), ('LUNCH', 3)");
        old.update("insert into meal_foods (meal_id, food_id, amount) values (3, 1, 100), (3, 1, 50), (4, 1, 100)");

        assertThatThrownBy(() -> migration.migrate(flyway(old))).isInstanceOf(InvalidConfigurationException.class)
                .hasMessageContaining("diet_days with id 1, 2").hasMessageContaining("meals with id 1, 2")
                .hasMessageContaining("meal_foods with id 1, 2").hasMessageNotContaining("id 1, 2, 3");
        assertThat(old.queryForObject("select max(cast(version as unsigned)) from flyway_schema_history", Integer.class)).isEqualTo(12);
        assertThat(old.queryForObject("select (select count(*) from diet_days) + (select count(*) from meals) + (select count(*) from meal_foods)", Integer.class))
                .isEqualTo(3 + 4 + 3);

        old.update("delete from meal_foods where id = 2");
        old.update("delete from meals where id = 2");
        old.update("delete from diet_days where id = 2");
        migration.migrate(flyway(old));

        for (String duplicate : new String[]{"diet_days (diet_date, username) values ('2026-12-29', 'JAN')",
                "meals (type, diet_day_id) values ('LUNCH', 1)", "meal_foods (meal_id, food_id, amount) values (3, 1, 7)"}) {
            assertThatThrownBy(() -> old.update("insert into " + duplicate)).as(duplicate).isInstanceOf(DuplicateKeyException.class);
        }
    }

    private static JdbcTemplate databaseOfVersion1(String name, String collation) {
        connect(MYSQL.getDatabaseName()).execute("create database " + name + " collate " + collation);
        var database = connect(name);
        Flyway.configure().dataSource(database.getDataSource()).target("12").load().migrate();
        return database;
    }

    private static JdbcTemplate connect(String database) {
        String url = "jdbc:mysql://%s:%d/%s?allowPublicKeyRetrieval=true".formatted(MYSQL.getHost(), MYSQL.getMappedPort(3306), database);
        return new JdbcTemplate(new DriverManagerDataSource(url, "root", MYSQL.getPassword()));
    }

    private static Flyway flyway(JdbcTemplate database) {
        return Flyway.configure().dataSource(database.getDataSource()).load();
    }

    private static void addAccount(JdbcTemplate database, String username) {
        database.update("insert into users (username, password, roles) values (?, 'hash', 'ROLE_USER')", username);
        database.update("insert into diet_days (diet_date, username) values ('2026-12-29', ?)", username);
        addProduct(database, username);
    }

    private static void addProduct(JdbcTemplate database, String addedBy) {
        database.update("insert into macronutrients (kcal, proteins, fats, carbs) values (1, 1, 1, 1)");
        database.update("insert into foods (name, category, type, unit, added_by, macronutrients_id) select 'Test', 'MILK', 'SIMPLE_PRODUCT', 'G', ?, max(id) from macronutrients", addedBy);
    }
}
