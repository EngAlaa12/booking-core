package com.alaa.banking.accountservice.common.error;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * Single place that turns exceptions into RFC 9457 problem details ({@code application/problem+json}).
 *
 * <p>Extending {@link ResponseEntityExceptionHandler} gives correct statuses and problem bodies for
 * Spring MVC's own exceptions (malformed JSON → 400, unsupported method → 405, unknown path → 404)
 * instead of letting them fall through to the catch-all 500. Spring Security failures are delegated
 * here by {@link RestAuthenticationEntryPoint} and {@link RestAccessDeniedHandler} so that every
 * error shares one format. Spring fills {@code instance} with the request path when it is not set.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                  HttpHeaders headers,
                                                                  HttpStatusCode status,
                                                                  WebRequest request) {
        // Report which fields failed and why, but never the rejected values (they may be passwords).
        List<Map<String, String>> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> Map.of(
                        "field", error.getField(),
                        "message", Objects.requireNonNullElse(error.getDefaultMessage(), "is invalid")))
                .toList();
        return handleExceptionInternal(ex, validationProblem(ex.getBody(), errors), headers, status, request);
    }

    /**
     * An unknown enum value (e.g. account {@code "type": "SYSTEM"}) fails JSON binding before Bean
     * Validation runs. Report it as a field error in the same {@code errors[]} shape, listing the
     * allowed values but not the rejected one. Malformed JSON and other read failures keep
     * Spring's plain 400 (agreed 2026-12-14).
     */
    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
                                                                  HttpHeaders headers,
                                                                  HttpStatusCode status,
                                                                  WebRequest request) {
        MismatchedInputException enumMismatch = findEnumMismatch(ex);
        if (enumMismatch == null) {
            return super.handleHttpMessageNotReadable(ex, headers, status, request);
        }
        String allowed = Arrays.stream(enumMismatch.getTargetType().getEnumConstants())
                .map(constant -> ((Enum<?>) constant).name())
                .reduce((left, right) -> left + ", " + right)
                .orElse("");
        List<Map<String, String>> errors = List.of(Map.of(
                "field", fieldPath(enumMismatch),
                "message", "must be one of " + allowed));
        ProblemDetail problem = validationProblem(ProblemDetail.forStatus(status), errors);
        return handleExceptionInternal(ex, problem, headers, status, request);
    }

    /**
     * A path or query value of the wrong type, e.g. {@code /api/v1/accounts/not-a-uuid}. Spring's
     * default detail quotes the raw value; name the parameter only, as for every other rejected value.
     */
    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException ex,
                                                        HttpHeaders headers,
                                                        HttpStatusCode status,
                                                        WebRequest request) {
        String name = Objects.requireNonNullElse(ex.getPropertyName(), "parameter");
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "Invalid value for '" + name + "'");
        return handleExceptionInternal(ex, problem, headers, status, request);
    }

    @ExceptionHandler(EmailAlreadyRegisteredException.class)
    ProblemDetail handleEmailAlreadyRegistered(EmailAlreadyRegisteredException ex) {
        return problem(HttpStatus.CONFLICT, "Email already registered", ex.getMessage());
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    ProblemDetail handleInvalidCredentials(InvalidCredentialsException ex) {
        return problem(HttpStatus.UNAUTHORIZED, "Invalid credentials", ex.getMessage());
    }

    @ExceptionHandler(UserNotActiveException.class)
    ProblemDetail handleUserNotActive(UserNotActiveException ex) {
        return problem(HttpStatus.FORBIDDEN, "User not active", ex.getMessage());
    }

    @ExceptionHandler(AuthenticationException.class)
    ProblemDetail handleAuthentication(AuthenticationException ex) {
        return problem(HttpStatus.UNAUTHORIZED, "Unauthorized",
                "Authentication is required to access this resource");
    }

    @ExceptionHandler(AccessDeniedException.class)
    ProblemDetail handleAccessDenied(AccessDeniedException ex) {
        return problem(HttpStatus.FORBIDDEN, "Forbidden",
                "You do not have permission to access this resource");
    }

    /** Last resort: log the cause, but never expose exception messages or stack traces to clients. */
    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception ex) {
        log.error("Unhandled exception", ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error", "Unexpected error");
    }

    @ExceptionHandler(AccountNotFoundException.class)
    ProblemDetail handleAccountNotFound(AccountNotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, "Account not found", ex.getMessage());
    }

    @ExceptionHandler(DuplicateAccountException.class)
    ProblemDetail handleDuplicateAccount(DuplicateAccountException ex) {
        return typedProblem(ProblemTypes.DUPLICATE_ACCOUNT, HttpStatus.CONFLICT, "Account already exists",
                ex.getMessage());
    }

    @ExceptionHandler(UnsupportedCurrencyException.class)
    ProblemDetail handleUnsupportedCurrency(UnsupportedCurrencyException ex) {
        return typedProblem(ProblemTypes.UNSUPPORTED_CURRENCY, HttpStatus.UNPROCESSABLE_CONTENT,
                "Unsupported currency", ex.getMessage());
    }

    private static ProblemDetail validationProblem(ProblemDetail problem, List<Map<String, String>> errors) {
        problem.setTitle("Validation failed");
        problem.setDetail("The request contains invalid fields");
        problem.setProperty("errors", errors);
        return problem;
    }

    private static MismatchedInputException findEnumMismatch(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof MismatchedInputException mismatch
                    && mismatch.getTargetType() != null
                    && mismatch.getTargetType().isEnum()) {
                return mismatch;
            }
        }
        return null;
    }

    /** JSON path of the offending property, e.g. "type" or "owner.type". */
    private static String fieldPath(JacksonException ex) {
        return ex.getPath().stream()
                .map(JacksonException.Reference::getPropertyName)
                .filter(Objects::nonNull)
                .reduce((left, right) -> left + "." + right)
                .orElse("body");
    }

    private static ProblemDetail typedProblem(URI type, HttpStatus status, String title, String detail) {
        ProblemDetail problem = problem(status, title, detail);
        problem.setType(type);
        return problem;
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }
}
