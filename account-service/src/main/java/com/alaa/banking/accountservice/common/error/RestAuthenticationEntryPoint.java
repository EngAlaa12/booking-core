package com.alaa.banking.accountservice.common.error;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Handles 401s raised by the security filter chain (missing or invalid token).
 *
 * <p>Two jobs, each done by the component that already does it well:
 * <ul>
 *   <li>{@link BearerTokenAuthenticationEntryPoint} sets the status and the RFC 6750
 *       {@code WWW-Authenticate: Bearer ...} challenge (including {@code error="invalid_token"}
 *       for a rejected token). It writes no body.</li>
 *   <li>Security filters run before Spring MVC, so {@code @RestControllerAdvice} never sees their
 *       exceptions on its own. Delegating to MVC's {@link HandlerExceptionResolver} routes them to
 *       {@link GlobalExceptionHandler}, which writes the problem-details body.</li>
 * </ul>
 */
@Component
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final AuthenticationEntryPoint bearerChallenge = new BearerTokenAuthenticationEntryPoint();
    private final HandlerExceptionResolver handlerExceptionResolver;

    public RestAuthenticationEntryPoint(
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver handlerExceptionResolver) {
        this.handlerExceptionResolver = handlerExceptionResolver;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException, ServletException {
        bearerChallenge.commence(request, response, authException);
        handlerExceptionResolver.resolveException(request, response, null, authException);
    }
}
