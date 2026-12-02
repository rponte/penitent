-- Example 9, more of what real schemas have: the shipments of the orders of example 3, with a time zone, a packing
-- list as a CLOB and a label as a BLOB, either of which can hold more than PL/SQL's 32 KB. Mapped by
-- com.example.shop.shipping.Shipping.

CREATE TABLE shipments (
    id            NUMBER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_id      NUMBER NOT NULL REFERENCES orders,
    tracking_code VARCHAR2(20) NOT NULL UNIQUE,
    carrier       VARCHAR2(10) DEFAULT 'POST' NOT NULL CHECK (carrier IN ('POST', 'COURIER')),
    -- the instant and the offset of the warehouse that shipped it
    shipped_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    packing_list  CLOB,
    label         BLOB
);
