package com.alaa.banking.accountservice;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The context's own database is migrated from empty. Existing environments, such as a local
 * Compose database from Stage 1, already hold V1 and real users. This proves the Stage 2
 * migrations also apply on top of that state without touching existing rows.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class MigrationUpgradeTest {

    private static final String SCHEMA = "upgrade_from_v1";

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void shouldApplyStage2MigrationsOnDatabaseThatAlreadyHasUsers() {
        flyway().target("1").load().migrate();
        UUID existingUser = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO " + SCHEMA + ".users (id, email, password_hash) VALUES (?, ?, 'hash')",
                existingUser, "existing@example.com");

        MigrateResult result = flyway().load().migrate();

        assertThat(result.success).isTrue();
        assertThat(result.migrations).extracting(migration -> migration.version)
                .containsExactly("2", "3");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM " + SCHEMA + ".users WHERE id = ?", Integer.class, existingUser))
                .isEqualTo(1);
        assertThat(jdbcTemplate.queryForList("SELECT code FROM " + SCHEMA + ".currencies ORDER BY code", String.class))
                .containsExactly("AED", "USD");
        assertThat(jdbcTemplate.queryForList(
                "SELECT indexname FROM pg_indexes WHERE schemaname = ? AND tablename = 'accounts'",
                String.class, SCHEMA))
                .contains("uq_accounts_owner_currency_type_open", "ix_accounts_user_created");
    }

    private FluentConfiguration flyway() {
        return Flyway.configure()
                .dataSource(dataSource)
                .schemas(SCHEMA)
                .cleanDisabled(true);
    }
}
