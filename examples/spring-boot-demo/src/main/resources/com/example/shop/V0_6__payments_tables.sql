-- Example 4, converters: the payments of the orders, with the kinds of value a domain gives its own types to: an
-- amount, a method stored by its name, a status stored by a one-letter code, and a transaction's id, a UUID as text.
-- Mapped by com.example.shop.converters.Payments.

CREATE TABLE payments (
    id             NUMBER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_id       NUMBER NOT NULL REFERENCES orders,
    method         VARCHAR2(10) NOT NULL CHECK (method IN ('PIX', 'CARD', 'BOLETO')),
    -- P: pending, A: approved, R: refused
    status         CHAR(1) DEFAULT 'P' NOT NULL CHECK (status IN ('P', 'A', 'R')),
    amount         NUMBER(10, 2) NOT NULL,
    transaction_id VARCHAR2(36) NOT NULL UNIQUE
);
