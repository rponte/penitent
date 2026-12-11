--
-- Cursors with a collection column, CAST(MULTISET(...)) or a constructor, which Penitent does not read yet (#408) and
-- refuses before any row, whatever the property's type (#409): a nested table and a VARRAY, NULL, an OUT, no rows, a
-- one-column cursor, and the ways out: the elements selected with TABLE(), and an OBJECT column holding the collection.
--

CREATE TYPE PERSON_NAMES_T AS OBJECT (ID NUMBER, NAMES NAME_LIST_T);
/

CREATE OR REPLACE PACKAGE FIXTURE_COLLECTION_COLUMNS AS
	FUNCTION names RETURN SYS_REFCURSOR;
	FUNCTION codes RETURN SYS_REFCURSOR;
	PROCEDURE out_names(p_names OUT SYS_REFCURSOR);
	FUNCTION no_names RETURN SYS_REFCURSOR;
	FUNCTION names_only RETURN SYS_REFCURSOR;
	FUNCTION names_as_rows RETURN SYS_REFCURSOR;
	FUNCTION names_in_objects RETURN SYS_REFCURSOR;
END FIXTURE_COLLECTION_COLUMNS;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_COLLECTION_COLUMNS AS
	-- person 1 has names a and b, person 2 a NULL collection
	FUNCTION names RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR
			SELECT p.id,
			       CASE WHEN p.id = 1
			            THEN CAST(MULTISET(SELECT CHR(96 + LEVEL) FROM dual CONNECT BY LEVEL <= 2) AS NAME_LIST_T)
			       END AS names
			  FROM (SELECT LEVEL AS id FROM dual CONNECT BY LEVEL <= 2) p
			 ORDER BY p.id;
		RETURN c;
	END;

	FUNCTION codes RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR SELECT 1 AS id, NUMBER_VARRAY_T(10, 20) AS names FROM dual;
		RETURN c;
	END;

	PROCEDURE out_names(p_names OUT SYS_REFCURSOR) IS
	BEGIN
		p_names := names();
	END;

	FUNCTION no_names RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR SELECT 1 AS id, NAME_LIST_T('a') AS names FROM dual WHERE 1 = 0;
		RETURN c;
	END;

	FUNCTION names_only RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR SELECT NAME_LIST_T('a', 'b') AS names FROM dual;
		RETURN c;
	END;

	-- the way out: the elements as rows of their own, with their parent's key
	FUNCTION names_as_rows RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR
			SELECT 1 AS id, t.COLUMN_VALUE AS name FROM TABLE(NAME_LIST_T('a', 'b')) t;
		RETURN c;
	END;

	-- the other way out: the collection as an attribute of an OBJECT column
	FUNCTION names_in_objects RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR SELECT 1 AS id, PERSON_NAMES_T(1, NAME_LIST_T('a', 'b')) AS person FROM dual;
		RETURN c;
	END;
END FIXTURE_COLLECTION_COLUMNS;
/
