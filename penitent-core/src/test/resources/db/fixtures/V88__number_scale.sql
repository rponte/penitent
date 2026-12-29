--
-- A NUMBER's precision and scale where PL/SQL keeps them (#659): an OBJECT's attribute, a package RECORD's field, a
-- %ROWTYPE's column, a collection's element and an INDEX BY's. Oracle rounds a value with more digits after the point
-- than the scale, without an error, and fails on one with more digits before it than the precision leaves. A routine's
-- parameter keeps neither, so P_FREE takes any value. Each routine says what PL/SQL received, in a form no session
-- setting changes.
--

CREATE TYPE FIXTURE_SCALE_T AS OBJECT (
	amount   NUMBER(10,2),
	hundreds NUMBER(5,-2),
	whole    NUMBER(5),
	ratio    FLOAT(5),
	free     NUMBER
);
/

CREATE TYPE FIXTURE_SCALE_LIST AS TABLE OF NUMBER(10,2);
/

CREATE TABLE FIXTURE_SCALE_ROW (amount NUMBER(10,2));

CREATE OR REPLACE PACKAGE FIXTURE_SCALE AS
	TYPE rec IS RECORD (amount NUMBER(10,2));
	TYPE amounts IS TABLE OF NUMBER(10,2) INDEX BY PLS_INTEGER;

	FUNCTION seen(p_value FIXTURE_SCALE_T) RETURN VARCHAR2;
	FUNCTION seen_rec(p_value rec) RETURN VARCHAR2;
	FUNCTION seen_row(p_value FIXTURE_SCALE_ROW%ROWTYPE) RETURN VARCHAR2;
	FUNCTION seen_list(p_value FIXTURE_SCALE_LIST) RETURN VARCHAR2;
	FUNCTION seen_amounts(p_value amounts) RETURN VARCHAR2;
	FUNCTION seen_free(p_free NUMBER) RETURN VARCHAR2;
END FIXTURE_SCALE;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_SCALE AS
	FUNCTION txt(p_number NUMBER) RETURN VARCHAR2 IS
	BEGIN
		RETURN NVL(TO_CHAR(p_number, 'TM9', 'NLS_NUMERIC_CHARACTERS=''.,'''), 'null');
	END;

	FUNCTION seen(p_value FIXTURE_SCALE_T) RETURN VARCHAR2 IS
	BEGIN
		RETURN txt(p_value.amount) || '|' || txt(p_value.hundreds) || '|' || txt(p_value.whole) || '|'
			|| txt(p_value.ratio) || '|' || txt(p_value.free);
	END;

	FUNCTION seen_rec(p_value rec) RETURN VARCHAR2 IS
	BEGIN
		RETURN txt(p_value.amount);
	END;

	FUNCTION seen_row(p_value FIXTURE_SCALE_ROW%ROWTYPE) RETURN VARCHAR2 IS
	BEGIN
		RETURN txt(p_value.amount);
	END;

	FUNCTION seen_list(p_value FIXTURE_SCALE_LIST) RETURN VARCHAR2 IS
		l_text VARCHAR2(4000);
	BEGIN
		FOR i IN 1 .. p_value.COUNT LOOP
			l_text := l_text || CASE WHEN i > 1 THEN '|' END || txt(p_value(i));
		END LOOP;
		RETURN l_text;
	END;

	FUNCTION seen_amounts(p_value amounts) RETURN VARCHAR2 IS
		l_text VARCHAR2(4000);
		l_key  PLS_INTEGER := p_value.FIRST;
	BEGIN
		WHILE l_key IS NOT NULL LOOP
			l_text := l_text || CASE WHEN l_key > p_value.FIRST THEN '|' END || txt(p_value(l_key));
			l_key := p_value.NEXT(l_key);
		END LOOP;
		RETURN l_text;
	END;

	FUNCTION seen_free(p_free NUMBER) RETURN VARCHAR2 IS
	BEGIN
		RETURN txt(p_free);
	END;
END FIXTURE_SCALE;
/
