--
-- A block that writes into an input's placeholder (#372): an input is bound IN only, and the write goes nowhere. A
-- routine that takes an IN OUT may only be fed by it, which is allowed: SEEN hands back what it was fed, and changes it.
--

CREATE OR REPLACE PACKAGE FIXTURE_INPUT_WRITE AS
	PROCEDURE seen(p_value IN OUT NUMBER, p_seen OUT NUMBER);
END FIXTURE_INPUT_WRITE;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_INPUT_WRITE AS
	PROCEDURE seen(p_value IN OUT NUMBER, p_seen OUT NUMBER) IS
	BEGIN
		p_seen := p_value;
		p_value := p_value + 5;
	END;
END FIXTURE_INPUT_WRITE;
/
