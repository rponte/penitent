-- A null sent to a parameter of a NOT NULL subtype (#438): Oracle refuses it at the call, with ORA-06502 alone, which
-- names neither the parameter nor the constraint. The dictionary gives only the base type, so the call cannot be
-- refused before; the failure names the null arguments instead. A count of the calls that ran tells a failure at the
-- call from one in the body.
CREATE OR REPLACE PACKAGE FIXTURE_NOT_NULL_SUBTYPE AS
	SUBTYPE amount_t IS NUMBER NOT NULL;

	g_required NUMBER NOT NULL := 0;

	FUNCTION calls RETURN NUMBER;

	FUNCTION naturaln_in(p NATURALN) RETURN NUMBER;

	FUNCTION positiven_in(p POSITIVEN) RETURN NUMBER;

	FUNCTION simple_in(p SIMPLE_INTEGER) RETURN NUMBER;

	FUNCTION amount_in(p amount_t) RETURN NUMBER;

	FUNCTION required_in(p g_required%TYPE) RETURN NUMBER;

	FUNCTION two_in(p_first NATURALN, p_second VARCHAR2) RETURN NUMBER;

	PROCEDURE naturaln_inout(p IN OUT NATURALN);

	PROCEDURE amount_inout(p IN OUT amount_t);

	PROCEDURE naturaln_out(p OUT NATURALN);

	FUNCTION null_amount RETURN amount_t;

	-- ORA-06502 raised in the body, not at the call
	FUNCTION body_fails(p NUMBER) RETURN NUMBER;

	FUNCTION natural_in(p NATURAL) RETURN NUMBER;
END FIXTURE_NOT_NULL_SUBTYPE;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_NOT_NULL_SUBTYPE AS
	g_calls NUMBER := 0;

	FUNCTION calls RETURN NUMBER IS
	BEGIN
		RETURN g_calls;
	END;

	FUNCTION naturaln_in(p NATURALN) RETURN NUMBER IS
	BEGIN
		g_calls := g_calls + 1;
		RETURN p;
	END;

	FUNCTION positiven_in(p POSITIVEN) RETURN NUMBER IS
	BEGIN
		g_calls := g_calls + 1;
		RETURN p;
	END;

	FUNCTION simple_in(p SIMPLE_INTEGER) RETURN NUMBER IS
	BEGIN
		g_calls := g_calls + 1;
		RETURN p;
	END;

	FUNCTION amount_in(p amount_t) RETURN NUMBER IS
	BEGIN
		g_calls := g_calls + 1;
		RETURN p;
	END;

	FUNCTION required_in(p g_required%TYPE) RETURN NUMBER IS
	BEGIN
		g_calls := g_calls + 1;
		RETURN p;
	END;

	FUNCTION two_in(p_first NATURALN, p_second VARCHAR2) RETURN NUMBER IS
	BEGIN
		g_calls := g_calls + 1;
		RETURN p_first;
	END;

	PROCEDURE naturaln_inout(p IN OUT NATURALN) IS
	BEGIN
		g_calls := g_calls + 1;
	END;

	PROCEDURE amount_inout(p IN OUT amount_t) IS
	BEGIN
		g_calls := g_calls + 1;
	END;

	PROCEDURE naturaln_out(p OUT NATURALN) IS
	BEGIN
		g_calls := g_calls + 1;
	END;

	FUNCTION null_amount RETURN amount_t IS
		v NUMBER;
	BEGIN
		g_calls := g_calls + 1;
		RETURN v;
	END;

	FUNCTION body_fails(p NUMBER) RETURN NUMBER IS
		v NUMBER(1);
	BEGIN
		g_calls := g_calls + 1;
		v := p;
		RETURN v;
	END;

	FUNCTION natural_in(p NATURAL) RETURN NUMBER IS
	BEGIN
		g_calls := g_calls + 1;
		RETURN p;
	END;
END FIXTURE_NOT_NULL_SUBTYPE;
/
