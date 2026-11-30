-- The shop's tables, which more than one example uses. Each example's packages are in its own folder, next to the
-- Java interface that maps them.

CREATE TABLE products (
    id          NUMBER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sku         VARCHAR2(20) NOT NULL UNIQUE,
    name        VARCHAR2(100) NOT NULL,
    price       NUMBER(10, 2) NOT NULL,
    stock       NUMBER(10) DEFAULT 0 NOT NULL,
    -- a flag as older schemas store it, 'S' or 'N', and a native BOOLEAN, as Oracle 23ai has it
    active      VARCHAR2(1) DEFAULT 'S' NOT NULL CHECK (active IN ('S', 'N')),
    featured    BOOLEAN DEFAULT FALSE NOT NULL,
    launched_on DATE,
    repriced_at TIMESTAMP
);
