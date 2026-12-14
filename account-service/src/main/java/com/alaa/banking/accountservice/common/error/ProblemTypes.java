package com.alaa.banking.accountservice.common.error;

import java.net.URI;

/**
 * Stable problem {@code type} identifiers (RFC 9457 §3.1.1; catalogue in docs/api/problem-types.md).
 * {@code tag:} URIs (RFC 4151) identify a problem without promising a web page behind it. Clients
 * may branch on these values, so they never change once published. Other errors use about:blank.
 */
public final class ProblemTypes {

    private static final String PREFIX = "tag:engalaa12.github.io,2026:problems/";

    public static final URI DUPLICATE_ACCOUNT = URI.create(PREFIX + "duplicate-account");
    public static final URI UNSUPPORTED_CURRENCY = URI.create(PREFIX + "unsupported-currency");

    private ProblemTypes() {
    }
}
