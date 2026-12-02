-- Example 7, anonymous blocks: an OBJECT type with a member method, which no package.routine call reaches, only a
-- block, on an instance. Its body is a repeatable migration, R__discount_t.sql, changed where it is written.
--
-- The member method reads only the type's attributes: a body that called one of the demo's packages would break the
-- rule the README states.

CREATE TYPE discount_t AS OBJECT (
    percent_off NUMBER(5, 2),
    -- the most it takes off a price, or NULL for no limit
    max_amount  NUMBER(10, 2),

    MEMBER FUNCTION applied_to(p_price NUMBER) RETURN NUMBER
);
/
