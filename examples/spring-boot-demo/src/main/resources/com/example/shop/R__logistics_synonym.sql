-- Example 9, more of what real schemas have: another name for SHIPPING_PKG, as older code of a schema often calls a
-- package. Mapped by com.example.shop.shipping.Logistics, which names the synonym, not the package.

CREATE OR REPLACE SYNONYM logistics FOR shipping_pkg;
