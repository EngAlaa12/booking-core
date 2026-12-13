package com.alaa.banking.accountservice.account;

import com.alaa.banking.accountservice.common.error.AccountNotFoundException;
import com.alaa.banking.accountservice.common.error.DuplicateAccountException;
import com.alaa.banking.accountservice.common.error.UnsupportedCurrencyException;
import com.alaa.banking.accountservice.currency.Currency;
import com.alaa.banking.accountservice.currency.CurrencyRepository;
import com.alaa.banking.accountservice.user.ActiveUserService;
import java.util.List;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Account use cases for the authenticated user (feature spec: docs/features/stage2-accounts.md). */
@Service
public class AccountService {

    /** Partial unique index from V3__create_accounts_table.sql (ADR-0004 decision 4). */
    static final String OPEN_ACCOUNT_INDEX = "uq_accounts_owner_currency_type_open";

    private final AccountRepository accountRepository;
    private final CurrencyRepository currencyRepository;
    private final ActiveUserService activeUserService;

    public AccountService(AccountRepository accountRepository, CurrencyRepository currencyRepository,
                          ActiveUserService activeUserService) {
        this.accountRepository = accountRepository;
        this.currencyRepository = currencyRepository;
        this.activeUserService = activeUserService;
    }

    /**
     * Opens a CHECKING or SAVINGS account for the caller.
     *
     * <p>There is deliberately no "does an open account already exist?" pre-check: it could not
     * stop two concurrent requests, and the partial unique index has to be handled anyway. The
     * index is the guarantee; its violation becomes the 409.
     */
    @Transactional
    public AccountResponse create(UUID userId, CreateAccountRequest request) {
        // LEARN(stage2): check order (who, then what, then write) and translating a unique-index race into 409.
        activeUserService.requireActive(userId);
        requireActiveCurrency(request.currency());
        Account account = new Account(userId, request.type(), request.currency());
        try {
            // Flush now so a constraint violation surfaces here, where it can still be translated,
            // instead of at commit time after this method has returned.
            return AccountResponse.from(accountRepository.saveAndFlush(account));
        } catch (DataIntegrityViolationException ex) {
            if (isDuplicateAccountViolation(ex)) {
                throw new DuplicateAccountException(request.type().name(), request.currency());
            }
            throw ex; // any other integrity failure is a bug, never a conflict
        }
    }

    /** The caller's accounts of every status, oldest first. */
    @Transactional(readOnly = true)
    public List<AccountResponse> list(UUID userId) {
        activeUserService.requireActive(userId);
        return accountRepository.findByUserIdOrderByCreatedAtAscIdAsc(userId).stream()
                .map(AccountResponse::from)
                .toList();
    }

    /** One of the caller's accounts; 404 when it is missing or owned by someone else. */
    @Transactional(readOnly = true)
    public AccountResponse get(UUID userId, UUID accountId) {
        activeUserService.requireActive(userId);
        // LEARN(stage2): owner-scoped lookup: ownership is part of the query, so "not yours" and "not found" are one 404.
        return accountRepository.findByIdAndUserId(accountId, userId)
                .map(AccountResponse::from)
                .orElseThrow(AccountNotFoundException::new);
    }

    private void requireActiveCurrency(String code) {
        boolean supported = currencyRepository.findById(code).map(Currency::isActive).orElse(false);
        if (!supported) {
            throw new UnsupportedCurrencyException(code);
        }
    }

    /** Matches by constraint name, not SQLState: 23505 alone cannot tell this index from another. */
    private static boolean isDuplicateAccountViolation(DataIntegrityViolationException ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                return OPEN_ACCOUNT_INDEX.equalsIgnoreCase(violation.getConstraintName());
            }
        }
        return false;
    }
}
