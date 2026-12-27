--
-- An INDEX BY of DATE, TIMESTAMP and TIMESTAMP WITH LOCAL TIME ZONE, read as a return value, an OUT and a RECORD's
-- field, whose elements the driver gives as nulls through its own types (#639).
--

CREATE OR REPLACE PACKAGE FIXTURE_INDEX_BY_DATES AS
	TYPE dates IS TABLE OF DATE INDEX BY PLS_INTEGER;
	TYPE stamps IS TABLE OF TIMESTAMP INDEX BY PLS_INTEGER;
	TYPE local_stamps IS TABLE OF TIMESTAMP WITH LOCAL TIME ZONE INDEX BY PLS_INTEGER;
	TYPE with_dates IS RECORD (v dates);

	FUNCTION dates_of RETURN dates;
	FUNCTION stamps_of RETURN stamps;
	FUNCTION local_stamps_of RETURN local_stamps;
	FUNCTION with_dates_of RETURN with_dates;
	FUNCTION gap_dates RETURN dates;
	PROCEDURE dates_out(p_value OUT dates);
END FIXTURE_INDEX_BY_DATES;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_INDEX_BY_DATES AS
	FUNCTION dates_of RETURN dates IS
		l dates;
	BEGIN
		l(1) := TO_DATE('2026-12-27 10:30:15', 'YYYY-MM-DD HH24:MI:SS');
		RETURN l;
	END;

	FUNCTION stamps_of RETURN stamps IS
		l stamps;
	BEGIN
		l(1) := TO_TIMESTAMP('2026-12-27 10:30:15.123456', 'YYYY-MM-DD HH24:MI:SS.FF6');
		RETURN l;
	END;

	FUNCTION local_stamps_of RETURN local_stamps IS
		l local_stamps;
	BEGIN
		l(1) := TO_TIMESTAMP_TZ('2026-12-27 10:30:15 +00:00', 'YYYY-MM-DD HH24:MI:SS TZH:TZM');
		RETURN l;
	END;

	FUNCTION with_dates_of RETURN with_dates IS
		l with_dates;
	BEGIN
		l.v := dates_of;
		RETURN l;
	END;

	-- a wall time that America/Sao_Paulo skipped, as its daylight saving time began in 2018
	FUNCTION gap_dates RETURN dates IS
		l dates;
	BEGIN
		l(1) := TO_DATE('2018-11-04 00:30:00', 'YYYY-MM-DD HH24:MI:SS');
		RETURN l;
	END;

	PROCEDURE dates_out(p_value OUT dates) IS BEGIN p_value := dates_of; END;
END FIXTURE_INDEX_BY_DATES;
/
