-- Example 5, JSON: a JSON parameter and return value, an object and an array, a document read in PL/SQL, and a text
-- column checked IS JSON. Mapped by com.example.shop.json.ProductSpecs.

CREATE OR REPLACE PACKAGE product_specs_pkg AS
    PROCEDURE save_spec(p_product_id NUMBER, p_spec JSON);       -- replaces the product's specification
    FUNCTION  spec_of(p_product_id NUMBER) RETURN JSON;          -- NULL for a product without one
    FUNCTION  colors_of(p_product_id NUMBER) RETURN JSON;        -- the specification's colors, an array
    FUNCTION  weight_of(p_product_id NUMBER) RETURN NUMBER;      -- read from the document, in PL/SQL
    PROCEDURE save_label(p_product_id NUMBER, p_label CLOB);     -- a text the column checks IS JSON
    FUNCTION  label_of(p_product_id NUMBER) RETURN CLOB;         -- as it was written
END product_specs_pkg;
/

CREATE OR REPLACE PACKAGE BODY product_specs_pkg AS

    PROCEDURE save_spec(p_product_id NUMBER, p_spec JSON) IS
    BEGIN
        MERGE INTO product_specs s USING dual ON (s.product_id = p_product_id)
        WHEN MATCHED THEN UPDATE SET s.spec = p_spec
        WHEN NOT MATCHED THEN INSERT (product_id, spec) VALUES (p_product_id, p_spec);
    END;

    FUNCTION spec_of(p_product_id NUMBER) RETURN JSON IS
        l_spec JSON;
    BEGIN
        SELECT spec INTO l_spec FROM product_specs WHERE product_id = p_product_id;
        RETURN l_spec;
    EXCEPTION
        WHEN NO_DATA_FOUND THEN
            RETURN NULL;
    END;

    FUNCTION colors_of(p_product_id NUMBER) RETURN JSON IS
        l_colors JSON;
    BEGIN
        SELECT JSON_QUERY(spec, '$.colors' RETURNING JSON) INTO l_colors
          FROM product_specs WHERE product_id = p_product_id;
        RETURN l_colors;
    END;

    FUNCTION weight_of(p_product_id NUMBER) RETURN NUMBER IS
        l_weight NUMBER;
    BEGIN
        SELECT JSON_VALUE(spec, '$.weightKg' RETURNING NUMBER ERROR ON ERROR) INTO l_weight
          FROM product_specs WHERE product_id = p_product_id;
        RETURN l_weight;
    END;

    PROCEDURE save_label(p_product_id NUMBER, p_label CLOB) IS
    BEGIN
        MERGE INTO product_labels l USING dual ON (l.product_id = p_product_id)
        WHEN MATCHED THEN UPDATE SET l.label = p_label
        WHEN NOT MATCHED THEN INSERT (product_id, label) VALUES (p_product_id, p_label);
    END;

    FUNCTION label_of(p_product_id NUMBER) RETURN CLOB IS
        l_label CLOB;
    BEGIN
        SELECT label INTO l_label FROM product_labels WHERE product_id = p_product_id;
        RETURN l_label;
    END;

END product_specs_pkg;
/
