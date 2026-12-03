-- Example 13, Resilience4j: a freight quote that waits on the carrier, as long as CARRIER_LINK says. Mapped by
-- com.example.shop.resilience.Freight, whose circuit breaker guards it.

CREATE OR REPLACE PACKAGE freight_pkg AS

    -- the freight to the destination; -20211 for a destination the carrier does not serve
    FUNCTION quote(p_destination VARCHAR2) RETURN NUMBER;

END freight_pkg;
/

CREATE OR REPLACE PACKAGE BODY freight_pkg AS

    FUNCTION quote(p_destination VARCHAR2) RETURN NUMBER IS
        l_latency carrier_link.latency_seconds%TYPE;
        l_price   freight_rates.price%TYPE;
    BEGIN
        SELECT latency_seconds INTO l_latency FROM carrier_link;
        DBMS_SESSION.SLEEP(l_latency);
        BEGIN
            SELECT price INTO l_price FROM freight_rates WHERE destination = p_destination;
        EXCEPTION
            WHEN NO_DATA_FOUND THEN
                RAISE_APPLICATION_ERROR(-20211, 'no freight to ' || p_destination);
        END;
        INSERT INTO freight_quotes (destination) VALUES (p_destination);
        RETURN l_price;
    END quote;

END freight_pkg;
/
