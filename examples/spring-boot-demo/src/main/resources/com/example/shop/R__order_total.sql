-- Example 6, stand-alone routines: a function outside any package, which reads the orders of example 3. Mapped by
-- com.example.shop.standalone.Pricing, an interface with @PlsqlSchema.

CREATE OR REPLACE FUNCTION order_total(p_order_id NUMBER) RETURN NUMBER IS
    l_total NUMBER;
BEGIN
    SELECT NVL(SUM(quantity * unit_price), 0) INTO l_total FROM order_items WHERE order_id = p_order_id;
    RETURN l_total;
END order_total;
/
