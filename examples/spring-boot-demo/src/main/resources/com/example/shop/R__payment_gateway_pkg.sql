-- Example 16, mocks: the payment gateway, another system, which a real schema reaches through UTL_HTTP or a database
-- link. The demo's stands for one that the tests cannot reach: it always fails, so a test that goes through it stubs
-- CHARGE. CHARGE takes a record, PAYMENT_REQUEST_T, which a stub matches by value. Mapped by
-- com.example.shop.mocks.PaymentGateway, which the tests stub it through.

CREATE OR REPLACE PACKAGE payment_gateway_pkg AS

    -- what the gateway is asked to charge, and when it was asked
    TYPE payment_request_t IS RECORD (
        order_id     NUMBER,
        amount       NUMBER,
        currency     VARCHAR2(3),
        requested_at TIMESTAMP
    );

    -- charges the request's amount; the gateway's authorization code in p_auth_code. Refuses with:
    --   -20300 a card declined
    --   -20301 a gateway that did not answer in time
    PROCEDURE charge(p_request payment_request_t, p_auth_code OUT VARCHAR2);

END payment_gateway_pkg;
/

CREATE OR REPLACE PACKAGE BODY payment_gateway_pkg AS

    PROCEDURE charge(p_request payment_request_t, p_auth_code OUT VARCHAR2) IS
    BEGIN
        -- where a real gateway would be called, over HTTP
        RAISE_APPLICATION_ERROR(-20399, 'the payment gateway cannot be reached from this database');
    END charge;

END payment_gateway_pkg;
/
