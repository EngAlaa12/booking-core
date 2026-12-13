package com.alaa.banking.accountservice.account;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Body of {@code POST /api/v1/accounts}. The currency is not upper-cased for the caller: "aed" is
 * a client error, not a synonym. An unknown {@code type} fails JSON binding before validation runs;
 * {@code GlobalExceptionHandler} reports it in the same {@code errors[]} shape.
 */
public record CreateAccountRequest(

        @NotNull(message = "must not be null")
        AccountType type,

        @NotNull(message = "must not be null")
        @Pattern(regexp = "^[A-Z]{3}$", message = "must be a 3-letter uppercase ISO 4217 code")
        String currency
) {
}
