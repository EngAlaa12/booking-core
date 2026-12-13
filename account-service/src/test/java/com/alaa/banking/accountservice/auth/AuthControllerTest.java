package com.alaa.banking.accountservice.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.alaa.banking.accountservice.TestcontainersConfiguration;
import com.alaa.banking.accountservice.user.UserRepository;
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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
class AuthControllerTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserRepository userRepository;

    @Test
    void registerCreatesUserAndReturnsIt() {
        RegisterRequest request = new RegisterRequest(uniqueEmail(), "s3cret-password");

        ResponseEntity<UserResponse> response = restTemplate.postForEntity(
                "/api/v1/auth/register", request, UserResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().email()).isEqualTo(request.email());
        assertThat(response.getBody().id()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo("ACTIVE");
    }

    @Test
    void registerWithDuplicateEmailReturnsConflict() {
        String email = uniqueEmail();
        RegisterRequest request = new RegisterRequest(email, "s3cret-password");
        restTemplate.postForEntity("/api/v1/auth/register", request, UserResponse.class);

        ResponseEntity<Map> response = restTemplate.postForEntity(
                "/api/v1/auth/register", request, Map.class);

        assertProblem(response, HttpStatus.CONFLICT, "/api/v1/auth/register");
    }

    /**
     * Concurrent sign-ups with the same email (double-click, client retry) all pass the
     * existence check during the slow BCrypt hash, so only the database unique index decides.
     * Exactly one must succeed, every loser must get a 409 problem (never a 500), and exactly
     * one row may be stored.
     */
    @Test
    void shouldReturnOneCreatedAndRestConflictWhenSameEmailRegisteredConcurrently() throws Exception {
        int attempts = 8; // below Hikari's default pool size (10), so requests truly overlap
        String email = uniqueEmail();
        RegisterRequest request = new RegisterRequest(email, "s3cret-password");
        CountDownLatch startGate = new CountDownLatch(1);
        List<ResponseEntity<Map>> responses = new ArrayList<>();

        // Not try-with-resources: close() waits for every task, so a hung request would block
        // the test past its timeout. shutdownNow() interrupts stragglers instead.
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        try {
            List<Future<ResponseEntity<Map>>> results = new ArrayList<>();
            for (int i = 0; i < attempts; i++) {
                results.add(pool.submit(() -> {
                    startGate.await();
                    return restTemplate.postForEntity("/api/v1/auth/register", request, Map.class);
                }));
            }
            startGate.countDown(); // release all requests at once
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
                .filter(response -> response.getStatusCode().value() == HttpStatus.CONFLICT.value())
                .forEach(response -> assertProblem(response, HttpStatus.CONFLICT, "/api/v1/auth/register"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM users WHERE lower(email) = lower(?)", Integer.class, email))
                .isEqualTo(1);
    }

    @Test
    void registerWithInvalidPayloadReturnsBadRequest() {
        RegisterRequest request = new RegisterRequest("not-an-email", "short");

        ResponseEntity<Map> response = restTemplate.postForEntity(
                "/api/v1/auth/register", request, Map.class);

        assertProblem(response, HttpStatus.BAD_REQUEST, "/api/v1/auth/register");
        assertThat((List<Map<String, Object>>) response.getBody().get("errors"))
                .extracting(error -> error.get("field"))
                .containsExactlyInAnyOrder("email", "password");
        // Field errors carry messages only, never the rejected values (e.g. passwords).
        assertThat(response.getBody().toString()).doesNotContain("short");
    }

    @Test
    void shouldReturnBadRequestProblemWhenBodyIsMalformedJson() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);

        ResponseEntity<Map> response = restTemplate.postForEntity(
                "/api/v1/auth/register", new HttpEntity<>("{not json", headers), Map.class);

        assertProblem(response, HttpStatus.BAD_REQUEST, "/api/v1/auth/register");
    }

    @Test
    void loginWithCorrectCredentialsReturnsAccessToken() {
        String email = uniqueEmail();
        String password = "s3cret-password";
        restTemplate.postForEntity("/api/v1/auth/register", new RegisterRequest(email, password), UserResponse.class);

        ResponseEntity<LoginResponse> response = restTemplate.postForEntity(
                "/api/v1/auth/login", new LoginRequest(email, password), LoginResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().accessToken()).isNotBlank();
        assertThat(response.getBody().tokenType()).isEqualTo("Bearer");
        assertThat(response.getBody().expiresInSeconds()).isPositive();
    }

    @Test
    void loginWithWrongPasswordReturnsUnauthorized() {
        String email = uniqueEmail();
        restTemplate.postForEntity("/api/v1/auth/register", new RegisterRequest(email, "s3cret-password"), UserResponse.class);

        ResponseEntity<Map> response = restTemplate.postForEntity(
                "/api/v1/auth/login", new LoginRequest(email, "wrong-password"), Map.class);

        assertProblem(response, HttpStatus.UNAUTHORIZED, "/api/v1/auth/login");
    }

    @Test
    void loginWithUnknownEmailReturnsUnauthorized() {
        ResponseEntity<Map> response = restTemplate.postForEntity(
                "/api/v1/auth/login", new LoginRequest(uniqueEmail(), "whatever-password"), Map.class);

        assertProblem(response, HttpStatus.UNAUTHORIZED, "/api/v1/auth/login");
    }

    @Test
    void protectedEndpointRejectsRequestWithoutToken() {
        ResponseEntity<Map> response = restTemplate.getForEntity(
                "/api/v1/auth/me", Map.class);

        assertProblem(response, HttpStatus.UNAUTHORIZED, "/api/v1/auth/me");
        assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).startsWith("Bearer");
    }

    @Test
    void protectedEndpointAcceptsRequestWithValidToken() {
        String email = uniqueEmail();
        String password = "s3cret-password";
        restTemplate.postForEntity("/api/v1/auth/register", new RegisterRequest(email, password), UserResponse.class);
        LoginResponse login = restTemplate.postForEntity(
                "/api/v1/auth/login", new LoginRequest(email, password), LoginResponse.class).getBody();
        assertThat(login).isNotNull();

        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(login.accessToken());
        ResponseEntity<UserResponse> response = restTemplate.exchange(
                "/api/v1/auth/me", HttpMethod.GET,
                new HttpEntity<>(headers), UserResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().email()).isEqualTo(email);
    }

    /**
     * A signed, unexpired token can outlive its user. The token alone proves who the caller was
     * at login, not that the user still exists, so the lookup must fail as 401, never 200 or 500.
     */
    @Test
    void shouldReturnUnauthorizedProblemWhenTokenUserNoLongerExists() {
        String email = uniqueEmail();
        String password = "s3cret-password";
        UserResponse registered = restTemplate.postForEntity(
                "/api/v1/auth/register", new RegisterRequest(email, password), UserResponse.class).getBody();
        LoginResponse login = restTemplate.postForEntity(
                "/api/v1/auth/login", new LoginRequest(email, password), LoginResponse.class).getBody();
        assertThat(registered).isNotNull();
        assertThat(login).isNotNull();
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(login.accessToken());
        // Prove the token itself is good, so the 401 below can only come from the deletion.
        assertThat(restTemplate.exchange("/api/v1/auth/me", HttpMethod.GET, new HttpEntity<>(headers),
                UserResponse.class).getStatusCode()).isEqualTo(HttpStatus.OK);

        userRepository.deleteById(registered.id()); // user removed after the token was issued

        ResponseEntity<Map> response = restTemplate.exchange(
                "/api/v1/auth/me", HttpMethod.GET, new HttpEntity<>(headers), Map.class);

        assertProblem(response, HttpStatus.UNAUTHORIZED, "/api/v1/auth/me");
    }

    /**
     * A user disabled after login must not keep acting until the token expires (ADR-0005). The
     * identity is still valid, so the answer is 403, not 401.
     */
    @Test
    void shouldReturnForbiddenProblemWhenTokenUserIsDisabled() {
        String email = uniqueEmail();
        String password = "s3cret-password";
        UserResponse registered = restTemplate.postForEntity(
                "/api/v1/auth/register", new RegisterRequest(email, password), UserResponse.class).getBody();
        LoginResponse login = restTemplate.postForEntity(
                "/api/v1/auth/login", new LoginRequest(email, password), LoginResponse.class).getBody();
        assertThat(registered).isNotNull();
        assertThat(login).isNotNull();
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(login.accessToken());
        // Prove the token itself is good, so the 403 below can only come from the status change.
        assertThat(restTemplate.exchange("/api/v1/auth/me", HttpMethod.GET, new HttpEntity<>(headers),
                UserResponse.class).getStatusCode()).isEqualTo(HttpStatus.OK);

        disable(registered.id()); // disabled after the token was issued

        ResponseEntity<Map> response = restTemplate.exchange(
                "/api/v1/auth/me", HttpMethod.GET, new HttpEntity<>(headers), Map.class);

        assertProblem(response, HttpStatus.FORBIDDEN, "/api/v1/auth/me");
        assertThat(response.getBody().get("title")).isEqualTo("User not active");
    }

    /**
     * Login keeps a generic 401 for a disabled user, identical to a wrong password, so the
     * response does not reveal that the email exists or that the account is disabled.
     */
    @Test
    void shouldReturnSameUnauthorizedProblemAsWrongPasswordWhenDisabledUserLogsIn() {
        String email = uniqueEmail();
        String password = "s3cret-password";
        UserResponse registered = restTemplate.postForEntity(
                "/api/v1/auth/register", new RegisterRequest(email, password), UserResponse.class).getBody();
        assertThat(registered).isNotNull();
        ResponseEntity<Map> wrongPassword = restTemplate.postForEntity(
                "/api/v1/auth/login", new LoginRequest(email, "wrong-password"), Map.class);
        disable(registered.id());

        ResponseEntity<Map> response = restTemplate.postForEntity(
                "/api/v1/auth/login", new LoginRequest(email, password), Map.class);

        assertProblem(response, HttpStatus.UNAUTHORIZED, "/api/v1/auth/login");
        assertThat(response.getBody().get("title")).isEqualTo(wrongPassword.getBody().get("title"));
        assertThat(response.getBody().get("detail")).isEqualTo(wrongPassword.getBody().get("detail"));
    }

    @Test
    void protectedEndpointRejectsInvalidToken() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth("not-a-real-token");
        ResponseEntity<Map> response = restTemplate.exchange(
                "/api/v1/auth/me", HttpMethod.GET,
                new HttpEntity<>(headers), Map.class);

        assertProblem(response, HttpStatus.UNAUTHORIZED, "/api/v1/auth/me");
        assertThat(response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE))
                .startsWith("Bearer")
                .contains("error=\"invalid_token\"");
    }

    @Test
    void jwksEndpointIsPubliclyAccessible() {
        ResponseEntity<String> response = restTemplate.getForEntity("/.well-known/jwks.json", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"keys\"");
    }

    /** Asserts an RFC 9457 problem response: media type, status, title and instance. */
    private void assertProblem(ResponseEntity<Map> response, HttpStatus status, String path) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getHeaders().getContentType())
                .isNotNull()
                .satisfies(type -> assertThat(type.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)).isTrue());
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().get("status")).isEqualTo(status.value());
        assertThat(response.getBody().get("title")).isNotNull();
        assertThat(response.getBody().get("instance")).isEqualTo(path);
    }

    /** No API changes a user's status yet, so tests set it in the database. */
    private void disable(UUID userId) {
        int updated = jdbcTemplate.update("UPDATE users SET status = 'DISABLED' WHERE id = ?", userId);
        assertThat(updated).isEqualTo(1);
    }

    private String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }
}
