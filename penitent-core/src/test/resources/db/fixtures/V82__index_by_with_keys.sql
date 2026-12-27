--
-- An INDEX BY PLS_INTEGER read and sent with its keys, as a Map (#227): of numbers with sparse and negative keys, of a
-- package RECORD, of DATEs, empty, as a return value, an OUT, an IN and an IN OUT. Each routine that takes one says
-- what PL/SQL received, its keys in order.
--

CREATE OR REPLACE PACKAGE FIXTURE_INDEX_BY_KEYS AS
	TYPE numbers IS TABLE OF NUMBER INDEX BY PLS_INTEGER;
	TYPE rec IS RECORD (id NUMBER, name VARCHAR2(20));
	TYPE recs IS TABLE OF rec INDEX BY PLS_INTEGER;
	TYPE dates IS TABLE OF DATE INDEX BY BINARY_INTEGER;
	TYPE names IS TABLE OF VARCHAR2(10) INDEX BY PLS_INTEGER;

	FUNCTION sparse RETURN numbers;
	FUNCTION none RETURN numbers;
	PROCEDURE sparse_out(p_value OUT numbers);
	FUNCTION recs_of RETURN recs;
	FUNCTION dates_of RETURN dates;
	FUNCTION seen(p_value numbers) RETURN VARCHAR2;
	FUNCTION seen_recs(p_value recs) RETURN VARCHAR2;
	FUNCTION seen_dates(p_value dates) RETURN VARCHAR2;
	FUNCTION seen_names(p_value names) RETURN VARCHAR2;
	FUNCTION echo(p_value numbers) RETURN numbers;
	PROCEDURE add_hundred(p_value IN OUT numbers);
	FUNCTION seen_two(p_first numbers, p_flag BOOLEAN, p_second recs) RETURN VARCHAR2;
END FIXTURE_INDEX_BY_KEYS;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_INDEX_BY_KEYS AS
	FUNCTION sparse RETURN numbers IS
		l numbers;
	BEGIN
		l(42) := 1;
		l(-5) := 9;
		l(7) := 3;
		l(8) := NULL;
		RETURN l;
	END;

	FUNCTION none RETURN numbers IS
		l numbers;
	BEGIN
		RETURN l;
	END;

	PROCEDURE sparse_out(p_value OUT numbers) IS BEGIN p_value := sparse; END;

	FUNCTION recs_of RETURN recs IS
		l recs;
	BEGIN
		l(10).id := 1;
		l(10).name := 'a';
		l(-3).id := 2;
		RETURN l;
	END;

	FUNCTION dates_of RETURN dates IS
		l dates;
	BEGIN
		l(2) := TO_DATE('2026-12-27 10:30:15', 'YYYY-MM-DD HH24:MI:SS');
		RETURN l;
	END;

	FUNCTION seen(p_value numbers) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i PLS_INTEGER := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || NVL(TO_CHAR(p_value(l_i)), '-') || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION seen_recs(p_value recs) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i PLS_INTEGER := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || NVL(TO_CHAR(p_value(l_i).id), '-') || '/' || NVL(p_value(l_i).name, '-')
				|| ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION seen_dates(p_value dates) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i PLS_INTEGER := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || TO_CHAR(p_value(l_i), 'YYYY-MM-DD HH24:MI:SS') || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION seen_names(p_value names) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i PLS_INTEGER := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || NVL(p_value(l_i), '-') || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo(p_value numbers) RETURN numbers IS BEGIN RETURN p_value; END;

	PROCEDURE add_hundred(p_value IN OUT numbers) IS BEGIN p_value(100) := 5; END;

	FUNCTION seen_two(p_first numbers, p_flag BOOLEAN, p_second recs) RETURN VARCHAR2 IS
	BEGIN
		RETURN seen(p_first) || '| ' || CASE WHEN p_flag THEN 'T' WHEN NOT p_flag THEN 'F' ELSE '-' END || ' | '
			|| seen_recs(p_second);
	END;
END FIXTURE_INDEX_BY_KEYS;
/
