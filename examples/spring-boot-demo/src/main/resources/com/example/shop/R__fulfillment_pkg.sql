-- Example 16, mocks: FULFILL, the routine under test, which calls CHECK_STOCK, of the same package, and
-- PAYMENT_GATEWAY_PKG.CHARGE, of another. The tests stub those two and run FULFILL for real around them. Mapped by
-- com.example.shop.mocks.Fulfillment.

CREATE OR REPLACE PACKAGE fulfillment_pkg AS

    -- whether the product has the quantity in stock. In the spec, so that a test can stub it: a routine of the body
    -- alone has no method to stub it through.
    FUNCTION check_stock(p_product_id NUMBER, p_quantity NUMBER) RETURN BOOLEAN;

    -- fulfills the order: BACKORDERED when an item is short, PAYMENT_DECLINED when the card is declined, or PAID,
    -- with the amount and the gateway's authorization code written to FULFILLMENTS. Any other error of the gateway
    -- reaches the caller.
    FUNCTION fulfill(p_order_id NUMBER) RETURN VARCHAR2;

END fulfillment_pkg;
/

CREATE OR REPLACE PACKAGE BODY fulfillment_pkg AS

    FUNCTION check_stock(p_product_id NUMBER, p_quantity NUMBER) RETURN BOOLEAN IS
        l_stock products.stock%TYPE;
    BEGIN
        SELECT stock INTO l_stock FROM products WHERE id = p_product_id;
        RETURN l_stock >= p_quantity;
    END check_stock;

    FUNCTION fulfill(p_order_id NUMBER) RETURN VARCHAR2 IS
        l_amount    NUMBER;
        l_request   payment_gateway_pkg.payment_request_t;
        l_auth_code VARCHAR2(20);
    BEGIN
        FOR l_item IN (SELECT product_id, quantity FROM order_items WHERE order_id = p_order_id) LOOP
            IF NOT check_stock(l_item.product_id, l_item.quantity) THEN
                RETURN 'BACKORDERED';
            END IF;
        END LOOP;

        SELECT NVL(SUM(quantity * unit_price), 0) INTO l_amount FROM order_items WHERE order_id = p_order_id;
        l_request.order_id     := p_order_id;
        l_request.amount       := l_amount;
        l_request.currency     := 'BRL';
        l_request.requested_at := SYSTIMESTAMP;
        BEGIN
            payment_gateway_pkg.charge(l_request, l_auth_code);
        EXCEPTION
            WHEN OTHERS THEN
                IF SQLCODE = -20300 THEN
                    RETURN 'PAYMENT_DECLINED';
                END IF;
                RAISE;
        END;

        INSERT INTO fulfillments (order_id, amount, auth_code) VALUES (p_order_id, l_amount, l_auth_code);
        RETURN 'PAID';
    END fulfill;

END fulfillment_pkg;
/
