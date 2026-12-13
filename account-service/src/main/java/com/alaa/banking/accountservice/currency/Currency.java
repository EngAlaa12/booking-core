package com.alaa.banking.accountservice.currency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * ISO 4217 currency reference data (ADR-0004). Rows are managed by Flyway migrations only, so the
 * entity is read-only.
 */
@Entity
@Immutable
@Table(name = "currencies")
public class Currency {

    /** Mapped as CHAR(3) so schema validation matches the column, which is not a VARCHAR. */
    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(length = 3)
    private String code;

    @Column(name = "minor_units", nullable = false)
    private short minorUnits;

    @Column(nullable = false)
    private boolean active;

    protected Currency() {
        // JPA
    }

    public String getCode() {
        return code;
    }

    public short getMinorUnits() {
        return minorUnits;
    }

    public boolean isActive() {
        return active;
    }
}
