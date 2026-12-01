-- Example 4, converters: plain Oracle types, NUMBER and VARCHAR2, which the Java side reads and sends as the domain's
-- own types through converters. Mapped by com.example.shop.converters.Payments, PaymentReports and Catalog.

CREATE OR REPLACE PACKAGE payments_pkg AS
    FUNCTION  pay(p_order_id NUMBER, p_method VARCHAR2, p_amount NUMBER, p_transaction_id VARCHAR2) RETURN NUMBER;
    PROCEDURE set_status(p_transaction_id VARCHAR2, p_status VARCHAR2);                -- 'P', 'A' or 'R'
    FUNCTION  status_of(p_transaction_id VARCHAR2) RETURN VARCHAR2;                     -- 'P', 'A' or 'R'
    FUNCTION  count_by_status(p_status VARCHAR2) RETURN NUMBER;
    FUNCTION  find_payment(p_transaction_id VARCHAR2) RETURN payments%ROWTYPE;
    FUNCTION  total_paid(p_order_id NUMBER) RETURN NUMBER;                              -- NULL if nothing was paid
    FUNCTION  price_of(p_sku VARCHAR2) RETURN NUMBER;                                   -- NULL for an unknown SKU
END payments_pkg;
/

CREATE OR REPLACE PACKAGE BODY payments_pkg AS

    FUNCTION pay(p_order_id NUMBER, p_method VARCHAR2, p_amount NUMBER, p_transaction_id VARCHAR2) RETURN NUMBER IS
        l_id payments.id%TYPE;
    BEGIN
        INSERT INTO payments (order_id, method, amount, transaction_id)
        VALUES (p_order_id, p_method, p_amount, p_transaction_id)
        RETURNING id INTO l_id;
        RETURN l_id;
    END;

    PROCEDURE set_status(p_transaction_id VARCHAR2, p_status VARCHAR2) IS
    BEGIN
        UPDATE payments SET status = p_status WHERE transaction_id = p_transaction_id;
    END;

    FUNCTION status_of(p_transaction_id VARCHAR2) RETURN VARCHAR2 IS
        l_status payments.status%TYPE;
    BEGIN
        SELECT status INTO l_status FROM payments WHERE transaction_id = p_transaction_id;
        RETURN l_status;
    END;

    FUNCTION count_by_status(p_status VARCHAR2) RETURN NUMBER IS
        l_count NUMBER;
    BEGIN
        SELECT COUNT(*) INTO l_count FROM payments WHERE status = p_status;
        RETURN l_count;
    END;

    FUNCTION find_payment(p_transaction_id VARCHAR2) RETURN payments%ROWTYPE IS
        l_row payments%ROWTYPE;
    BEGIN
        SELECT * INTO l_row FROM payments WHERE transaction_id = p_transaction_id;
        RETURN l_row;
    END;

    FUNCTION total_paid(p_order_id NUMBER) RETURN NUMBER IS
        l_total NUMBER;
    BEGIN
        SELECT SUM(amount) INTO l_total FROM payments WHERE order_id = p_order_id AND status = 'A';
        RETURN l_total;
    END;

    FUNCTION price_of(p_sku VARCHAR2) RETURN NUMBER IS
        l_price products.price%TYPE;
    BEGIN
        SELECT price INTO l_price FROM products WHERE sku = p_sku;
        RETURN l_price;
    EXCEPTION
        WHEN NO_DATA_FOUND THEN
            RETURN NULL;
    END;

END payments_pkg;
/
