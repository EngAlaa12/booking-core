package com.alaa.banking.accountservice.user;

import com.alaa.banking.accountservice.common.error.InvalidCredentialsException;
import com.alaa.banking.accountservice.common.error.UserNotActiveException;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The one place that decides whether the caller behind a valid token may still act (ADR-0005).
 *
 * <p>A JWT proves who the caller was at login, not that the user still exists or is still ACTIVE.
 * Every authenticated use case in account-service calls {@link #requireActive(UUID)} first, so a
 * user disabled after login cannot keep acting until the token expires.
 *
 * <p>It has no {@code @Transactional} of its own: it runs in the caller's transaction, so a write
 * use case reads the user and writes its rows in one transaction.
 */
@Service
public class ActiveUserService {

    private final UserRepository userRepository;

    public ActiveUserService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    /**
     * Returns the token's user if it may act.
     *
     * @param userId the token subject
     * @return the loaded user, so callers do not read it a second time
     * @throws InvalidCredentialsException (401) if the user no longer exists: the identity is gone
     * @throws UserNotActiveException (403) if the user exists but is not ACTIVE
     */
    public User requireActive(UUID userId) {
        // TODO(human): implement the status re-check from ADR-0005.
        //  1. Load the user by id. Missing user -> InvalidCredentialsException (401, as /me does today).
        //  2. Any status other than ACTIVE -> UserNotActiveException (403). Fail closed: a status
        //     added later (e.g. LOCKED) must be rejected without changing this method.
        //  3. Otherwise return the user.
        //  ActiveUserServiceTest and AuthControllerTest stay red until this is written.
        throw new UnsupportedOperationException("TODO(human): implement requireActive (#17)");
    }
}
