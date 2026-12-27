--
-- An INDEX BY PLS_INTEGER field of a package RECORD, read and sent with its keys (#227's phase 2): of numbers and of
-- RECORDs, in a RECORD returned, sent, IN OUT, nested in another RECORD, and as the element of a TABLE OF.
--

CREATE OR REPLACE PACKAGE FIXTURE_INDEX_BY_FIELDS AS
	TYPE numbers IS TABLE OF NUMBER INDEX BY PLS_INTEGER;
	TYPE rec IS RECORD (id NUMBER, name VARCHAR2(20));
	TYPE recs IS TABLE OF rec INDEX BY PLS_INTEGER;
	TYPE holder IS RECORD (title VARCHAR2(20), qty numbers, stops recs, tags NAME_LIST_T);
	TYPE outer IS RECORD (label VARCHAR2(10), inner holder);
	TYPE holders IS TABLE OF holder;

	FUNCTION holder_of RETURN holder;
	FUNCTION seen(p_value holder) RETURN VARCHAR2;
	FUNCTION echo(p_value holder) RETURN holder;
	PROCEDURE add_hundred(p_value IN OUT holder);
	FUNCTION seen_outer(p_value outer) RETURN VARCHAR2;
	FUNCTION echo_outer(p_value outer) RETURN outer;
	FUNCTION seen_holders(p_value holders) RETURN VARCHAR2;
	FUNCTION echo_holders(p_value holders) RETURN holders;
END FIXTURE_INDEX_BY_FIELDS;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_INDEX_BY_FIELDS AS
	FUNCTION holder_of RETURN holder IS
		l holder;
	BEGIN
		l.title := 't';
		l.qty(42) := 1;
		l.qty(-5) := 9;
		l.qty(7) := NULL;
		l.stops(10).id := 1;
		l.stops(10).name := 'a';
		l.stops(-3).id := 2;
		RETURN l;
	END;

	FUNCTION seen(p_value holder) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000) := NVL(p_value.title, '-') || ' qty ' || p_value.qty.COUNT || ':';
		l_i PLS_INTEGER := p_value.qty.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || ' ' || l_i || '=' || NVL(TO_CHAR(p_value.qty(l_i)), '-');
			l_i := p_value.qty.NEXT(l_i);
		END LOOP;
		l_seen := l_seen || ' stops ' || p_value.stops.COUNT || ':';
		l_i := p_value.stops.FIRST;
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || ' ' || l_i || '=' || NVL(TO_CHAR(p_value.stops(l_i).id), '-') || '/'
				|| NVL(p_value.stops(l_i).name, '-');
			l_i := p_value.stops.NEXT(l_i);
		END LOOP;
		RETURN l_seen;
	END;

	FUNCTION echo(p_value holder) RETURN holder IS BEGIN RETURN p_value; END;

	PROCEDURE add_hundred(p_value IN OUT holder) IS BEGIN p_value.qty(100) := 5; END;

	FUNCTION seen_outer(p_value outer) RETURN VARCHAR2 IS BEGIN RETURN p_value.label || ' ' || seen(p_value.inner); END;

	FUNCTION echo_outer(p_value outer) RETURN outer IS BEGIN RETURN p_value; END;

	FUNCTION seen_holders(p_value holders) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
	BEGIN
		FOR i IN 1 .. p_value.COUNT LOOP
			l_seen := l_seen || '[' || seen(p_value(i)) || ']';
		END LOOP;
		RETURN l_seen;
	END;

	FUNCTION echo_holders(p_value holders) RETURN holders IS BEGIN RETURN p_value; END;
END FIXTURE_INDEX_BY_FIELDS;
/
