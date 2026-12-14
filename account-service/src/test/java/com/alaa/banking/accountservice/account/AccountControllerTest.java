package com.alaa.banking.accountservice.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.alaa.banking.accountservice.TestcontainersConfiguration;
import com.alaa.banking.accountservice.auth.LoginRequest;
import com.alaa.banking.accountservice.auth.LoginResponse;
import com.alaa.banking.accountservice.auth.RegisterRequest;
import com.alaa.banking.accountservice.auth.UserResponse;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * End-to-end behavior of {@code /api/v1/accounts} (B1 create, B2 read) (docs/features/stage2-accounts.md §3): real HTTP,
 * real security filter chain, real PostgreSQL.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
class AccountControllerTest {

    private static final String ACCOUNTS = "/api/v1/accounts";
    private static final String DUPLICATE_ACCOUNT_TYPE = "tag:engalaa12.github.io,2026:problems/duplicate-account";
    private static final String UNSUPPORTED_CURRENCY_TYPE =
            "tag:engalaa12.github.io,2026:problems/unsupported-currency";
    private static final String PASSWORD = "s3cret-password";

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void inactiveCurrencyExists() {
        // XTS is the ISO 4217 code reserved for testing; stored inactive so it must be refused.
        jdbcTemplate.update("INSERT INTO currencies (code, minor_units, active) VALUES ('XTS', 0, FALSE) "
                + "ON CONFLICT (code) DO NOTHING");
    }

    // --- POST /api/v1/accounts ---

    @Test
    void shouldCreateActiveAccountAndReturnLocation() {
        Caller caller = registerAndLogin();

        ResponseEntity<Map> response = create(caller, "{\"type\":\"CHECKING\",\"currency\":\"AED\"}");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        Map<String, Object> body = response.getBody();
        assertThat(body).containsOnlyKeys("id", "type", "currency", "status", "createdAt");
        assertThat(body).containsEntry("type", "CHECKING")
                .containsEntry("currency", "AED")
                .containsEntry("status", "ACTIVE");
        assertThat(response.getHeaders().getLocation()).hasToString(ACCOUNTS + "/" + body.get("id"));
        assertThat(countAccounts(caller.userId())).isEqualTo(1);
    }

    @Test
    void shouldReturnFieldErrorsWhenTypeAndCurrencyAreMissing() {
        Caller caller = registerAndLogin();

        ResponseEntity<Map> response = create(caller, "{}");

        assertProblem(response, HttpStatus.BAD_REQUEST, ACCOUNTS);
        assertThat(fieldErrors(response)).extracting(error -> error.get("field"))
                .containsExactlyInAnyOrder("type", "currency");
    }

    @ParameterizedTest
    @ValueSource(strings = {"aed", "US", "12$", "AEDX"})
    void shouldReturnFieldErrorWhenCurrencyIsNotThreeUppercaseLetters(String currency) {
        Caller caller = registerAndLogin();

        ResponseEntity<Map> response = create(caller, "{\"type\":\"CHECKING\",\"currency\":\"" + currency + "\"}");

        assertProblem(response, HttpStatus.BAD_REQUEST, ACCOUNTS);
        assertThat(fieldErrors(response)).extracting(error -> error.get("field")).containsExactly("currency");
        assertThat(response.getBody().toString()).doesNotContain(currency); // never echo rejected values
        assertThat(countAccounts(caller.userId())).isZero();
    }

    /** Agreed 2026-12-14: an unknown enum value gets the same errors[] shape as Bean Validation. */
    @ParameterizedTest
    @ValueSource(strings = {"SYSTEM", "checking", "LOAN"})
    void shouldReturnFieldErrorListingAllowedTypesWhenTypeIsUnknown(String type) {
        Caller caller = registerAndLogin();

        ResponseEntity<Map> response = create(caller, "{\"type\":\"" + type + "\",\"currency\":\"AED\"}");

        assertProblem(response, HttpStatus.BAD_REQUEST, ACCOUNTS);
        assertThat(response.getBody().get("title")).isEqualTo("Validation failed");
        List<Map<String, Object>> errors = fieldErrors(response);
        assertThat(errors).extracting(error -> error.get("field")).containsExactly("type");
        assertThat((String) errors.getFirst().get("message")).contains("CHECKING", "SAVINGS");
        assertThat(response.getBody().toString()).doesNotContain(type);
        assertThat(countAccounts(caller.userId())).isZero();
    }

    /** A number or object is not a type name: never bind by ordinal ("type": 1 must not mean SAVINGS). */
    @ParameterizedTest
    @ValueSource(strings = {"1", "0", "99", "{}", "[]", "true"})
    void shouldReturnFieldErrorWhenTypeIsNotAString(String rawType) {
        Caller caller = registerAndLogin();

        ResponseEntity<Map> response = create(caller, "{\"type\":" + rawType + ",\"currency\":\"AED\"}");

        assertProblem(response, HttpStatus.BAD_REQUEST, ACCOUNTS);
        assertThat(fieldErrors(response)).extracting(error -> error.get("field")).containsExactly("type");
        assertThat(countAccounts(caller.userId())).isZero();
    }

    @Test
    void shouldReturnBadRequestWithoutFieldErrorsWhenJsonIsMalformed() {
        Caller caller = registerAndLogin();

        ResponseEntity<Map> response = create(caller, "{\"type\":");

        assertProblem(response, HttpStatus.BAD_REQUEST, ACCOUNTS);
        assertThat(response.getBody()).doesNotContainKey("errors");
    }

    @ParameterizedTest
    @ValueSource(strings = {"EUR", "XTS"}) // unknown; known but inactive
    void shouldReturnUnsupportedCurrencyWhenCurrencyIsUnknownOrInactive(String currency) {
        Caller caller = registerAndLogin();

        ResponseEntity<Map> response = create(caller, "{\"type\":\"CHECKING\",\"currency\":\"" + currency + "\"}");

        assertProblem(response, HttpStatus.UNPROCESSABLE_CONTENT, ACCOUNTS);
        assertThat(response.getBody()).containsEntry("type", UNSUPPORTED_CURRENCY_TYPE)
                .containsEntry("title", "Unsupported currency");
        assertThat(countAccounts(caller.userId())).isZero();
    }

    @Test
    void shouldReturnDuplicateAccountWhenSameOpenAccountExists() {
        Caller caller = registerAndLogin();
        String body = "{\"type\":\"SAVINGS\",\"currency\":\"USD\"}";
        assertThat(create(caller, body).getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<Map> response = create(caller, body);

        assertProblem(response, HttpStatus.CONFLICT, ACCOUNTS);
        assertThat(response.getBody()).containsEntry("type", DUPLICATE_ACCOUNT_TYPE)
                .containsEntry("title", "Account already exists");
        assertThat(countAccounts(caller.userId())).isEqualTo(1);
    }

    @Test
    void shouldAllowOtherTypeOrCurrencyAlongsideExistingAccount() {
        Caller caller = registerAndLogin();
        create(caller, "{\"type\":\"CHECKING\",\"currency\":\"AED\"}");

        assertThat(create(caller, "{\"type\":\"SAVINGS\",\"currency\":\"AED\"}").getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
        assertThat(create(caller, "{\"type\":\"CHECKING\",\"currency\":\"USD\"}").getStatusCode())
                .isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void shouldAllowNewAccountWhenSameAccountIsClosed() {
        Caller caller = registerAndLogin();
        String body = "{\"type\":\"CHECKING\",\"currency\":\"AED\"}";
        create(caller, body);
        // No API closes accounts yet (B4), so the test closes it in the database.
        jdbcTemplate.update("UPDATE accounts SET status = 'CLOSED' WHERE user_id = ?", caller.userId());

        ResponseEntity<Map> response = create(caller, body);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(countAccounts(caller.userId())).isEqualTo(2);
    }

    @Test
    void shouldReturnUnauthorizedWhenTokenIsMissing() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        ResponseEntity<Map> response = restTemplate.postForEntity(ACCOUNTS,
                new HttpEntity<>("{\"type\":\"CHECKING\",\"currency\":\"AED\"}", headers), Map.class);

        assertProblem(response, HttpStatus.UNAUTHORIZED, ACCOUNTS);
    }

    @Test
    void shouldReturnUnauthorizedWhenTokenUserNoLongerExists() {
        Caller caller = registerAndLogin();
        jdbcTemplate.update("DELETE FROM users WHERE id = ?", caller.userId()); // owns no accounts yet

        ResponseEntity<Map> response = create(caller, "{\"type\":\"CHECKING\",\"currency\":\"AED\"}");

        assertProblem(response, HttpStatus.UNAUTHORIZED, ACCOUNTS);
    }

    /**
     * #17 AC 3, authenticated write: a token issued while the user was ACTIVE must not keep working
     * after the user is disabled (ADR-0005), and nothing may be persisted.
     */
    @Test
    void shouldReturnForbiddenAndPersistNothingWhenUserIsDisabledAfterLogin() {
        Caller caller = registerAndLogin();
        // Prove the token itself is good, so the 403 below can only come from the status change.
        assertThat(restTemplate.exchange("/api/v1/auth/me", HttpMethod.GET, new HttpEntity<>(caller.headers()),
                Map.class).getStatusCode()).isEqualTo(HttpStatus.OK);
        jdbcTemplate.update("UPDATE users SET status = 'DISABLED' WHERE id = ?", caller.userId());

        ResponseEntity<Map> response = create(caller, "{\"type\":\"CHECKING\",\"currency\":\"AED\"}");

        assertProblem(response, HttpStatus.FORBIDDEN, ACCOUNTS);
        assertThat(response.getBody()).containsEntry("title", "User not active");
        assertThat(countAccounts(caller.userId())).isZero();
    }

    /**
     * Double-click or client retry: identical requests race past every application check, so only
     * the partial unique index decides. Exactly one 201, every loser a 409 problem (never a 500),
     * exactly one row.
     */
    @Test
    void shouldReturnOneCreatedAndRestConflictWhenSameAccountIsCreatedConcurrently() throws Exception {
        int attempts = 8; // below Hikari's default pool size (10), so requests truly overlap
        Caller caller = registerAndLogin();
        String body = "{\"type\":\"CHECKING\",\"currency\":\"AED\"}";
        CountDownLatch startGate = new CountDownLatch(1);
        List<ResponseEntity<Map>> responses = new ArrayList<>();

        // Not try-with-resources: close() would wait for a hung request past the test's timeout.
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        try {
            List<Future<ResponseEntity<Map>>> results = new ArrayList<>();
            for (int i = 0; i < attempts; i++) {
                results.add(pool.submit(() -> {
                    startGate.await();
                    return create(caller, body);
                }));
            }
            startGate.countDown();
            for (Future<ResponseEntity<Map>> result : results) {
                responses.add(result.get(30, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }

        List<Integer> expected = new ArrayList<>(Collections.nCopies(attempts - 1, 409));
        expected.add(201);
        assertThat(responses).extracting(response -> response.getStatusCode().value())
                .containsExactlyInAnyOrderElementsOf(expected);
        responses.stream()
                .filter(response -> response.getStatusCode() == HttpStatus.CONFLICT)
                .forEach(response -> assertThat(response.getBody()).containsEntry("type", DUPLICATE_ACCOUNT_TYPE));
        assertThat(countAccounts(caller.userId())).isEqualTo(1);
    }

    // --- GET /api/v1/accounts ---

    @Test
    void shouldListOwnAccountsOfEveryStatusOldestFirst() {
        Caller caller = registerAndLogin();
        String first = createdId(caller, "{\"type\":\"CHECKING\",\"currency\":\"AED\"}");
        String second = createdId(caller, "{\"type\":\"SAVINGS\",\"currency\":\"AED\"}");
        String third = createdId(caller, "{\"type\":\"CHECKING\",\"currency\":\"USD\"}");
        jdbcTemplate.update("UPDATE accounts SET status = 'CLOSED' WHERE id = ?", UUID.fromString(second));

        ResponseEntity<List> response = restTemplate.exchange(ACCOUNTS, HttpMethod.GET,
                new HttpEntity<>(caller.headers()), List.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        List<Map<String, Object>> accounts = response.getBody();
        assertThat(accounts).extracting(account -> account.get("id")).containsExactly(first, second, third);
        assertThat(accounts).extracting(account -> account.get("status")).containsExactly("ACTIVE", "CLOSED", "ACTIVE");
        assertThat(accounts).allSatisfy(account ->
                assertThat(account).containsOnlyKeys("id", "type", "currency", "status", "createdAt"));
    }

    @Test
    void shouldListEmptyArrayAndNeverOtherUsersAccounts() {
        Caller owner = registerAndLogin();
        Caller other = registerAndLogin();
        createdId(owner, "{\"type\":\"CHECKING\",\"currency\":\"AED\"}");

        ResponseEntity<List> response = restTemplate.exchange(ACCOUNTS, HttpMethod.GET,
                new HttpEntity<>(other.headers()), List.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEmpty();
    }

    @Test
    void shouldReturnUnauthorizedWhenListingWithoutToken() {
        ResponseEntity<Map> response = restTemplate.getForEntity(ACCOUNTS, Map.class);

        assertProblem(response, HttpStatus.UNAUTHORIZED, ACCOUNTS);
    }

    @Test
    void shouldReturnForbiddenWhenDisabledUserListsAccounts() {
        Caller caller = registerAndLogin();
        jdbcTemplate.update("UPDATE users SET status = 'DISABLED' WHERE id = ?", caller.userId());

        ResponseEntity<Map> response = restTemplate.exchange(ACCOUNTS, HttpMethod.GET,
                new HttpEntity<>(caller.headers()), Map.class);

        assertProblem(response, HttpStatus.FORBIDDEN, ACCOUNTS);
        assertThat(response.getBody()).containsEntry("title", "User not active");
    }

    // --- GET /api/v1/accounts/{id} ---

    @Test
    void shouldReturnOwnAccountById() {
        Caller caller = registerAndLogin();
        Map<String, Object> created = create(caller, "{\"type\":\"SAVINGS\",\"currency\":\"USD\"}").getBody();

        ResponseEntity<Map> response = get(caller, ACCOUNTS + "/" + created.get("id"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo(created);
    }

    /**
     * Probing another user's account id must look exactly like probing an id that does not exist,
     * so the API never confirms that an id is real (no IDOR, no enumeration).
     */
    @Test
    void shouldReturnSameNotFoundForAnotherUsersAccountAsForUnknownId() {
        Caller owner = registerAndLogin();
        Caller other = registerAndLogin();
        String ownersAccount = createdId(owner, "{\"type\":\"CHECKING\",\"currency\":\"AED\"}");
        String unknownAccount = UUID.randomUUID().toString();

        ResponseEntity<Map> notOwned = get(other, ACCOUNTS + "/" + ownersAccount);
        ResponseEntity<Map> unknown = get(other, ACCOUNTS + "/" + unknownAccount);

        assertProblem(notOwned, HttpStatus.NOT_FOUND, ACCOUNTS + "/" + ownersAccount);
        assertProblem(unknown, HttpStatus.NOT_FOUND, ACCOUNTS + "/" + unknownAccount);
        assertThat(notOwned.getBody()).containsEntry("title", "Account not found");
        notOwned.getBody().remove("instance");
        unknown.getBody().remove("instance");
        assertThat(notOwned.getBody()).isEqualTo(unknown.getBody());
    }

    @Test
    void shouldReturnBadRequestWhenIdIsNotUuid() {
        Caller caller = registerAndLogin();

        ResponseEntity<Map> response = get(caller, ACCOUNTS + "/not-a-uuid");

        assertProblem(response, HttpStatus.BAD_REQUEST, ACCOUNTS + "/not-a-uuid");
        assertThat(response.getBody()).containsEntry("detail", "Invalid value for 'id'"); // never echo the value
    }

    @Test
    void shouldReturnForbiddenWhenDisabledUserGetsOwnAccount() {
        Caller caller = registerAndLogin();
        String id = createdId(caller, "{\"type\":\"CHECKING\",\"currency\":\"AED\"}");
        jdbcTemplate.update("UPDATE users SET status = 'DISABLED' WHERE id = ?", caller.userId());

        ResponseEntity<Map> response = get(caller, ACCOUNTS + "/" + id);

        assertProblem(response, HttpStatus.FORBIDDEN, ACCOUNTS + "/" + id);
    }

    // --- helpers ---

    private record Caller(UUID userId, String token) {

        HttpHeaders headers() {
            HttpHeaders headers = new HttpHeaders();
            headers.setBearerAuth(token);
            return headers;
        }
    }

    private Caller registerAndLogin() {
        String email = "user-" + UUID.randomUUID() + "@example.com";
        UserResponse user = restTemplate.postForEntity("/api/v1/auth/register",
                new RegisterRequest(email, PASSWORD), UserResponse.class).getBody();
        LoginResponse login = restTemplate.postForEntity("/api/v1/auth/login",
                new LoginRequest(email, PASSWORD), LoginResponse.class).getBody();
        assertThat(user).isNotNull();
        assertThat(login).isNotNull();
        return new Caller(user.id(), login.accessToken());
    }

    private ResponseEntity<Map> create(Caller caller, String json) {
        HttpHeaders headers = caller.headers();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.postForEntity(ACCOUNTS, new HttpEntity<>(json, headers), Map.class);
    }

    private String createdId(Caller caller, String json) {
        ResponseEntity<Map> response = create(caller, json);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return (String) response.getBody().get("id");
    }

    private ResponseEntity<Map> get(Caller caller, String path) {
        return restTemplate.exchange(path, HttpMethod.GET, new HttpEntity<>(caller.headers()), Map.class);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> fieldErrors(ResponseEntity<Map> response) {
        return (List<Map<String, Object>>) response.getBody().get("errors");
    }

    private int countAccounts(UUID userId) {
        return jdbcTemplate.queryForObject("SELECT count(*) FROM accounts WHERE user_id = ?", Integer.class, userId);
    }

    /** Asserts an RFC 9457 problem response: media type, status, title and instance. */
    private static void assertProblem(ResponseEntity<Map> response, HttpStatus status, String path) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getHeaders().getContentType())
                .isNotNull()
                .satisfies(type -> assertThat(type.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue());
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().get("status")).isEqualTo(status.value());
        assertThat(response.getBody().get("title")).isNotNull();
        assertThat(response.getBody().get("instance")).isEqualTo(path);
    }
}
