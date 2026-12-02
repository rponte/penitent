-- Example 7, anonymous blocks: the body of DISCOUNT_T, of V0_8__discount_type.sql. A type's body, unlike its spec,
-- is replaced even when a table or another type depends on the type, so it is a repeatable migration, as a package
-- is. Called by com.example.shop.blocks.Discounts, from blocks of its own.

CREATE OR REPLACE TYPE BODY discount_t AS

    -- the price less the discount, at most max_amount off, rounded to cents
    MEMBER FUNCTION applied_to(p_price NUMBER) RETURN NUMBER IS
        l_off NUMBER := ROUND(p_price * SELF.percent_off / 100, 2);
    BEGIN
        IF SELF.max_amount IS NOT NULL AND l_off > SELF.max_amount THEN
            l_off := SELF.max_amount;
        END IF;
        RETURN p_price - l_off;
    END applied_to;

END;
/
