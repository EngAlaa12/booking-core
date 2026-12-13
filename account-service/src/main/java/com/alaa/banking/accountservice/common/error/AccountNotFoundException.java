package com.alaa.banking.accountservice.common.error;

/**
 * No account with this id belongs to the caller. Deliberately the same for "does not exist" and
 * "belongs to another user", so the API never confirms that someone else's id is real. Maps to 404.
 */
public class AccountNotFoundException extends RuntimeException {

    public AccountNotFoundException() {
        super("No account with this id was found");
    }
}
