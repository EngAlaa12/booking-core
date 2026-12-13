package com.alaa.banking.accountservice.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.alaa.banking.accountservice.TestcontainersConfiguration;
import com.alaa.banking.accountservice.currency.Currency;
import com.alaa.banking.accountservice.currency.CurrencyRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.postgresql.PGConnection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Proves the Stage 2 schema (V2 currencies, V3 accounts) enforces the ADR-0004 invariants in the
 * database itself, independent of any Java code path. Constraint names are asserted because the
 * service translates violations by name: renaming one silently would turn a 409 into a 500.
 *
 * <p>Uses the same context as {@code AccountServiceApplicationTests}, which also proves the
 * entities map under {@code ddl-auto: validate}.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class AccountSchemaTest {

    private static final String OPEN_ACCOUNT_INDEX = "uq_accounts_owner_currency_type_open";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private CurrencyRepository currencyRepository;

    // --- currencies (V2) ---

    @Test
    void shouldSeedAedAndUsdAsActiveWithTwoMinorUnits() {
        assertThat(currencyRepository.findAllById(List.of("AED", "USD")))
                .extracting(Currency::getCode, Currency::getMinorUnits, Currency::isActive)
                .containsExactlyInAnyOrder(
                        tuple("AED", (short) 2, true),
                        tuple("USD", (short) 2, true));
    }

    @Test
    void shouldRejectCurrencyCodeThatIsNotThreeUppercaseLetters() {
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO currencies (code, minor_units, active) VALUES ('eur', 2, true)"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_currencies_code_format");
    }

    @Test
    void shouldRejectNegativeMinorUnits() {
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO currencies (code, minor_units, active) VALUES ('XTS', -1, true)"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_currencies_minor_units");
    }

    // --- accounts (V3): checks and foreign keys ---

    @Test
    void shouldRejectUnknownAccountType() {
        UUID userId = insertUser();

        assertThatThrownBy(() -> insertAccount(userId, "SYSTEM", "AED", "ACTIVE"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_accounts_type");
    }

    @Test
    void shouldRejectUnknownAccountStatus() {
        UUID userId = insertUser();

        assertThatThrownBy(() -> insertAccount(userId, "CHECKING", "AED", "OPEN"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ck_accounts_status");
    }

    @Test
    void shouldRejectCurrencyThatIsNotInReferenceTable() {
        UUID userId = insertUser();

        assertThatThrownBy(() -> insertAccount(userId, "CHECKING", "EUR", "ACTIVE"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_accounts_currency");
    }

    @Test
    void shouldRejectAccountForUnknownUser() {
        assertThatThrownBy(() -> insertAccount(UUID.randomUUID(), "CHECKING", "AED", "ACTIVE"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_accounts_user");
    }

    @Test
    void shouldRejectDeletingUserWhoOwnsAnAccount() {
        UUID userId = insertUser();
        insertAccount(userId, "CHECKING", "AED", "ACTIVE");

        assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_accounts_user");
    }

    // --- accounts (V3): at most one non-CLOSED account per (user, currency, type) ---

    @Test
    void shouldRejectSecondOpenAccountWithSameOwnerCurrencyAndType() {
        UUID userId = insertUser();
        insertAccount(userId, "CHECKING", "AED", "ACTIVE");

        assertThatThrownBy(() -> insertAccount(userId, "CHECKING", "AED", "ACTIVE"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(OPEN_ACCOUNT_INDEX);
    }

    @Test
    void shouldTreatFrozenAccountAsOpen() {
        UUID userId = insertUser();
        insertAccount(userId, "CHECKING", "AED", "FROZEN");

        assertThatThrownBy(() -> insertAccount(userId, "CHECKING", "AED", "ACTIVE"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(OPEN_ACCOUNT_INDEX);
    }

    @Test
    void shouldAllowNewOpenAccountWhenTheSameOneIsClosed() {
        UUID userId = insertUser();
        insertAccount(userId, "CHECKING", "AED", "CLOSED");
        insertAccount(userId, "CHECKING", "AED", "CLOSED");

        insertAccount(userId, "CHECKING", "AED", "ACTIVE");

        assertThat(countAccounts(userId)).isEqualTo(3);
    }

    @Test
    void shouldAllowOpenAccountsThatDifferInTypeCurrencyOrOwner() {
        UUID userId = insertUser();
        UUID otherUserId = insertUser();

        insertAccount(userId, "CHECKING", "AED", "ACTIVE");
        insertAccount(userId, "SAVINGS", "AED", "ACTIVE");
        insertAccount(userId, "CHECKING", "USD", "ACTIVE");
        insertAccount(otherUserId, "CHECKING", "AED", "ACTIVE");

        assertThat(countAccounts(userId)).isEqualTo(3);
        assertThat(countAccounts(otherUserId)).isEqualTo(1);
    }

    /**
     * Two transactions insert the same open account at the same time (double-click, retry). Neither
     * can see the other's uncommitted row, so only the unique index can decide. The second insert
     * must wait for the first transaction, then fail once it commits; exactly one row survives.
     */
    @Test
    void shouldCommitExactlyOneOfTwoConcurrentInsertsOfTheSameOpenAccount() throws Exception {
        UUID userId = insertUser();
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection first = dataSource.getConnection(); Connection second = dataSource.getConnection()) {
            first.setAutoCommit(false);
            second.setAutoCommit(false);
            insertAccount(first, userId); // uncommitted: holds the index entry

            Future<?> secondInsert = pool.submit(() -> {
                insertAccount(second, userId);
                second.commit();
                return null;
            });

            // The second insert is waiting on the first transaction's index entry: not failed, not
            // committed, and not merely "not started yet".
            awaitLockWait(second.unwrap(PGConnection.class).getBackendPID());
            assertThat(secondInsert).isNotDone();

            first.commit();

            assertThatThrownBy(() -> secondInsert.get(10, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(SQLException.class)
                    .hasMessageContaining(OPEN_ACCOUNT_INDEX);
            second.rollback();
        } finally {
            pool.shutdownNow();
        }

        assertThat(countAccounts(userId)).isEqualTo(1);
    }

    // --- JPA mapping ---

    @Test
    void shouldPersistNewAccountAsActiveWithInitialVersion() {
        UUID userId = insertUser();

        Account saved = accountRepository.saveAndFlush(new Account(userId, AccountType.SAVINGS, "USD"));

        Account loaded = accountRepository.findById(saved.getId()).orElseThrow();
        assertThat(loaded.getUserId()).isEqualTo(userId);
        assertThat(loaded.getType()).isEqualTo(AccountType.SAVINGS);
        assertThat(loaded.getCurrency()).isEqualTo("USD");
        assertThat(loaded.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(loaded.getVersion()).isZero();
        assertThat(loaded.getCreatedAt()).isNotNull();
    }

    /** Polls PostgreSQL until the given backend is blocked waiting for a lock (fails after 10 s). */
    private void awaitLockWait(int backendPid) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            String waitEventType = jdbcTemplate.queryForObject(
                    "SELECT wait_event_type FROM pg_stat_activity WHERE pid = ?", String.class, backendPid);
            if ("Lock".equals(waitEventType)) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("second insert never waited on a lock: the index did not serialize the inserts");
    }

    private UUID insertUser() {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO users (id, email, password_hash) VALUES (?, ?, 'not-a-real-hash')",
                id, "user-" + id + "@example.com");
        return id;
    }

    private void insertAccount(UUID userId, String type, String currency, String status) {
        jdbcTemplate.update("INSERT INTO accounts (id, user_id, type, currency, status) VALUES (?, ?, ?, ?, ?)",
                UUID.randomUUID(), userId, type, currency, status);
    }

    private static void insertAccount(Connection connection, UUID userId) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO accounts (id, user_id, type, currency, status) VALUES (?, ?, 'CHECKING', 'AED', 'ACTIVE')")) {
            insert.setObject(1, UUID.randomUUID());
            insert.setObject(2, userId);
            insert.executeUpdate();
        }
    }

    private int countAccounts(UUID userId) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM accounts WHERE user_id = ?", Integer.class, userId);
    }
}
