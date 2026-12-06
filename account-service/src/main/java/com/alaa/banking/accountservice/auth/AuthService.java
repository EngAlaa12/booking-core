package com.alaa.banking.accountservice.auth;

import com.alaa.banking.accountservice.common.error.InvalidCredentialsException;
import com.alaa.banking.accountservice.security.IssuedToken;
import com.alaa.banking.accountservice.security.TokenService;
import com.alaa.banking.accountservice.user.User;
import com.alaa.banking.accountservice.user.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, TokenService tokenService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
    }

    @Transactional(readOnly = true)
    public LoginResponse login(LoginRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailIgnoreCase(email)
                .orElseThrow(InvalidCredentialsException::new);

        if (!user.isActive() || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }

        IssuedToken token = tokenService.issueAccessToken(user);
        long expiresInSeconds = Duration.between(Instant.now(), token.expiresAt()).getSeconds();
        return new LoginResponse(token.accessToken(), "Bearer", expiresInSeconds);
    }

    /**
     * Profile of the authenticated user identified by the token subject.
     *
     * <p>A valid token can outlive its user (e.g. the account was deleted after login), so a
     * missing user is an authentication failure (401), not a 404 or a 500.
     */
    @Transactional(readOnly = true)
    public UserResponse currentUser(UUID userId) {
        return userRepository.findById(userId)
                .map(UserResponse::from)
                .orElseThrow(InvalidCredentialsException::new);
    }
}
