-- Example 13, Resilience4j: the freight of a delivery, quoted by FREIGHT_PKG, which a circuit breaker guards because
-- it can be slow. CARRIER_LINK stands for the carrier's system the quote waits on: its latency, which the tests set.
-- Mapped by com.example.shop.resilience.Freight.

CREATE TABLE freight_rates (
    destination VARCHAR2(30) PRIMARY KEY,
    price       NUMBER(10, 2) NOT NULL
);

INSERT INTO freight_rates (destination, price) VALUES ('NATAL', 25.90);
INSERT INTO freight_rates (destination, price) VALUES ('RECIFE', 31.50);

-- every quote the routine answered: what reached the database, and what a circuit open kept from it
CREATE TABLE freight_quotes (
    id          NUMBER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    destination VARCHAR2(30) NOT NULL,
    quoted_at   TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL
);

-- a single row: how long the carrier takes to answer, in seconds
CREATE TABLE carrier_link (
    latency_seconds NUMBER(5, 2) DEFAULT 0 NOT NULL
);

INSERT INTO carrier_link (latency_seconds) VALUES (0);
