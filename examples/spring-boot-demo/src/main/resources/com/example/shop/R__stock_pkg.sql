-- Example 10, transactions: the stock of the products, of example 1, and the items of the orders, of example 3.
-- Mapped by com.example.shop.transactions.Stock, called by the checkout services, in a transaction of Spring's or of
-- PlsqlTransactions. No routine here commits or rolls back: the transaction belongs to whoever called it.

CREATE OR REPLACE PACKAGE stock_pkg AS

    -- puts units back in stock
    PROCEDURE restock(p_product_id NUMBER, p_quantity NUMBER);

    -- takes units out of stock, or raises -20010 when there are not enough
    PROCEDURE reserve(p_product_id NUMBER, p_quantity NUMBER);

    -- adds the product to the order, at its current price
    PROCEDURE add_item(p_order_id NUMBER, p_product_id NUMBER, p_quantity NUMBER);

END stock_pkg;
/

CREATE OR REPLACE PACKAGE BODY stock_pkg AS

    PROCEDURE restock(p_product_id NUMBER, p_quantity NUMBER) IS
    BEGIN
        UPDATE products SET stock = stock + p_quantity WHERE id = p_product_id;
    END restock;

    PROCEDURE reserve(p_product_id NUMBER, p_quantity NUMBER) IS
    BEGIN
        UPDATE products SET stock = stock - p_quantity WHERE id = p_product_id AND stock >= p_quantity;
        IF SQL%ROWCOUNT = 0 THEN
            RAISE_APPLICATION_ERROR(-20010, 'not enough stock of product ' || p_product_id);
        END IF;
    END reserve;

    PROCEDURE add_item(p_order_id NUMBER, p_product_id NUMBER, p_quantity NUMBER) IS
    BEGIN
        INSERT INTO order_items (order_id, product_id, quantity, unit_price)
        SELECT p_order_id, id, p_quantity, price FROM products WHERE id = p_product_id;
    END add_item;

END stock_pkg;
/
