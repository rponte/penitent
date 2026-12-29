-- Example 2, composites: OBJECT types, one inside another, a RECORD holding an OBJECT and a collection, a RECORD
-- holding a customers%ROWTYPE, a RECORD with a NOT NULL field, and a customers%ROWTYPE, in both directions. Mapped by
-- com.example.shop.composites.Customers.

CREATE OR REPLACE PACKAGE customers_pkg AS
    -- PL/SQL's own types, which only exist in this package: SQL and a table cannot use them
    TYPE tag_list_t IS TABLE OF VARCHAR2(30);
    TYPE customer_summary_rec IS RECORD (
        customer_id NUMBER,
        name        VARCHAR2(100),
        address     address_t,
        tags        tag_list_t
    );
    -- a field of a table's %ROWTYPE: the customer's whole row, with what is counted about it
    TYPE customer_profile_rec IS RECORD (
        customer  customers%ROWTYPE,
        tag_count NUMBER
    );
    -- a field PL/SQL declares NOT NULL, which takes a default: PL/SQL refuses a NULL there at compile time, but one
    -- bound from outside would reach the routine, which may read it as if it were not NULL
    TYPE contact_rec IS RECORD (
        customer_id NUMBER NOT NULL := 0,
        email       VARCHAR2(100)
    );

    FUNCTION  add_customer(p_card customer_card_t) RETURN NUMBER;          -- the new customer's id
    FUNCTION  card_of(p_id NUMBER) RETURN customer_card_t;                 -- a NULL address if it has none
    FUNCTION  normalize(p_address address_t) RETURN address_t;             -- NULL for NULL
    FUNCTION  summary_of(p_id NUMBER) RETURN customer_summary_rec;         -- every field NULL for an unknown id
    FUNCTION  find_customer(p_id NUMBER) RETURN customers%ROWTYPE;
    FUNCTION  profile_of(p_id NUMBER) RETURN customer_profile_rec;         -- the row, and how many tags it has
    PROCEDURE update_customer(p_row customers%ROWTYPE);                    -- every column, notes included
    PROCEDURE update_contact(p_contact contact_rec);                       -- the customer's e-mail
END customers_pkg;
/

CREATE OR REPLACE PACKAGE BODY customers_pkg AS

    FUNCTION address_of(p_row customers%ROWTYPE) RETURN address_t IS
    BEGIN
        IF p_row.street IS NULL AND p_row.city IS NULL AND p_row.zip IS NULL THEN
            RETURN NULL;
        END IF;
        RETURN address_t(p_row.street, p_row.city, p_row.zip);
    END;

    FUNCTION add_customer(p_card customer_card_t) RETURN NUMBER IS
        l_id customers.id%TYPE;
    BEGIN
        INSERT INTO customers (name, street, city, zip)
        VALUES (p_card.name, p_card.address.street, p_card.address.city, p_card.address.zip)
        RETURNING id INTO l_id;
        RETURN l_id;
    END;

    FUNCTION card_of(p_id NUMBER) RETURN customer_card_t IS
        l_row customers%ROWTYPE := find_customer(p_id);
    BEGIN
        RETURN customer_card_t(l_row.id, l_row.name, address_of(l_row));
    END;

    FUNCTION normalize(p_address address_t) RETURN address_t IS
    BEGIN
        IF p_address IS NULL THEN
            RETURN NULL;
        END IF;
        RETURN address_t(INITCAP(TRIM(p_address.street)), UPPER(TRIM(p_address.city)),
                         REGEXP_REPLACE(p_address.zip, '[^0-9]'));
    END;

    FUNCTION summary_of(p_id NUMBER) RETURN customer_summary_rec IS
        l_summary customer_summary_rec;
        l_row     customers%ROWTYPE;
    BEGIN
        SELECT * INTO l_row FROM customers WHERE id = p_id;
        l_summary.customer_id := l_row.id;
        l_summary.name := l_row.name;
        l_summary.address := address_of(l_row);
        SELECT tag BULK COLLECT INTO l_summary.tags FROM customer_tags WHERE customer_id = p_id ORDER BY tag;
        RETURN l_summary;
    EXCEPTION
        WHEN NO_DATA_FOUND THEN
            RETURN l_summary;   -- a RECORD cannot be NULL: its fields are
    END;

    FUNCTION find_customer(p_id NUMBER) RETURN customers%ROWTYPE IS
        l_row customers%ROWTYPE;
    BEGIN
        SELECT * INTO l_row FROM customers WHERE id = p_id;
        RETURN l_row;
    END;

    FUNCTION profile_of(p_id NUMBER) RETURN customer_profile_rec IS
        l_profile customer_profile_rec;
    BEGIN
        l_profile.customer := find_customer(p_id);
        SELECT COUNT(*) INTO l_profile.tag_count FROM customer_tags WHERE customer_id = p_id;
        RETURN l_profile;
    END;

    PROCEDURE update_customer(p_row customers%ROWTYPE) IS
    BEGIN
        UPDATE customers SET ROW = p_row WHERE id = p_row.id;
    END;

    PROCEDURE update_contact(p_contact contact_rec) IS
    BEGIN
        UPDATE customers SET email = p_contact.email WHERE id = p_contact.customer_id;
    END;

END customers_pkg;
/
