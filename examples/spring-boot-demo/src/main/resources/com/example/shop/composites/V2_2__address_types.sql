-- Example 2, composites: OBJECT types of the schema, which SQL and PL/SQL both know, one inside the other.
--
-- Attributes only: editions do not cover OBJECT types, so a member method that called one of the demo's packages
-- would break the rule the README states.

CREATE TYPE address_t AS OBJECT (
    street VARCHAR2(100),
    city   VARCHAR2(60),
    zip    VARCHAR2(9)
);
/

-- an OBJECT inside an OBJECT
CREATE TYPE customer_card_t AS OBJECT (
    customer_id NUMBER,
    name        VARCHAR2(100),
    address     address_t
);
/
