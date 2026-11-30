-- The products, which products_pkg reads and writes. Tables and types are versioned migrations, changed a step at a
-- time; the packages are repeatable migrations, R__<package>.sql.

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
