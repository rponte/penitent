-- Routines bound by position whose parameters a @PlsqlParam names (#292): by position it does not bind, so the
-- library checks it against the parameter at its position.

CREATE OR REPLACE PACKAGE FIXTURE_PARAM_CHECK AS

	FUNCTION twice(p_value NUMBER) RETURN NUMBER;

	PROCEDURE halve(p_value NUMBER, p_half OUT NUMBER);

	-- versions told apart by their types, which name their parameter differently
	FUNCTION kind(p_number NUMBER) RETURN VARCHAR2;
	FUNCTION kind(p_text VARCHAR2) RETURN VARCHAR2;

END FIXTURE_PARAM_CHECK;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_PARAM_CHECK AS

	FUNCTION twice(p_value NUMBER) RETURN NUMBER IS
	BEGIN
		RETURN p_value * 2;
	END;

	PROCEDURE halve(p_value NUMBER, p_half OUT NUMBER) IS
	BEGIN
		p_half := p_value / 2;
	END;

	FUNCTION kind(p_number NUMBER) RETURN VARCHAR2 IS
	BEGIN
		RETURN 'number';
	END;

	FUNCTION kind(p_text VARCHAR2) RETURN VARCHAR2 IS
	BEGIN
		RETURN 'text';
	END;

END FIXTURE_PARAM_CHECK;
/

CREATE OR REPLACE FUNCTION FIXTURE_PARAM_CHECK_TWICE(p_value NUMBER) RETURN NUMBER IS
BEGIN
	RETURN p_value * 2;
END;
/
