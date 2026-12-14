package com.alaa.banking.accountservice.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.alaa.banking.accountservice.common.error.InvalidCredentialsException;
import com.alaa.banking.accountservice.security.TokenService;
import com.alaa.banking.accountservice.user.ActiveUserService;
import com.alaa.banking.accountservice.user.User;
import com.alaa.banking.accountservice.user.UserRepository;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Unit tests for the current-user use case, without HTTP or a database. The status re-check is
 * the real {@link ActiveUserService}, so these tests cover how {@code /me} behaves.
 */
class AuthServiceTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final AuthService authService = new AuthService(
            userRepository, mock(PasswordEncoder.class), mock(TokenService.class),
            new ActiveUserService(userRepository));

    @Test
    void shouldReturnProfileWhenUserExists() {
        UUID userId = UUID.randomUUID();
        when(userRepository.findById(userId)).thenReturn(Optional.of(new User("user@example.com", "hashed")));

        UserResponse profile = authService.currentUser(userId);

        assertThat(profile.email()).isEqualTo("user@example.com");
        assertThat(profile.status()).isEqualTo("ACTIVE");
    }

    @Test
    void shouldRejectAsUnauthenticatedWhenTokenSubjectNoLongerExists() {
        UUID deletedUserId = UUID.randomUUID();
        when(userRepository.findById(deletedUserId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.currentUser(deletedUserId))
                .isInstanceOf(InvalidCredentialsException.class);
    }
}
