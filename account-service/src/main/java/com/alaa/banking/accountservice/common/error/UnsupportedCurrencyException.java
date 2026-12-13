package com.alaa.banking.accountservice.common.error;

/**
 * The currency code is well-formed but unknown or inactive. Maps to 422: the request is valid
 * syntax, but the server cannot act on it. The code is safe to echo because validation already
 * restricted it to three uppercase letters.
 */
public class UnsupportedCurrencyException extends RuntimeException {

    public UnsupportedCurrencyException(String code) {
        super("Currency " + code + " is not supported");
    }
}
