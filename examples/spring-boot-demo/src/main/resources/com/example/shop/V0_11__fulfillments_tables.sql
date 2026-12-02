-- Example 16, mocks: the orders of example 3 that were fulfilled, each with the amount charged and the payment
-- gateway's authorization code. Written by FULFILLMENT_PKG, mapped by com.example.shop.mocks.Fulfillment.

CREATE TABLE fulfillments (
    order_id     NUMBER PRIMARY KEY REFERENCES orders,
    amount       NUMBER(10, 2) NOT NULL,
    auth_code    VARCHAR2(20) NOT NULL,
    fulfilled_at TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL
);
