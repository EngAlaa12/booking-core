package com.alaa.banking.accountservice.account;

import java.time.Instant;
import java.util.UUID;

/** Public view of an account. Never exposes the owner id or the optimistic-lock version. */
public record AccountResponse(
        UUID id,
        AccountType type,
        String currency,
        AccountStatus status,
        Instant createdAt
) {

    public static AccountResponse from(Account account) {
        return new AccountResponse(account.getId(), account.getType(), account.getCurrency(),
                account.getStatus(), account.getCreatedAt());
    }
}
