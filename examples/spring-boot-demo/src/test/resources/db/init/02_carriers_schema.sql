-- Another team's schema, CARRIERS, which owns the carriers' rates and the package that prices a parcel: example 9
-- calls it from SHOP through a synonym, as an application often calls the code of a schema it does not own.
--
-- The container runs this script as SYS, once, after 01_shop_user.sql. Its objects are created here, as that team
-- would deploy them, and not by the demo's Flyway migrations: the application does not own them, and creating them
-- from SHOP would take CREATE ANY PROCEDURE, which no DBA would grant. SHOP gets EXECUTE on the package alone, which
-- the README's table of grants lists, and creates the synonym itself, in R__rates_synonym.sql.

ALTER SESSION SET CONTAINER = FREEPDB1;

-- owns code, and nobody connects as it
CREATE USER carriers NO AUTHENTICATION;
ALTER USER carriers QUOTA UNLIMITED ON users;

CREATE TABLE carriers.carrier_rates (
    carrier      VARCHAR2(10) PRIMARY KEY,
    base_price   NUMBER(10, 2) NOT NULL,
    price_per_kg NUMBER(10, 2) NOT NULL
);

INSERT INTO carriers.carrier_rates (carrier, base_price, price_per_kg) VALUES ('POST', 10.00, 2.50);
INSERT INTO carriers.carrier_rates (carrier, base_price, price_per_kg) VALUES ('COURIER', 25.00, 4.00);
COMMIT;

CREATE PACKAGE carriers.rates_pkg AS

    -- the price of shipping a parcel, each kilogram started counting whole; NULL for a carrier without rates
    FUNCTION price_of(p_carrier VARCHAR2, p_weight_kg NUMBER) RETURN NUMBER;

END rates_pkg;
/

CREATE PACKAGE BODY carriers.rates_pkg AS

    FUNCTION price_of(p_carrier VARCHAR2, p_weight_kg NUMBER) RETURN NUMBER IS
        l_price NUMBER;
    BEGIN
        SELECT MAX(base_price + price_per_kg * CEIL(p_weight_kg)) INTO l_price
          FROM carrier_rates
         WHERE carrier = p_carrier;
        RETURN l_price;
    END price_of;

END rates_pkg;
/

-- what SHOP may call, and nothing else of the schema
GRANT EXECUTE ON carriers.rates_pkg TO shop;
