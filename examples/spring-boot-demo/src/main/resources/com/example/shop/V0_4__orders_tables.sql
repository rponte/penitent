-- Example 3, collections and cursors: the orders of the customers, their items, and the coupons applied to them.
-- Mapped by com.example.shop.collections.Orders.

CREATE TABLE orders (
    id          NUMBER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    customer_id NUMBER NOT NULL REFERENCES customers,
    status      VARCHAR2(10) DEFAULT 'OPEN' NOT NULL CHECK (status IN ('OPEN', 'CANCELLED'))
);

CREATE TABLE order_items (
    order_id   NUMBER NOT NULL REFERENCES orders,
    product_id NUMBER NOT NULL REFERENCES products,
    quantity   NUMBER(5) NOT NULL CHECK (quantity > 0),
    unit_price NUMBER(10, 2) NOT NULL,
    PRIMARY KEY (order_id, product_id)
);

CREATE TABLE order_coupons (
    order_id NUMBER NOT NULL REFERENCES orders,
    code     VARCHAR2(20) NOT NULL,
    PRIMARY KEY (order_id, code)
);
