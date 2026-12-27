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

--
-- An INDEX BY PLS_INTEGER of composites with its keys (#227): of an OBJECT, of a table's %ROWTYPE, and of a package
-- RECORD with a TABLE OF field, read and sent.
--

CREATE TABLE FIXTURE_KEYED_ROW
(
	ID    NUMBER,
	NAME  VARCHAR2(20)
);

CREATE OR REPLACE PACKAGE FIXTURE_INDEX_BY_COMPOSITES AS
	TYPE addresses IS TABLE OF ADDRESS_T INDEX BY PLS_INTEGER;
	TYPE keyed_rows IS TABLE OF FIXTURE_KEYED_ROW%ROWTYPE INDEX BY PLS_INTEGER;
	TYPE bag IS RECORD (label VARCHAR2(20), names NAME_LIST_T);
	TYPE bags IS TABLE OF bag INDEX BY PLS_INTEGER;

	FUNCTION addresses_of RETURN addresses;
	FUNCTION seen_addresses(p_value addresses) RETURN VARCHAR2;
	FUNCTION echo_addresses(p_value addresses) RETURN addresses;
	FUNCTION rows_of RETURN keyed_rows;
	FUNCTION seen_rows(p_value keyed_rows) RETURN VARCHAR2;
	FUNCTION echo_rows(p_value keyed_rows) RETURN keyed_rows;
	FUNCTION bags_of RETURN bags;
	FUNCTION seen_bags(p_value bags) RETURN VARCHAR2;
	FUNCTION echo_bags(p_value bags) RETURN bags;
END FIXTURE_INDEX_BY_COMPOSITES;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_INDEX_BY_COMPOSITES AS
	FUNCTION addresses_of RETURN addresses IS
		l addresses;
	BEGIN
		l(20) := ADDRESS_T('B', 2);
		l(-1) := ADDRESS_T('A', NULL);
		l(5) := NULL;
		RETURN l;
	END;

	FUNCTION seen_addresses(p_value addresses) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i PLS_INTEGER := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN 'NULL'
				ELSE NVL(p_value(l_i).street, '-') || '/' || NVL(TO_CHAR(p_value(l_i).num), '-') END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_addresses(p_value addresses) RETURN addresses IS BEGIN RETURN p_value; END;

	FUNCTION rows_of RETURN keyed_rows IS
		l keyed_rows;
	BEGIN
		l(9).id := 1;
		l(9).name := 'a';
		l(-2).id := 2;
		RETURN l;
	END;

	FUNCTION seen_rows(p_value keyed_rows) RETURN VARCHAR2 IS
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

	FUNCTION echo_rows(p_value keyed_rows) RETURN keyed_rows IS BEGIN RETURN p_value; END;

	FUNCTION bags_of RETURN bags IS
		l bags;
	BEGIN
		l(3).label := 'x';
		l(3).names := NAME_LIST_T('a', 'b');
		l(1).label := 'y';
		l(1).names := NAME_LIST_T();
		RETURN l;
	END;

	FUNCTION seen_bags(p_value bags) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i PLS_INTEGER := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || NVL(p_value(l_i).label, '-') || '/'
				|| CASE WHEN p_value(l_i).names IS NULL THEN 'NULL' ELSE TO_CHAR(p_value(l_i).names.COUNT) END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_bags(p_value bags) RETURN bags IS BEGIN RETURN p_value; END;
END FIXTURE_INDEX_BY_COMPOSITES;
/
