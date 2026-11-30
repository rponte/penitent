-- Example 1, scalars: numbers, texts, dates, timestamps and booleans, in both directions, with OUT and IN OUT
-- parameters and NULL. Mapped by com.example.shop.scalars.Products.

CREATE OR REPLACE PACKAGE products_pkg AS
    PROCEDURE add_product(p_sku VARCHAR2, p_name VARCHAR2, p_price NUMBER, p_launched_on DATE, p_id OUT NUMBER);
    FUNCTION  name_of(p_id NUMBER) RETURN VARCHAR2;
    FUNCTION  price_of(p_id NUMBER) RETURN NUMBER;
    FUNCTION  launched_on(p_id NUMBER) RETURN DATE;                         -- NULL before its launch
    FUNCTION  days_since_launch(p_id NUMBER, p_today DATE) RETURN NUMBER;   -- NULL before its launch
    PROCEDURE reprice(p_id NUMBER, p_price NUMBER, p_at TIMESTAMP);
    FUNCTION  repriced_at(p_id NUMBER) RETURN TIMESTAMP;                    -- NULL if never repriced
    -- in: the quantity to add, NULL adding nothing; out: the stock after it
    PROCEDURE restock(p_id NUMBER, p_quantity IN OUT NUMBER);
    PROCEDURE set_featured(p_id NUMBER, p_featured BOOLEAN);
    FUNCTION  is_featured(p_id NUMBER) RETURN BOOLEAN;
    PROCEDURE set_active(p_id NUMBER, p_active VARCHAR2);                   -- 'S' or 'N'
    FUNCTION  active_flag(p_id NUMBER) RETURN VARCHAR2;                     -- 'S' or 'N'
END products_pkg;
/

CREATE OR REPLACE PACKAGE BODY products_pkg AS

    PROCEDURE add_product(p_sku VARCHAR2, p_name VARCHAR2, p_price NUMBER, p_launched_on DATE, p_id OUT NUMBER) IS
    BEGIN
        INSERT INTO products (sku, name, price, launched_on)
        VALUES (p_sku, p_name, p_price, p_launched_on)
        RETURNING id INTO p_id;
    END;

    FUNCTION name_of(p_id NUMBER) RETURN VARCHAR2 IS
        l_name products.name%TYPE;
    BEGIN
        SELECT name INTO l_name FROM products WHERE id = p_id;
        RETURN l_name;
    END;

    FUNCTION price_of(p_id NUMBER) RETURN NUMBER IS
        l_price products.price%TYPE;
    BEGIN
        SELECT price INTO l_price FROM products WHERE id = p_id;
        RETURN l_price;
    END;

    FUNCTION launched_on(p_id NUMBER) RETURN DATE IS
        l_launched_on products.launched_on%TYPE;
    BEGIN
        SELECT launched_on INTO l_launched_on FROM products WHERE id = p_id;
        RETURN l_launched_on;
    END;

    FUNCTION days_since_launch(p_id NUMBER, p_today DATE) RETURN NUMBER IS
    BEGIN
        RETURN TRUNC(p_today) - launched_on(p_id);
    END;

    PROCEDURE reprice(p_id NUMBER, p_price NUMBER, p_at TIMESTAMP) IS
    BEGIN
        UPDATE products SET price = p_price, repriced_at = p_at WHERE id = p_id;
    END;

    FUNCTION repriced_at(p_id NUMBER) RETURN TIMESTAMP IS
        l_repriced_at products.repriced_at%TYPE;
    BEGIN
        SELECT repriced_at INTO l_repriced_at FROM products WHERE id = p_id;
        RETURN l_repriced_at;
    END;

    PROCEDURE restock(p_id NUMBER, p_quantity IN OUT NUMBER) IS
    BEGIN
        UPDATE products SET stock = stock + NVL(p_quantity, 0) WHERE id = p_id
        RETURNING stock INTO p_quantity;
    END;

    PROCEDURE set_featured(p_id NUMBER, p_featured BOOLEAN) IS
    BEGIN
        UPDATE products SET featured = p_featured WHERE id = p_id;
    END;

    FUNCTION is_featured(p_id NUMBER) RETURN BOOLEAN IS
        l_featured products.featured%TYPE;
    BEGIN
        SELECT featured INTO l_featured FROM products WHERE id = p_id;
        RETURN l_featured;
    END;

    PROCEDURE set_active(p_id NUMBER, p_active VARCHAR2) IS
    BEGIN
        UPDATE products SET active = p_active WHERE id = p_id;
    END;

    FUNCTION active_flag(p_id NUMBER) RETURN VARCHAR2 IS
        l_active products.active%TYPE;
    BEGIN
        SELECT active INTO l_active FROM products WHERE id = p_id;
        RETURN l_active;
    END;

END products_pkg;
/
