-- Example 9, more of what real schemas have: overloaded routines, parameters with a DEFAULT, a TIMESTAMP WITH TIME
-- ZONE, intervals, and a CLOB and a BLOB above 32 KB. Mapped by com.example.shop.shipping.Shipping, by position, and
-- by ShippingByName, by name; R__logistics_synonym.sql gives it another name.

CREATE OR REPLACE PACKAGE shipping_pkg AS

    -- a new shipment of the order; its id. The carrier, last, can be left out by position.
    FUNCTION ship(p_order_id      NUMBER,
                  p_tracking_code VARCHAR2,
                  p_shipped_at    TIMESTAMP WITH TIME ZONE,
                  p_carrier       VARCHAR2 DEFAULT 'POST') RETURN NUMBER;

    -- overloads: the carrier of a shipment, found by its id or by its tracking code; NULL for none
    FUNCTION carrier_of(p_shipment_id NUMBER) RETURN VARCHAR2;
    FUNCTION carrier_of(p_tracking_code VARCHAR2) RETURN VARCHAR2;

    -- how long the carrier takes, express in half the time. Both have a DEFAULT: by position, only the last ones can
    -- be left out; by name, any of them.
    FUNCTION transit_time(p_carrier VARCHAR2 DEFAULT 'POST',
                          p_express BOOLEAN DEFAULT FALSE) RETURN INTERVAL DAY TO SECOND;

    -- when the shipment arrives, at the offset it was shipped with
    FUNCTION estimated_arrival(p_shipment_id NUMBER) RETURN TIMESTAMP WITH TIME ZONE;

    -- the last day of a warranty that starts on the delivery
    FUNCTION warranty_ends(p_delivered_on DATE, p_warranty INTERVAL YEAR TO MONTH) RETURN DATE;

    -- a CLOB and a BLOB, of any size, both ways
    PROCEDURE save_packing_list(p_shipment_id NUMBER, p_packing_list CLOB);
    FUNCTION packing_list_of(p_shipment_id NUMBER) RETURN CLOB;
    PROCEDURE save_label(p_shipment_id NUMBER, p_label BLOB);
    FUNCTION label_of(p_shipment_id NUMBER) RETURN BLOB;

END shipping_pkg;
/

CREATE OR REPLACE PACKAGE BODY shipping_pkg AS

    FUNCTION ship(p_order_id      NUMBER,
                  p_tracking_code VARCHAR2,
                  p_shipped_at    TIMESTAMP WITH TIME ZONE,
                  p_carrier       VARCHAR2 DEFAULT 'POST') RETURN NUMBER IS
        l_id shipments.id%TYPE;
    BEGIN
        INSERT INTO shipments (order_id, tracking_code, shipped_at, carrier)
        VALUES (p_order_id, p_tracking_code, p_shipped_at, p_carrier)
        RETURNING id INTO l_id;
        RETURN l_id;
    END ship;

    FUNCTION carrier_of(p_shipment_id NUMBER) RETURN VARCHAR2 IS
        l_carrier shipments.carrier%TYPE;
    BEGIN
        SELECT MAX(carrier) INTO l_carrier FROM shipments WHERE id = p_shipment_id;
        RETURN l_carrier;
    END carrier_of;

    FUNCTION carrier_of(p_tracking_code VARCHAR2) RETURN VARCHAR2 IS
        l_carrier shipments.carrier%TYPE;
    BEGIN
        SELECT MAX(carrier) INTO l_carrier FROM shipments WHERE tracking_code = p_tracking_code;
        RETURN l_carrier;
    END carrier_of;

    FUNCTION transit_time(p_carrier VARCHAR2 DEFAULT 'POST',
                          p_express BOOLEAN DEFAULT FALSE) RETURN INTERVAL DAY TO SECOND IS
        l_days INTERVAL DAY TO SECOND := CASE p_carrier
                                             WHEN 'COURIER' THEN INTERVAL '2' DAY
                                             ELSE INTERVAL '5' DAY
                                         END;
    BEGIN
        RETURN CASE WHEN p_express THEN l_days / 2 ELSE l_days END;
    END transit_time;

    FUNCTION estimated_arrival(p_shipment_id NUMBER) RETURN TIMESTAMP WITH TIME ZONE IS
        l_shipped_at shipments.shipped_at%TYPE;
        l_carrier    shipments.carrier%TYPE;
    BEGIN
        SELECT shipped_at, carrier INTO l_shipped_at, l_carrier FROM shipments WHERE id = p_shipment_id;
        RETURN l_shipped_at + transit_time(l_carrier);
    END estimated_arrival;

    FUNCTION warranty_ends(p_delivered_on DATE, p_warranty INTERVAL YEAR TO MONTH) RETURN DATE IS
    BEGIN
        RETURN ADD_MONTHS(p_delivered_on, EXTRACT(YEAR FROM p_warranty) * 12 + EXTRACT(MONTH FROM p_warranty)) - 1;
    END warranty_ends;

    PROCEDURE save_packing_list(p_shipment_id NUMBER, p_packing_list CLOB) IS
    BEGIN
        UPDATE shipments SET packing_list = p_packing_list WHERE id = p_shipment_id;
    END save_packing_list;

    FUNCTION packing_list_of(p_shipment_id NUMBER) RETURN CLOB IS
        l_packing_list shipments.packing_list%TYPE;
    BEGIN
        SELECT packing_list INTO l_packing_list FROM shipments WHERE id = p_shipment_id;
        RETURN l_packing_list;
    END packing_list_of;

    PROCEDURE save_label(p_shipment_id NUMBER, p_label BLOB) IS
    BEGIN
        UPDATE shipments SET label = p_label WHERE id = p_shipment_id;
    END save_label;

    FUNCTION label_of(p_shipment_id NUMBER) RETURN BLOB IS
        l_label shipments.label%TYPE;
    BEGIN
        SELECT label INTO l_label FROM shipments WHERE id = p_shipment_id;
        RETURN l_label;
    END label_of;

END shipping_pkg;
/
