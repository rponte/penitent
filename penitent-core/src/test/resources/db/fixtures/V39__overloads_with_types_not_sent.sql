-- Overloads where one version takes a type Penitent does not send, such as a BFILE, as DBMS_LOB has (#281): the other
-- version is the one meant, and the choice must not be refused as ambiguous.

CREATE OR REPLACE PACKAGE FIXTURE_NOT_SENT AS

	FUNCTION text_or_file(p_value CLOB) RETURN VARCHAR2;
	FUNCTION text_or_file(p_value BFILE) RETURN VARCHAR2;

	FUNCTION bytes_or_file(p_value BLOB) RETURN VARCHAR2;
	FUNCTION bytes_or_file(p_value BFILE) RETURN VARCHAR2;

	FUNCTION raw_or_file(p_value RAW) RETURN VARCHAR2;
	FUNCTION raw_or_file(p_value BFILE) RETURN VARCHAR2;

	FUNCTION varchar_or_file(p_value VARCHAR2, p_amount NUMBER) RETURN VARCHAR2;
	FUNCTION varchar_or_file(p_value BFILE, p_amount NUMBER) RETURN VARCHAR2;

	FUNCTION number_or_file(p_value NUMBER) RETURN VARCHAR2;
	FUNCTION number_or_file(p_value BFILE) RETURN VARCHAR2;

	FUNCTION date_or_file(p_value DATE) RETURN VARCHAR2;
	FUNCTION date_or_file(p_value BFILE) RETURN VARCHAR2;

	FUNCTION boolean_or_file(p_value BOOLEAN) RETURN VARCHAR2;
	FUNCTION boolean_or_file(p_value BFILE) RETURN VARCHAR2;

	FUNCTION interval_or_file(p_value INTERVAL DAY TO SECOND) RETURN VARCHAR2;
	FUNCTION interval_or_file(p_value BFILE) RETURN VARCHAR2;

	FUNCTION rowid_or_file(p_value ROWID) RETURN VARCHAR2;
	FUNCTION rowid_or_file(p_value BFILE) RETURN VARCHAR2;

	-- each version takes a BFILE in one parameter and a known type in the other: neither is better in both
	FUNCTION crossed(p_first BFILE, p_second VARCHAR2) RETURN VARCHAR2;
	FUNCTION crossed(p_first VARCHAR2, p_second BFILE) RETURN VARCHAR2;

	-- the only version takes a BFILE: it is still the one chosen, as before
	FUNCTION only_file(p_value BFILE) RETURN VARCHAR2;

END FIXTURE_NOT_SENT;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_NOT_SENT AS

	FUNCTION text_or_file(p_value CLOB) RETURN VARCHAR2 IS BEGIN RETURN 'CLOB ' || p_value; END;
	FUNCTION text_or_file(p_value BFILE) RETURN VARCHAR2 IS BEGIN RETURN 'BFILE'; END;

	FUNCTION bytes_or_file(p_value BLOB) RETURN VARCHAR2 IS BEGIN RETURN 'BLOB ' || DBMS_LOB.GETLENGTH(p_value); END;
	FUNCTION bytes_or_file(p_value BFILE) RETURN VARCHAR2 IS BEGIN RETURN 'BFILE'; END;

	FUNCTION raw_or_file(p_value RAW) RETURN VARCHAR2 IS BEGIN RETURN 'RAW ' || UTL_RAW.LENGTH(p_value); END;
	FUNCTION raw_or_file(p_value BFILE) RETURN VARCHAR2 IS BEGIN RETURN 'BFILE'; END;

	FUNCTION varchar_or_file(p_value VARCHAR2, p_amount NUMBER) RETURN VARCHAR2 IS
	BEGIN RETURN 'VARCHAR2 ' || SUBSTR(p_value, 1, p_amount); END;
	FUNCTION varchar_or_file(p_value BFILE, p_amount NUMBER) RETURN VARCHAR2 IS BEGIN RETURN 'BFILE'; END;

	FUNCTION number_or_file(p_value NUMBER) RETURN VARCHAR2 IS BEGIN RETURN 'NUMBER ' || p_value; END;
	FUNCTION number_or_file(p_value BFILE) RETURN VARCHAR2 IS BEGIN RETURN 'BFILE'; END;

	FUNCTION date_or_file(p_value DATE) RETURN VARCHAR2 IS BEGIN RETURN 'DATE ' || TO_CHAR(p_value, 'YYYY-MM-DD'); END;
	FUNCTION date_or_file(p_value BFILE) RETURN VARCHAR2 IS BEGIN RETURN 'BFILE'; END;

	FUNCTION boolean_or_file(p_value BOOLEAN) RETURN VARCHAR2 IS
	BEGIN RETURN CASE WHEN p_value THEN 'BOOLEAN TRUE' WHEN NOT p_value THEN 'BOOLEAN FALSE' ELSE 'BOOLEAN' END; END;
	FUNCTION boolean_or_file(p_value BFILE) RETURN VARCHAR2 IS BEGIN RETURN 'BFILE'; END;

	FUNCTION interval_or_file(p_value INTERVAL DAY TO SECOND) RETURN VARCHAR2 IS
	BEGIN RETURN 'INTERVAL ' || EXTRACT(HOUR FROM p_value); END;
	FUNCTION interval_or_file(p_value BFILE) RETURN VARCHAR2 IS BEGIN RETURN 'BFILE'; END;

	FUNCTION rowid_or_file(p_value ROWID) RETURN VARCHAR2 IS BEGIN RETURN 'ROWID'; END;
	FUNCTION rowid_or_file(p_value BFILE) RETURN VARCHAR2 IS BEGIN RETURN 'BFILE'; END;

	FUNCTION crossed(p_first BFILE, p_second VARCHAR2) RETURN VARCHAR2 IS BEGIN RETURN 'FIRST'; END;
	FUNCTION crossed(p_first VARCHAR2, p_second BFILE) RETURN VARCHAR2 IS BEGIN RETURN 'SECOND'; END;

	FUNCTION only_file(p_value BFILE) RETURN VARCHAR2 IS BEGIN RETURN 'BFILE'; END;

END FIXTURE_NOT_SENT;
/
