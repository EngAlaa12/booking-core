package com.alaa.banking.accountservice.auth;

import com.alaa.banking.accountservice.common.error.EmailAlreadyRegisteredException;
import com.alaa.banking.accountservice.user.User;
import com.alaa.banking.accountservice.user.UserRepository;
import java.util.Locale;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegisterService {

    /** Unique index on lower(email), created in V1__create_users_table.sql. */
    static final String UNIQUE_EMAIL_CONSTRAINT = "uq_users_email";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public RegisterService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * Registers a user with a unique (case-insensitive) email.
     *
     * <p>The existence check is only a fast path for the common case. Concurrent requests for
     * the same email can all pass it, so the database unique index is the real guarantee; a
     * violation of that index is translated into the same domain conflict (409).
     */
    @Transactional
    public UserResponse register(RegisterRequest request) {
        String email = normalize(request.email());
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new EmailAlreadyRegisteredException(email);
        }
        User user = new User(email, passwordEncoder.encode(request.password()));
        try {
            // Flush now so a constraint violation surfaces here, not later at commit time
            // outside this method where it could no longer be translated.
            return UserResponse.from(userRepository.saveAndFlush(user));
        } catch (DataIntegrityViolationException ex) {
            if (isUniqueEmailViolation(ex)) {
                throw new EmailAlreadyRegisteredException(email);
            }
            throw ex; // other integrity failures (e.g. NOT NULL) are bugs, not conflicts
        }
    }

    private static boolean isUniqueEmailViolation(DataIntegrityViolationException ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                return UNIQUE_EMAIL_CONSTRAINT.equalsIgnoreCase(violation.getConstraintName());
            }
        }
        return false;
    }

    private String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
