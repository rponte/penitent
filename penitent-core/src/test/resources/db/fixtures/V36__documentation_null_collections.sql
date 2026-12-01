-- The examples of docs/types.md for a NULL collection: customer 1 has tags, customer 2 an empty list of them, and
-- customer 3 none at all, a NULL collection.

CREATE TYPE CUSTOMER_TAGS_T AS OBJECT (
	CUSTOMER_ID NUMBER,
	TAGS        TAG_LIST_T  -- NULL for customer 3
);
/

CREATE OR REPLACE PACKAGE CUSTOMER_TAGS_PKG AS

	FUNCTION tags_of(p_id NUMBER) RETURN TAG_LIST_T;              -- 1: ('vip'), 2: an empty list, 3: NULL
	FUNCTION card_of(p_id NUMBER) RETURN CUSTOMER_TAGS_T;          -- its TAGS as tags_of gives them
	FUNCTION tags_given(p_tags TAG_LIST_T) RETURN VARCHAR2;        -- 'NULL', or 'COUNT=n'
	PROCEDURE tags_out(p_id NUMBER, p_tags OUT TAG_LIST_T);       -- as tags_of gives them

END CUSTOMER_TAGS_PKG;
/

CREATE OR REPLACE PACKAGE BODY CUSTOMER_TAGS_PKG AS

	FUNCTION tags_of(p_id NUMBER) RETURN TAG_LIST_T IS
	BEGIN
		RETURN CASE p_id WHEN 1 THEN TAG_LIST_T('vip') WHEN 2 THEN TAG_LIST_T() END;
	END;

	FUNCTION card_of(p_id NUMBER) RETURN CUSTOMER_TAGS_T IS
	BEGIN
		RETURN CUSTOMER_TAGS_T(p_id, tags_of(p_id));
	END;

	FUNCTION tags_given(p_tags TAG_LIST_T) RETURN VARCHAR2 IS
	BEGIN
		RETURN CASE WHEN p_tags IS NULL THEN 'NULL' ELSE 'COUNT=' || p_tags.COUNT END;
	END;

	PROCEDURE tags_out(p_id NUMBER, p_tags OUT TAG_LIST_T) IS
	BEGIN
		p_tags := tags_of(p_id);
	END;

END CUSTOMER_TAGS_PKG;
/
