--
-- A JSON document kept as text, as on 19c, which has no JSON type: VARCHAR2 and CLOB parameters, return values, OUT
-- and IN OUT, cursor columns, an object's attributes and a collection's elements, which a PlsqlJson declares to be
-- JSON (#136). On every version.
--
CREATE TYPE JSON_TEXT_DOC_T AS OBJECT (ID NUMBER, DOC VARCHAR2(4000), BIG CLOB);
/

CREATE TYPE JSON_TEXT_LIST_T AS TABLE OF VARCHAR2(4000);
/

CREATE OR REPLACE PACKAGE FIXTURE_JSON_TEXT AS
	FUNCTION echo_varchar(p_doc VARCHAR2) RETURN VARCHAR2;
	FUNCTION echo_clob(p_doc CLOB) RETURN CLOB;
	FUNCTION length_of(p_doc CLOB) RETURN NUMBER;
	PROCEDURE out_clob(p_doc OUT CLOB);
	PROCEDURE wrap_clob(p_doc IN OUT CLOB);
	FUNCTION not_json RETURN VARCHAR2;
	FUNCTION rows RETURN SYS_REFCURSOR;
	FUNCTION echo_doc(p_doc JSON_TEXT_DOC_T) RETURN JSON_TEXT_DOC_T;
	FUNCTION echo_list(p_docs JSON_TEXT_LIST_T) RETURN JSON_TEXT_LIST_T;
END FIXTURE_JSON_TEXT;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_JSON_TEXT AS
	FUNCTION echo_varchar(p_doc VARCHAR2) RETURN VARCHAR2 IS BEGIN RETURN p_doc; END;
	FUNCTION echo_clob(p_doc CLOB) RETURN CLOB IS BEGIN RETURN p_doc; END;
	FUNCTION length_of(p_doc CLOB) RETURN NUMBER IS BEGIN RETURN DBMS_LOB.GETLENGTH(p_doc); END;
	PROCEDURE out_clob(p_doc OUT CLOB) IS BEGIN p_doc := '{"out":true}'; END;
	PROCEDURE wrap_clob(p_doc IN OUT CLOB) IS BEGIN p_doc := '{"wrapped":' || p_doc || '}'; END;
	FUNCTION not_json RETURN VARCHAR2 IS BEGIN RETURN 'not json'; END;
	FUNCTION rows RETURN SYS_REFCURSOR IS
		l_rows SYS_REFCURSOR;
	BEGIN
		OPEN l_rows FOR
			SELECT 1 AS id, '{"name":"one"}' AS doc, TO_CLOB('[1,2]') AS big FROM dual
			UNION ALL
			SELECT 2, NULL, NULL FROM dual;
		RETURN l_rows;
	END;
	FUNCTION echo_doc(p_doc JSON_TEXT_DOC_T) RETURN JSON_TEXT_DOC_T IS BEGIN RETURN p_doc; END;
	FUNCTION echo_list(p_docs JSON_TEXT_LIST_T) RETURN JSON_TEXT_LIST_T IS BEGIN RETURN p_docs; END;
END FIXTURE_JSON_TEXT;
/
