-- Example 5, JSON: a product's specification, a document in Oracle's JSON type, and its label, a text that a CLOB
-- column checks IS JSON, which keeps it as written. Mapped by com.example.shop.json.ProductSpecs.

CREATE TABLE product_specs (
    product_id NUMBER PRIMARY KEY REFERENCES products,
    spec       JSON NOT NULL
);

CREATE TABLE product_labels (
    product_id NUMBER PRIMARY KEY REFERENCES products,
    label      CLOB NOT NULL CHECK (label IS JSON)
);
