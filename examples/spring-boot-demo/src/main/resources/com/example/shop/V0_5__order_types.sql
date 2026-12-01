-- Example 3, collections and cursors: the schema's collections, which SQL and PL/SQL both know: of an OBJECT, of
-- numbers and of texts, as nested tables, and a VARRAY, a list with a maximum size.

CREATE TYPE order_item_t AS OBJECT (
    product_id NUMBER,
    quantity   NUMBER(5),
    unit_price NUMBER(10, 2)
);
/

CREATE TYPE order_item_list_t AS TABLE OF order_item_t;
/

CREATE TYPE id_list_t AS TABLE OF NUMBER;
/

CREATE TYPE code_list_t AS TABLE OF VARCHAR2(20);
/

-- at most five elements: a sixth fails in PL/SQL, ORA-06532
CREATE TYPE sku_ranking_t AS VARRAY(5) OF VARCHAR2(20);
/
