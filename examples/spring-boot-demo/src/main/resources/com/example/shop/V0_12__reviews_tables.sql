-- Example 12, Bean Validation: the products' reviews, and REVIEW_T, the OBJECT type REVIEWS_PKG takes one as. The
-- table checks the rating too: what Bean Validation refuses in Java, before the call, the database would refuse in
-- the routine, as its error. Mapped by com.example.shop.validation.Reviews.

CREATE TABLE reviews (
    id         NUMBER GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    product_id NUMBER NOT NULL REFERENCES products,
    rating     NUMBER(1) NOT NULL CHECK (rating BETWEEN 1 AND 5),
    author     VARCHAR2(60) NOT NULL,
    body       VARCHAR2(400)
);

CREATE TYPE review_t AS OBJECT (
    product_id NUMBER,
    rating     NUMBER(1),
    author     VARCHAR2(60),
    body       VARCHAR2(400)
);
/
