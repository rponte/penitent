-- Example 11, errors: discount coupons, each with a number of uses and a last day. Mapped by
-- com.example.shop.errors.Coupons, and written by CouponRepository too, with plain SQL.

CREATE TABLE coupons (
    code        VARCHAR2(20) PRIMARY KEY,
    percent_off NUMBER(5, 2) NOT NULL CHECK (percent_off BETWEEN 1 AND 100),
    uses_left   NUMBER(5) NOT NULL CHECK (uses_left >= 0),
    valid_until DATE NOT NULL
);
