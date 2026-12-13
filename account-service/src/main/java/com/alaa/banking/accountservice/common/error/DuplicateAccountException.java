package com.alaa.banking.accountservice.common.error;

/** The caller already has a non-CLOSED account with this type and currency (ADR-0004). Maps to 409. */
public class DuplicateAccountException extends RuntimeException {

    public DuplicateAccountException(String type, String currency) {
        super("An open " + type + " account in " + currency + " already exists");
    }
}
