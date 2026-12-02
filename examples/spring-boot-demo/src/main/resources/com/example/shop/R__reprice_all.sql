-- Example 6, stand-alone routines: a procedure outside any package, which writes the products of example 1 and tells
-- how many it changed through an OUT. Mapped by com.example.shop.standalone.Pricing.

CREATE OR REPLACE PROCEDURE reprice_all(p_percent NUMBER, p_updated OUT NUMBER) IS
BEGIN
    UPDATE products SET price = ROUND(price * (1 + p_percent / 100), 2);
    p_updated := SQL%ROWCOUNT;
END reprice_all;
/
