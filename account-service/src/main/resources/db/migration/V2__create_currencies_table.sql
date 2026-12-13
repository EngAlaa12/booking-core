-- Currencies are reference data (ADR-0004): adding one is a data migration, not a code change.
-- minor_units is the ISO 4217 exponent (2 for AED: 1 AED = 100 fils). Stage 3 postings use it
-- to store amounts as integers in minor units, never as floating point.
CREATE TABLE currencies
(
    code        CHAR(3)  PRIMARY KEY,
    minor_units SMALLINT NOT NULL,
    active      BOOLEAN  NOT NULL,
    CONSTRAINT ck_currencies_code_format CHECK (code ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_currencies_minor_units CHECK (minor_units >= 0)
);

INSERT INTO currencies (code, minor_units, active)
VALUES ('AED', 2, TRUE),
       ('USD', 2, TRUE);
