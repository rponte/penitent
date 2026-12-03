-- Example 13, Resilience4j: a reservation that does not wait for a row another session holds. Mapped by
-- com.example.shop.resilience.Warehouse, whose retry calls it again.

CREATE OR REPLACE PACKAGE warehouse_pkg AS

    -- takes units of the product out of stock. A product another transaction holds fails at once, ORA-00054, which
    -- is worth trying again; -20201 for a product that does not exist and -20202 for a short stock, which are not.
    PROCEDURE reserve(p_sku VARCHAR2, p_quantity NUMBER);

END warehouse_pkg;
/

CREATE OR REPLACE PACKAGE BODY warehouse_pkg AS

    PROCEDURE reserve(p_sku VARCHAR2, p_quantity NUMBER) IS
        l_stock products.stock%TYPE;
    BEGIN
        BEGIN
            SELECT stock INTO l_stock FROM products WHERE sku = p_sku FOR UPDATE NOWAIT;
        EXCEPTION
            WHEN NO_DATA_FOUND THEN
                RAISE_APPLICATION_ERROR(-20201, 'product ' || p_sku || ' does not exist');
        END;
        IF l_stock < p_quantity THEN
            RAISE_APPLICATION_ERROR(-20202, 'not enough stock of ' || p_sku || ': ' || l_stock || ' left');
        END IF;
        UPDATE products SET stock = stock - p_quantity WHERE sku = p_sku;
    END reserve;

END warehouse_pkg;
/
