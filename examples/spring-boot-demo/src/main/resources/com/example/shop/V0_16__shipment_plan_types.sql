-- Example 3, collections and cursors: an OBJECT with an attribute that is a collection of collections, an order's
-- shipment plan, its boxes each a list of SKUs. A collection of collections is a schema type like any other, and a
-- type's attribute may be one. Mapped by com.example.shop.collections.ShipmentPlan.

CREATE TYPE sku_list_t AS TABLE OF VARCHAR2(20);
/

-- a collection whose element is a collection: a box per element, the SKUs it holds
CREATE TYPE sku_box_list_t AS TABLE OF sku_list_t;
/

CREATE TYPE shipment_plan_t AS OBJECT (
    order_id NUMBER,
    boxes    sku_box_list_t
);
/
