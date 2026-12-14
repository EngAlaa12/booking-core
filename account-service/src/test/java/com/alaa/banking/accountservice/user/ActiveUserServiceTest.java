package com.alaa.banking.accountservice.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.alaa.banking.accountservice.common.error.InvalidCredentialsException;
import com.alaa.banking.accountservice.common.error.UserNotActiveException;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** Unit tests for the user-status re-check (ADR-0005), without HTTP or a database. */
class ActiveUserServiceTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final ActiveUserService activeUserService = new ActiveUserService(userRepository);
    private final UUID userId = UUID.randomUUID();

    @Test
    void shouldReturnUserWhenUserIsActive() {
        User active = new User("user@example.com", "hashed");
        when(userRepository.findById(userId)).thenReturn(Optional.of(active));

        assertThat(activeUserService.requireActive(userId)).isSameAs(active);
    }

    @Test
    void shouldRejectAsUnauthenticatedWhenUserNoLongerExists() {
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> activeUserService.requireActive(userId))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void shouldRejectAsForbiddenWhenUserIsDisabled() {
        when(userRepository.findById(userId)).thenReturn(Optional.of(disabledUser()));

        assertThatThrownBy(() -> activeUserService.requireActive(userId))
                .isInstanceOf(UserNotActiveException.class);
    }

    /** No API changes a user's status yet, so the test sets the field directly. */
    private static User disabledUser() {
        User user = new User("user@example.com", "hashed");
        ReflectionTestUtils.setField(user, "status", UserStatus.DISABLED);
        return user;
    }
}
