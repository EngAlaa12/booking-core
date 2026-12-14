package com.alaa.banking.accountservice.account;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Reads for a caller are always scoped by owner: use the {@code ...AndUserId} / {@code ByUserId}
 * methods, never a bare {@code findById}, on any path that serves a request.
 */
public interface AccountRepository extends JpaRepository<Account, UUID> {

    /** All statuses, oldest first; {@code id} breaks ties so the order is stable. */
    List<Account> findByUserIdOrderByCreatedAtAscIdAsc(UUID userId);

    /** Empty both when the account does not exist and when it belongs to someone else. */
    Optional<Account> findByIdAndUserId(UUID id, UUID userId);
}
