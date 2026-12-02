-- Example 9, more of what real schemas have: RATES, SHOP's name for RATES_PKG, a package of another team's schema,
-- CARRIERS, which SHOP may execute and does not own. A DBA creates CARRIERS and grants the EXECUTE, as
-- src/test/resources/db/init/02_carriers_schema.sql does for the tests. Mapped by com.example.shop.shipping.Rates,
-- which names the synonym, not the other schema.

CREATE OR REPLACE SYNONYM rates FOR carriers.rates_pkg;
