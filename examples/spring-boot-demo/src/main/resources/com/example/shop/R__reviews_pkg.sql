-- Example 12, Bean Validation: a package that takes a review as an OBJECT and reads the products' ratings. Mapped by
-- com.example.shop.validation.Reviews, whose constraints refuse an invalid argument before the call.

CREATE OR REPLACE PACKAGE reviews_pkg AS

    -- a new review; its id. A rating outside 1 to 5 breaks the table's CHECK: ORA-02290, the routine's error.
    FUNCTION add_review(p_review review_t) RETURN NUMBER;

    -- the product's average rating, to one decimal; NULL for a product without reviews
    FUNCTION average_rating(p_product_id NUMBER) RETURN NUMBER;

    -- removes the author's reviews; how many
    FUNCTION remove_reviews_by(p_author VARCHAR2) RETURN NUMBER;

END reviews_pkg;
/

CREATE OR REPLACE PACKAGE BODY reviews_pkg AS

    FUNCTION add_review(p_review review_t) RETURN NUMBER IS
        l_id reviews.id%TYPE;
    BEGIN
        INSERT INTO reviews (product_id, rating, author, body)
        VALUES (p_review.product_id, p_review.rating, p_review.author, p_review.body)
        RETURNING id INTO l_id;
        RETURN l_id;
    END add_review;

    FUNCTION average_rating(p_product_id NUMBER) RETURN NUMBER IS
        l_average NUMBER;
    BEGIN
        SELECT ROUND(AVG(rating), 1) INTO l_average FROM reviews WHERE product_id = p_product_id;
        RETURN l_average;
    END average_rating;

    FUNCTION remove_reviews_by(p_author VARCHAR2) RETURN NUMBER IS
    BEGIN
        DELETE FROM reviews WHERE author = p_author;
        RETURN SQL%ROWCOUNT;
    END remove_reviews_by;

END reviews_pkg;
/
