--
-- An IN OUT of PLS_INTEGER, of BINARY_INTEGER, its synonym, and of their subtypes (#484, #488). Bound from JDBC, the
-- value arrives as a NUMBER, which Oracle converts, and then checks none of the subtype's constraints: a NULL in a
-- NATURALN, a -1 in a NATURAL, went in. And no value but NULL went in at all, the driver refusing the output's type
-- (ORA-17012). A subtype of NUMBER, NOT NULL, is checked, and is here to stay so. Each procedure adds one, NULL
-- staying NULL where the type lets it.
--
CREATE PACKAGE FIXTURE_IN_OUT_INTS AS
	SUBTYPE range_t IS PLS_INTEGER RANGE 1 .. 10;
	SUBTYPE id_t IS NUMBER NOT NULL;
	PROCEDURE add_pls(p_value IN OUT PLS_INTEGER);
	PROCEDURE add_binary(p_value IN OUT BINARY_INTEGER);
	PROCEDURE add_natural(p_value IN OUT NATURAL);
	PROCEDURE add_naturaln(p_value IN OUT NATURALN);
	PROCEDURE add_positiven(p_value IN OUT POSITIVEN);
	PROCEDURE add_simple(p_value IN OUT SIMPLE_INTEGER);
	PROCEDURE add_range(p_value IN OUT range_t);
	PROCEDURE add_id(p_value IN OUT id_t);
	FUNCTION add_and_name(p_name IN VARCHAR2, p_value IN OUT NATURALN, p_out OUT PLS_INTEGER) RETURN VARCHAR2;
END FIXTURE_IN_OUT_INTS;
/
CREATE PACKAGE BODY FIXTURE_IN_OUT_INTS AS
	PROCEDURE add_pls(p_value IN OUT PLS_INTEGER) IS BEGIN p_value := p_value + 1; END;
	PROCEDURE add_binary(p_value IN OUT BINARY_INTEGER) IS BEGIN p_value := p_value + 1; END;
	PROCEDURE add_natural(p_value IN OUT NATURAL) IS BEGIN p_value := p_value + 1; END;
	PROCEDURE add_naturaln(p_value IN OUT NATURALN) IS BEGIN p_value := p_value + 1; END;
	PROCEDURE add_positiven(p_value IN OUT POSITIVEN) IS BEGIN p_value := p_value + 1; END;
	PROCEDURE add_simple(p_value IN OUT SIMPLE_INTEGER) IS BEGIN p_value := p_value + 1; END;
	PROCEDURE add_range(p_value IN OUT range_t) IS BEGIN p_value := p_value + 1; END;
	PROCEDURE add_id(p_value IN OUT id_t) IS BEGIN p_value := p_value + 1; END;
	FUNCTION add_and_name(p_name IN VARCHAR2, p_value IN OUT NATURALN, p_out OUT PLS_INTEGER) RETURN VARCHAR2 IS
	BEGIN
		p_value := p_value + 1;
		p_out := p_value * 10;
		RETURN p_name || '=' || p_value;
	END;
END FIXTURE_IN_OUT_INTS;
/
