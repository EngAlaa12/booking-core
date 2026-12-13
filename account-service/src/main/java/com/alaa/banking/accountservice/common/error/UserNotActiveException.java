package com.alaa.banking.accountservice.common.error;

/**
 * The caller's token is valid and the user exists, but the user is not ACTIVE (ADR-0005).
 *
 * <p>Maps to 403: the identity is known, so re-authenticating would not help. Deliberately not a
 * Spring {@code AccessDeniedException}, so the problem title can say exactly why access is refused.
 */
public class UserNotActiveException extends RuntimeException {

    public UserNotActiveException() {
        super("The user account is not active");
    }
}
