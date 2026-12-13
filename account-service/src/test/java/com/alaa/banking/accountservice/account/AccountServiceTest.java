package com.alaa.banking.accountservice.account;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.alaa.banking.accountservice.common.error.DuplicateAccountException;
import com.alaa.banking.accountservice.common.error.UnsupportedCurrencyException;
import com.alaa.banking.accountservice.common.error.UserNotActiveException;
import com.alaa.banking.accountservice.currency.Currency;
import com.alaa.banking.accountservice.currency.CurrencyRepository;
import com.alaa.banking.accountservice.user.ActiveUserService;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Deterministic tests for {@link AccountService#create}: the order of checks, and how database
 * integrity failures are translated. Whether a concurrent run in {@link AccountControllerTest}
 * reaches the index path depends on timing; these force each branch. Only a violation of
 * {@code uq_accounts_owner_currency_type_open} is a domain conflict; anything else is a bug and
 * must propagate unchanged, never disguised as a 409.
 */
class AccountServiceTest {

    private static final UUID USER_ID = UUID.randomUUID();
    private static final CreateAccountRequest REQUEST = new CreateAccountRequest(AccountType.CHECKING, "AED");

    private final AccountRepository accountRepository = mock(AccountRepository.class);
    private final CurrencyRepository currencyRepository = mock(CurrencyRepository.class);
    private final ActiveUserService activeUserService = mock(ActiveUserService.class);
    private final AccountService accountService =
            new AccountService(accountRepository, currencyRepository, activeUserService);

    @Test
    void shouldRejectInactiveUserBeforeAnyOtherCheck() {
        when(activeUserService.requireActive(USER_ID)).thenThrow(new UserNotActiveException());

        assertThatThrownBy(() -> accountService.create(USER_ID, REQUEST)).isInstanceOf(UserNotActiveException.class);
        verifyNoInteractions(currencyRepository, accountRepository);
    }

    @Test
    void shouldRejectUnknownCurrencyWithoutInserting() {
        when(currencyRepository.findById("AED")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> accountService.create(USER_ID, REQUEST))
                .isInstanceOf(UnsupportedCurrencyException.class);
        verify(accountRepository, never()).saveAndFlush(any());
    }

    @Test
    void shouldRejectInactiveCurrencyWithoutInserting() {
        currencyIs(false);

        assertThatThrownBy(() -> accountService.create(USER_ID, REQUEST))
                .isInstanceOf(UnsupportedCurrencyException.class);
        verify(accountRepository, never()).saveAndFlush(any());
    }

    @Test
    void shouldThrowDuplicateAccountWhenOpenAccountIndexIsViolated() {
        currencyIs(true);
        when(accountRepository.saveAndFlush(any(Account.class)))
                .thenThrow(integrityViolation(AccountService.OPEN_ACCOUNT_INDEX));

        assertThatThrownBy(() -> accountService.create(USER_ID, REQUEST))
                .isInstanceOf(DuplicateAccountException.class);
    }

    @Test
    void shouldRethrowUnchangedWhenAnotherConstraintIsViolated() {
        currencyIs(true);
        DataIntegrityViolationException otherViolation = integrityViolation("fk_accounts_user");
        when(accountRepository.saveAndFlush(any(Account.class))).thenThrow(otherViolation);

        assertThatThrownBy(() -> accountService.create(USER_ID, REQUEST)).isSameAs(otherViolation);
    }

    @Test
    void shouldRethrowUnchangedWhenViolationHasNoConstraintCause() {
        currencyIs(true);
        DataIntegrityViolationException causeless = new DataIntegrityViolationException("integrity failure");
        when(accountRepository.saveAndFlush(any(Account.class))).thenThrow(causeless);

        assertThatThrownBy(() -> accountService.create(USER_ID, REQUEST)).isSameAs(causeless);
    }

    private void currencyIs(boolean active) {
        Currency currency = mock(Currency.class);
        when(currency.isActive()).thenReturn(active);
        when(currencyRepository.findById("AED")).thenReturn(Optional.of(currency));
    }

    /** A Spring integrity violation caused by Hibernate's constraint violation, as JPA surfaces it. */
    private static DataIntegrityViolationException integrityViolation(String constraintName) {
        SQLException sqlException = new SQLException("constraint violated", "23505");
        ConstraintViolationException hibernateViolation =
                new ConstraintViolationException("could not execute statement", sqlException, constraintName);
        return new DataIntegrityViolationException("could not execute statement", hibernateViolation);
    }
}
