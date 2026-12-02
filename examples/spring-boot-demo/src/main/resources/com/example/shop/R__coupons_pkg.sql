-- Example 11, errors: a package that refuses with RAISE_APPLICATION_ERROR, a code for each reason, which the
-- application turns into HTTP statuses and into an exception of its own; and an INSERT whose primary key, violated
-- inside the routine, is the routine's error. Mapped by com.example.shop.errors.Coupons.

CREATE OR REPLACE PACKAGE coupons_pkg AS

    -- ORA-00001 for a code that exists: the INSERT's error, raised inside the routine
    PROCEDURE create_coupon(p_code VARCHAR2, p_percent_off NUMBER, p_uses NUMBER, p_valid_until DATE);

    -- takes one use of the coupon; its discount. Refuses with:
    --   -20101 a coupon that does not exist
    --   -20102 a coupon with no uses left
    --   -20103 a coupon past its last day
    FUNCTION redeem(p_code VARCHAR2) RETURN NUMBER;

END coupons_pkg;
/

CREATE OR REPLACE PACKAGE BODY coupons_pkg AS

    PROCEDURE create_coupon(p_code VARCHAR2, p_percent_off NUMBER, p_uses NUMBER, p_valid_until DATE) IS
    BEGIN
        INSERT INTO coupons (code, percent_off, uses_left, valid_until)
        VALUES (p_code, p_percent_off, p_uses, p_valid_until);
    END create_coupon;

    FUNCTION redeem(p_code VARCHAR2) RETURN NUMBER IS
        l_coupon coupons%ROWTYPE;
    BEGIN
        BEGIN
            SELECT * INTO l_coupon FROM coupons WHERE code = p_code FOR UPDATE;
        EXCEPTION
            WHEN NO_DATA_FOUND THEN
                RAISE_APPLICATION_ERROR(-20101, 'coupon ' || p_code || ' does not exist');
        END;
        IF l_coupon.uses_left = 0 THEN
            RAISE_APPLICATION_ERROR(-20102, 'coupon ' || p_code || ' has no uses left');
        END IF;
        IF l_coupon.valid_until < TRUNC(SYSDATE) THEN
            RAISE_APPLICATION_ERROR(-20103, 'coupon ' || p_code || ' expired on '
                    || TO_CHAR(l_coupon.valid_until, 'YYYY-MM-DD'));
        END IF;
        UPDATE coupons SET uses_left = uses_left - 1 WHERE code = p_code;
        RETURN l_coupon.percent_off;
    END redeem;

END coupons_pkg;
/
