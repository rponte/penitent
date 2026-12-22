-- A whole BINARY_DOUBLE or BINARY_FLOAT beyond 2^53 or 2^24, read into an integer type (#520): it arrived with other
-- last digits, read through the shortest decimal of the double. The paths V71's routines do not take: an OUT and a
-- cursor's column.
CREATE OR REPLACE PACKAGE FIXTURE_BINARY_WHOLE AS
	PROCEDURE out_double(p OUT BINARY_DOUBLE);

	PROCEDURE out_float(p OUT BINARY_FLOAT);

	FUNCTION rows_of RETURN SYS_REFCURSOR;
END FIXTURE_BINARY_WHOLE;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_BINARY_WHOLE AS
	PROCEDURE out_double(p OUT BINARY_DOUBLE) IS
	BEGIN
		p := POWER(2D, 60);
	END;

	PROCEDURE out_float(p OUT BINARY_FLOAT) IS
	BEGIN
		p := POWER(2F, 40);
	END;

	FUNCTION rows_of RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR SELECT POWER(2D, 60) AS d, POWER(2F, 40) AS f FROM DUAL;
		RETURN c;
	END;
END FIXTURE_BINARY_WHOLE;
/
