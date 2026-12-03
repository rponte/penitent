-- Example 9, more of what real schemas have: LOGISTICS, another name for SHIPPING_PKG in its own schema, as older
-- code of a schema often calls a package. Mapped by com.example.shop.shipping.Logistics, which names the synonym, not
-- the package. A private synonym is editioned once PlsqlMocks.prepare enables editions on SHOP, along with the
-- package it points to.

CREATE OR REPLACE SYNONYM logistics FOR shipping_pkg;
