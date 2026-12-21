-- A value sent to a BINARY_DOUBLE or a BINARY_FLOAT goes as the double or the float the type holds, exactly, or is
-- refused (#508): routines that give back what they got, on every path, and a count of the calls that ran, to tell a
-- refusal before the call from a failure in it.
CREATE OR REPLACE TYPE BINF_OBJ AS OBJECT (d BINARY_DOUBLE, f BINARY_FLOAT);
/

CREATE OR REPLACE TYPE BINF_DOUBLES AS TABLE OF BINARY_DOUBLE;
/

CREATE OR REPLACE TYPE BINF_FLOATS AS TABLE OF BINARY_FLOAT;
/

CREATE OR REPLACE TYPE BINF_LISTS AS OBJECT (ds BINF_DOUBLES, fs BINF_FLOATS);
/

CREATE OR REPLACE PACKAGE FIXTURE_BINARY_FLOATING AS
	TYPE BINF_REC IS RECORD (d BINARY_DOUBLE, f BINARY_FLOAT);

	FUNCTION calls RETURN NUMBER;

	FUNCTION echo_double(p BINARY_DOUBLE) RETURN BINARY_DOUBLE;

	FUNCTION echo_float(p BINARY_FLOAT) RETURN BINARY_FLOAT;

	PROCEDURE inout_double(p IN OUT BINARY_DOUBLE);

	PROCEDURE inout_float(p IN OUT BINARY_FLOAT);

	FUNCTION echo_obj(p BINF_OBJ) RETURN BINF_OBJ;

	FUNCTION echo_rec(p BINF_REC) RETURN BINF_REC;

	FUNCTION echo_doubles(p BINF_DOUBLES) RETURN BINF_DOUBLES;

	FUNCTION echo_floats(p BINF_FLOATS) RETURN BINF_FLOATS;

	FUNCTION echo_lists(p BINF_LISTS) RETURN BINF_LISTS;

	-- the value the routine got, as Oracle writes a NUMBER, to see it in PL/SQL rather than read back
	FUNCTION seen_double(p BINARY_DOUBLE) RETURN VARCHAR2;
END FIXTURE_BINARY_FLOATING;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_BINARY_FLOATING AS
	g_calls NUMBER := 0;

	FUNCTION calls RETURN NUMBER IS
	BEGIN
		RETURN g_calls;
	END;

	FUNCTION echo_double(p BINARY_DOUBLE) RETURN BINARY_DOUBLE IS
	BEGIN
		g_calls := g_calls + 1;
		RETURN p;
	END;

	FUNCTION echo_float(p BINARY_FLOAT) RETURN BINARY_FLOAT IS
	BEGIN
		g_calls := g_calls + 1;
		RETURN p;
	END;

	PROCEDURE inout_double(p IN OUT BINARY_DOUBLE) IS
	BEGIN
		g_calls := g_calls + 1;
	END;

	PROCEDURE inout_float(p IN OUT BINARY_FLOAT) IS
	BEGIN
		g_calls := g_calls + 1;
	END;

	FUNCTION echo_obj(p BINF_OBJ) RETURN BINF_OBJ IS
	BEGIN
		g_calls := g_calls + 1;
		RETURN p;
	END;

	FUNCTION echo_rec(p BINF_REC) RETURN BINF_REC IS
	BEGIN
		g_calls := g_calls + 1;
		RETURN p;
	END;

	FUNCTION echo_doubles(p BINF_DOUBLES) RETURN BINF_DOUBLES IS
	BEGIN
		g_calls := g_calls + 1;
		RETURN p;
	END;

	FUNCTION echo_floats(p BINF_FLOATS) RETURN BINF_FLOATS IS
	BEGIN
		g_calls := g_calls + 1;
		RETURN p;
	END;

	FUNCTION echo_lists(p BINF_LISTS) RETURN BINF_LISTS IS
	BEGIN
		g_calls := g_calls + 1;
		RETURN p;
	END;

	FUNCTION seen_double(p BINARY_DOUBLE) RETURN VARCHAR2 IS
	BEGIN
		g_calls := g_calls + 1;
		RETURN TO_CHAR(CAST(p AS NUMBER), 'TM9', 'NLS_NUMERIC_CHARACTERS=''.,''');
	END;
END FIXTURE_BINARY_FLOATING;
/
