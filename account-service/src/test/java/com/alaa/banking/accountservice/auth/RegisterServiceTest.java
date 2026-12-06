package com.alaa.banking.accountservice.auth;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.alaa.banking.accountservice.user.User;
import com.alaa.banking.accountservice.user.UserRepository;
import java.sql.SQLException;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Deterministic tests for how registration translates database integrity failures.
 *
 * <p>The concurrency test in {@link AuthControllerTest} shows the race is handled end to end, but
 * whether a given run reaches the unique-index path depends on timing. These tests force each
 * branch: only a {@code uq_users_email} violation is a domain conflict; anything else is a bug
 * and must propagate unchanged (it must never be disguised as a 409).
 */
class RegisterServiceTest {

    private static final RegisterRequest REQUEST = new RegisterRequest("user@example.com", "s3cret-password");

    private final UserRepository userRepository = mock(UserRepository.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final RegisterService registerService = new RegisterService(userRepository, passwordEncoder);

    @BeforeEach
    void emailLooksFreeAtCheckTime() {
        // Simulates losing the race: the fast-path check passes, then the insert fails.
        when(userRepository.existsByEmailIgnoreCase(anyString())).thenReturn(false);
        when(passwordEncoder.encode(anyString())).thenReturn("hashed");
    }

    @Test
    void shouldRethrowUnchangedWhenAnotherConstraintIsViolated() {
        DataIntegrityViolationException otherViolation = integrityViolation("users_password_hash_not_null");
        when(userRepository.saveAndFlush(any(User.class))).thenThrow(otherViolation);

        assertThatThrownBy(() -> registerService.register(REQUEST)).isSameAs(otherViolation);
    }

    @Test
    void shouldRethrowUnchangedWhenViolationHasNoConstraintCause() {
        DataIntegrityViolationException causeless = new DataIntegrityViolationException("integrity failure");
        when(userRepository.saveAndFlush(any(User.class))).thenThrow(causeless);

        assertThatThrownBy(() -> registerService.register(REQUEST)).isSameAs(causeless);
    }

    @Test
    @Disabled("TODO(human): write the act + assert for the uq_users_email translation")
    void shouldThrowEmailAlreadyRegisteredWhenUniqueEmailIndexIsViolated() {
        // Arrange (ready): the insert loses the race on the unique email index.
        DataIntegrityViolationException duplicateEmail =
                integrityViolation(RegisterService.UNIQUE_EMAIL_CONSTRAINT);
        when(userRepository.saveAndFlush(any(User.class))).thenThrow(duplicateEmail);

        // TODO(human): Act + Assert.
        //  - Which exception type should register(REQUEST) throw here, and why not the original?
        //  - What should its message contain (see EmailAlreadyRegisteredException)?
        //  Then remove @Disabled.
    }

    /** A Spring integrity violation caused by Hibernate's constraint violation, as JPA surfaces it. */
    private static DataIntegrityViolationException integrityViolation(String constraintName) {
        SQLException sqlException = new SQLException("constraint violated", "23505");
        ConstraintViolationException hibernateViolation =
                new ConstraintViolationException("could not execute statement", sqlException, constraintName);
        return new DataIntegrityViolationException("could not execute statement", hibernateViolation);
    }
}
