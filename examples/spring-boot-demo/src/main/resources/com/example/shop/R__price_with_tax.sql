-- Example 6, stand-alone routines: a function outside any package, with a parameter that has a DEFAULT. Mapped by
-- com.example.shop.standalone.Pricing, one Java method with the rate and one without it.

CREATE OR REPLACE FUNCTION price_with_tax(p_price NUMBER, p_rate NUMBER DEFAULT 0.10) RETURN NUMBER IS
BEGIN
    RETURN ROUND(p_price * (1 + p_rate), 2);
END price_with_tax;
/
