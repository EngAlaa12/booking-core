package com.alaa.banking.accountservice.account;

/** Customer account types (ADR-0004). SYSTEM accounts belong to transaction-service, not here. */
public enum AccountType {
    CHECKING,
    SAVINGS
}
