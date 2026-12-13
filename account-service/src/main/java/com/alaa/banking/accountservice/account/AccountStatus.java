package com.alaa.banking.accountservice.account;

/**
 * Account lifecycle (ADR-0004). New accounts are ACTIVE; no Stage 2 endpoint changes status.
 * FROZEN still counts as open for the one-open-account-per-(type, currency) rule; CLOSED is final.
 */
public enum AccountStatus {
    ACTIVE,
    FROZEN,
    CLOSED
}
