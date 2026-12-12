-- Example 3, collections and cursors: collections of an OBJECT, of numbers and of texts, a VARRAY, a collection of the
-- package's RECORD, an INDEX BY table, a NULL collection apart from an empty one, and cursors, returned and OUT.
-- Mapped by com.example.shop.collections.Orders.

CREATE OR REPLACE PACKAGE orders_pkg AS
    -- PL/SQL's own types, which only exist in this package
    TYPE order_summary_rec IS RECORD (
        order_id NUMBER,
        items    NUMBER,
        total    NUMBER(12, 2)
    );
    TYPE order_summary_list_t IS TABLE OF order_summary_rec;
    -- an associative array, keyed by the product's id: PL/SQL only
    TYPE quantity_by_product_t IS TABLE OF NUMBER INDEX BY PLS_INTEGER;

    FUNCTION  place_order(p_customer_id NUMBER, p_items order_item_list_t) RETURN NUMBER;  -- the new order's id
    FUNCTION  items_of(p_order_id NUMBER) RETURN order_item_list_t;                        -- by product, empty if none
    FUNCTION  cancel_orders(p_order_ids id_list_t) RETURN NUMBER;                          -- how many were open
    FUNCTION  coupons_of(p_order_id NUMBER) RETURN code_list_t;                            -- NULL for an unknown order
    FUNCTION  best_sellers(p_top NUMBER) RETURN sku_ranking_t;                             -- at most five SKUs
    FUNCTION  summaries_of(p_customer_id NUMBER) RETURN order_summary_list_t;
    FUNCTION  quantities_of(p_order_id NUMBER) RETURN quantity_by_product_t;               -- keyed by product id
    FUNCTION  orders_of(p_customer_id NUMBER) RETURN SYS_REFCURSOR;                        -- id, status, total
    FUNCTION  orders_with_items(p_customer_id NUMBER) RETURN SYS_REFCURSOR;                -- id, status, items
    PROCEDURE search_orders(p_status VARCHAR2, p_rows OUT SYS_REFCURSOR);                  -- id, customer_id, status
    FUNCTION  skus_of(p_order_id NUMBER) RETURN SYS_REFCURSOR;                             -- one column
END orders_pkg;
/

CREATE OR REPLACE PACKAGE BODY orders_pkg AS

    FUNCTION place_order(p_customer_id NUMBER, p_items order_item_list_t) RETURN NUMBER IS
        l_id orders.id%TYPE;
    BEGIN
        INSERT INTO orders (customer_id) VALUES (p_customer_id) RETURNING id INTO l_id;
        -- each item at the product's price: the unit price sent is not trusted
        FOR i IN 1 .. p_items.COUNT LOOP
            INSERT INTO order_items (order_id, product_id, quantity, unit_price)
            SELECT l_id, id, p_items(i).quantity, price FROM products WHERE id = p_items(i).product_id;
        END LOOP;
        RETURN l_id;
    END;

    FUNCTION items_of(p_order_id NUMBER) RETURN order_item_list_t IS
        l_items order_item_list_t;
    BEGIN
        SELECT order_item_t(product_id, quantity, unit_price) BULK COLLECT INTO l_items
          FROM order_items WHERE order_id = p_order_id ORDER BY product_id;
        RETURN l_items;
    END;

    FUNCTION cancel_orders(p_order_ids id_list_t) RETURN NUMBER IS
    BEGIN
        UPDATE orders SET status = 'CANCELLED'
         WHERE status = 'OPEN' AND id IN (SELECT column_value FROM TABLE(p_order_ids));
        RETURN SQL%ROWCOUNT;
    END;

    FUNCTION coupons_of(p_order_id NUMBER) RETURN code_list_t IS
        l_orders NUMBER;
        l_codes  code_list_t;
    BEGIN
        SELECT COUNT(*) INTO l_orders FROM orders WHERE id = p_order_id;
        IF l_orders = 0 THEN
            RETURN NULL;   -- no such order: not the same as an order without coupons
        END IF;
        SELECT code BULK COLLECT INTO l_codes FROM order_coupons WHERE order_id = p_order_id ORDER BY code;
        RETURN l_codes;    -- empty, not NULL, for an order without coupons
    END;

    FUNCTION best_sellers(p_top NUMBER) RETURN sku_ranking_t IS
        l_skus sku_ranking_t;
    BEGIN
        SELECT sku BULK COLLECT INTO l_skus
          FROM (SELECT p.sku, SUM(i.quantity) AS sold
                  FROM order_items i
                  JOIN orders o ON o.id = i.order_id
                  JOIN products p ON p.id = i.product_id
                 WHERE o.status = 'OPEN'
                 GROUP BY p.sku
                 ORDER BY sold DESC, p.sku)
         WHERE ROWNUM <= LEAST(p_top, 5);
        RETURN l_skus;
    END;

    FUNCTION summaries_of(p_customer_id NUMBER) RETURN order_summary_list_t IS
        l_summaries order_summary_list_t;
    BEGIN
        SELECT o.id, COUNT(i.product_id), NVL(SUM(i.quantity * i.unit_price), 0) BULK COLLECT INTO l_summaries
          FROM orders o LEFT JOIN order_items i ON i.order_id = o.id
         WHERE o.customer_id = p_customer_id
         GROUP BY o.id
         ORDER BY o.id;
        RETURN l_summaries;
    END;

    FUNCTION quantities_of(p_order_id NUMBER) RETURN quantity_by_product_t IS
        l_quantities quantity_by_product_t;
    BEGIN
        FOR r IN (SELECT product_id, quantity FROM order_items WHERE order_id = p_order_id) LOOP
            l_quantities(r.product_id) := r.quantity;
        END LOOP;
        RETURN l_quantities;
    END;

    FUNCTION orders_of(p_customer_id NUMBER) RETURN SYS_REFCURSOR IS
        l_rows SYS_REFCURSOR;
    BEGIN
        OPEN l_rows FOR
            SELECT o.id, o.status,
                   (SELECT NVL(SUM(i.quantity * i.unit_price), 0) FROM order_items i WHERE i.order_id = o.id) AS total
              FROM orders o
             WHERE o.customer_id = p_customer_id
             ORDER BY o.id;
        RETURN l_rows;
    END;

    -- each order with its items in the same cursor: a column that is a cursor, CURSOR(...), which the database opens
    -- for each row
    FUNCTION orders_with_items(p_customer_id NUMBER) RETURN SYS_REFCURSOR IS
        l_rows SYS_REFCURSOR;
    BEGIN
        OPEN l_rows FOR
            SELECT o.id, o.status,
                   CURSOR(SELECT i.product_id, i.quantity, i.unit_price
                            FROM order_items i
                           WHERE i.order_id = o.id
                           ORDER BY i.product_id) AS items
              FROM orders o
             WHERE o.customer_id = p_customer_id
             ORDER BY o.id;
        RETURN l_rows;
    END;

    PROCEDURE search_orders(p_status VARCHAR2, p_rows OUT SYS_REFCURSOR) IS
    BEGIN
        OPEN p_rows FOR SELECT id, customer_id, status FROM orders WHERE status = p_status ORDER BY id;
    END;

    FUNCTION skus_of(p_order_id NUMBER) RETURN SYS_REFCURSOR IS
        l_rows SYS_REFCURSOR;
    BEGIN
        OPEN l_rows FOR
            SELECT p.sku FROM order_items i JOIN products p ON p.id = i.product_id
             WHERE i.order_id = p_order_id ORDER BY p.sku;
        RETURN l_rows;
    END;

END orders_pkg;
/
