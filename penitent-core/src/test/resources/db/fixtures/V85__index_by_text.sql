--
-- An INDEX BY VARCHAR2 of each scalar family, sent and read with its keys through an anonymous block (#227, phase 3a):
-- a parameter, a return value, an OUT and an IN OUT; keys in Oracle's order, sparse, at the declared length, a NULL
-- value, an empty one. And what phase 3a still refuses: an INDEX BY VARCHAR2 of a RECORD, an OBJECT, a %ROWTYPE and a
-- collection, and one read or sent as a List.
--

CREATE TABLE FIXTURE_INDEX_BY_TEXT_ROWS (ID NUMBER, NAME VARCHAR2(10));

CREATE OR REPLACE PACKAGE FIXTURE_INDEX_BY_TEXT AS
	TYPE numbers IS TABLE OF NUMBER INDEX BY VARCHAR2(10);
	TYPE integers IS TABLE OF PLS_INTEGER INDEX BY VARCHAR2(10);
	TYPE texts IS TABLE OF VARCHAR2(40) INDEX BY VARCHAR2(10);
	TYPE big_texts IS TABLE OF VARCHAR2(32767) INDEX BY VARCHAR2(10);
	TYPE chars IS TABLE OF CHAR(3) INDEX BY VARCHAR2(10);
	TYPE national_texts IS TABLE OF NVARCHAR2(20) INDEX BY VARCHAR2(10);
	TYPE raws IS TABLE OF RAW(20) INDEX BY VARCHAR2(10);
	TYPE dates IS TABLE OF DATE INDEX BY VARCHAR2(10);
	TYPE stamps IS TABLE OF TIMESTAMP(9) INDEX BY VARCHAR2(10);
	TYPE zoned IS TABLE OF TIMESTAMP(9) WITH TIME ZONE INDEX BY VARCHAR2(10);
	TYPE instants IS TABLE OF TIMESTAMP WITH LOCAL TIME ZONE INDEX BY VARCHAR2(10);
	TYPE day_spans IS TABLE OF INTERVAL DAY(9) TO SECOND(9) INDEX BY VARCHAR2(10);
	TYPE month_spans IS TABLE OF INTERVAL YEAR(9) TO MONTH INDEX BY VARCHAR2(10);
	TYPE clobs IS TABLE OF CLOB INDEX BY VARCHAR2(10);
	TYPE blobs IS TABLE OF BLOB INDEX BY VARCHAR2(10);
	TYPE doubles IS TABLE OF BINARY_DOUBLE INDEX BY VARCHAR2(10);
	TYPE floats IS TABLE OF BINARY_FLOAT INDEX BY VARCHAR2(10);
	TYPE flags IS TABLE OF BOOLEAN INDEX BY VARCHAR2(10);
	FUNCTION echo_numbers(p_value numbers) RETURN numbers;
	FUNCTION seen_numbers(p_value numbers) RETURN VARCHAR2;
	FUNCTION echo_integers(p_value integers) RETURN integers;
	FUNCTION seen_integers(p_value integers) RETURN VARCHAR2;
	FUNCTION echo_texts(p_value texts) RETURN texts;
	FUNCTION seen_texts(p_value texts) RETURN VARCHAR2;
	FUNCTION echo_big_texts(p_value big_texts) RETURN big_texts;
	FUNCTION seen_big_texts(p_value big_texts) RETURN VARCHAR2;
	FUNCTION echo_chars(p_value chars) RETURN chars;
	FUNCTION seen_chars(p_value chars) RETURN VARCHAR2;
	FUNCTION echo_national_texts(p_value national_texts) RETURN national_texts;
	FUNCTION seen_national_texts(p_value national_texts) RETURN VARCHAR2;
	FUNCTION echo_raws(p_value raws) RETURN raws;
	FUNCTION seen_raws(p_value raws) RETURN VARCHAR2;
	FUNCTION echo_dates(p_value dates) RETURN dates;
	FUNCTION seen_dates(p_value dates) RETURN VARCHAR2;
	FUNCTION echo_stamps(p_value stamps) RETURN stamps;
	FUNCTION seen_stamps(p_value stamps) RETURN VARCHAR2;
	FUNCTION echo_zoned(p_value zoned) RETURN zoned;
	FUNCTION seen_zoned(p_value zoned) RETURN VARCHAR2;
	FUNCTION echo_instants(p_value instants) RETURN instants;
	FUNCTION seen_instants(p_value instants) RETURN VARCHAR2;
	FUNCTION echo_day_spans(p_value day_spans) RETURN day_spans;
	FUNCTION seen_day_spans(p_value day_spans) RETURN VARCHAR2;
	FUNCTION echo_month_spans(p_value month_spans) RETURN month_spans;
	FUNCTION seen_month_spans(p_value month_spans) RETURN VARCHAR2;
	FUNCTION echo_clobs(p_value clobs) RETURN clobs;
	FUNCTION seen_clobs(p_value clobs) RETURN VARCHAR2;
	FUNCTION echo_blobs(p_value blobs) RETURN blobs;
	FUNCTION seen_blobs(p_value blobs) RETURN VARCHAR2;
	FUNCTION echo_doubles(p_value doubles) RETURN doubles;
	FUNCTION seen_doubles(p_value doubles) RETURN VARCHAR2;
	FUNCTION echo_floats(p_value floats) RETURN floats;
	FUNCTION seen_floats(p_value floats) RETURN VARCHAR2;
	FUNCTION echo_flags(p_value flags) RETURN flags;
	FUNCTION seen_flags(p_value flags) RETURN VARCHAR2;
	TYPE rec IS RECORD (id NUMBER, name VARCHAR2(10));
	TYPE recs IS TABLE OF rec INDEX BY VARCHAR2(10);
	TYPE objects IS TABLE OF ATTR_CLOB_T INDEX BY VARCHAR2(10);
	TYPE row_types IS TABLE OF FIXTURE_INDEX_BY_TEXT_ROWS%ROWTYPE INDEX BY VARCHAR2(10);
	TYPE number_list IS TABLE OF NUMBER;
	TYPE lists IS TABLE OF number_list INDEX BY VARCHAR2(10);
	TYPE national_clobs IS TABLE OF NCLOB INDEX BY VARCHAR2(10);
	TYPE long_raws IS TABLE OF RAW(16384) INDEX BY VARCHAR2(10);
	TYPE long_national_texts IS TABLE OF NVARCHAR2(5462) INDEX BY VARCHAR2(10);
	TYPE widest_raws IS TABLE OF RAW(16383) INDEX BY VARCHAR2(10);

	FUNCTION letters RETURN numbers;
	PROCEDURE numbers_out(p_value OUT numbers);
	PROCEDURE add_one(p_value IN OUT numbers);
	FUNCTION seen_two(p_first numbers, p_flag BOOLEAN, p_second texts) RETURN VARCHAR2;
	FUNCTION recs_of RETURN recs;
	FUNCTION seen_recs(p_value recs) RETURN NUMBER;
	FUNCTION objects_of RETURN objects;
	FUNCTION row_types_of RETURN row_types;
	FUNCTION lists_of RETURN lists;
	FUNCTION national_clobs_of RETURN national_clobs;
	FUNCTION long_raws_of RETURN long_raws;
	FUNCTION long_national_texts_of RETURN long_national_texts;
	FUNCTION echo_widest_raws(p_value widest_raws) RETURN widest_raws;
	FUNCTION clobs_made RETURN clobs;
END FIXTURE_INDEX_BY_TEXT;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_INDEX_BY_TEXT AS
	FUNCTION echo_numbers(p_value numbers) RETURN numbers IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION seen_numbers(p_value numbers) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i VARCHAR2(10) := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN '-' ELSE TO_CHAR(p_value(l_i)) END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_integers(p_value integers) RETURN integers IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION seen_integers(p_value integers) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i VARCHAR2(10) := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN '-' ELSE TO_CHAR(p_value(l_i)) END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_texts(p_value texts) RETURN texts IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION seen_texts(p_value texts) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i VARCHAR2(10) := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN '-' ELSE p_value(l_i) || '#' || LENGTH(p_value(l_i)) END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_big_texts(p_value big_texts) RETURN big_texts IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION seen_big_texts(p_value big_texts) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i VARCHAR2(10) := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN '-' ELSE TO_CHAR(LENGTH(p_value(l_i))) END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_chars(p_value chars) RETURN chars IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION seen_chars(p_value chars) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i VARCHAR2(10) := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN '-' ELSE '[' || p_value(l_i) || ']' END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_national_texts(p_value national_texts) RETURN national_texts IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION seen_national_texts(p_value national_texts) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i VARCHAR2(10) := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN '-' ELSE ASCIISTR(p_value(l_i)) END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_raws(p_value raws) RETURN raws IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION seen_raws(p_value raws) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i VARCHAR2(10) := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN '-' ELSE RAWTOHEX(p_value(l_i)) END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_dates(p_value dates) RETURN dates IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION seen_dates(p_value dates) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i VARCHAR2(10) := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN '-' ELSE TO_CHAR(p_value(l_i), 'YYYY-MM-DD HH24:MI:SS') END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_stamps(p_value stamps) RETURN stamps IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION seen_stamps(p_value stamps) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i VARCHAR2(10) := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN '-' ELSE TO_CHAR(p_value(l_i), 'YYYY-MM-DD HH24:MI:SS.FF9') END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_zoned(p_value zoned) RETURN zoned IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION seen_zoned(p_value zoned) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i VARCHAR2(10) := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN '-' ELSE TO_CHAR(p_value(l_i), 'YYYY-MM-DD HH24:MI:SS.FF3 TZR') END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_instants(p_value instants) RETURN instants IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION seen_instants(p_value instants) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i VARCHAR2(10) := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN '-' ELSE TO_CHAR(SYS_EXTRACT_UTC(CAST(p_value(l_i) AS TIMESTAMP WITH TIME ZONE)), 'YYYY-MM-DD HH24:MI:SS') END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_day_spans(p_value day_spans) RETURN day_spans IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION seen_day_spans(p_value day_spans) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i VARCHAR2(10) := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN '-' ELSE TO_CHAR(p_value(l_i)) END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_month_spans(p_value month_spans) RETURN month_spans IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION seen_month_spans(p_value month_spans) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i VARCHAR2(10) := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN '-' ELSE TO_CHAR(p_value(l_i)) END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_clobs(p_value clobs) RETURN clobs IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION seen_clobs(p_value clobs) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i VARCHAR2(10) := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN '-' ELSE TO_CHAR(DBMS_LOB.GETLENGTH(p_value(l_i))) END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_blobs(p_value blobs) RETURN blobs IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION seen_blobs(p_value blobs) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i VARCHAR2(10) := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN '-' ELSE RAWTOHEX(DBMS_LOB.SUBSTR(p_value(l_i), 10, 1)) END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_doubles(p_value doubles) RETURN doubles IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION seen_doubles(p_value doubles) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i VARCHAR2(10) := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN '-' ELSE TO_CHAR(p_value(l_i)) END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_floats(p_value floats) RETURN floats IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION seen_floats(p_value floats) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i VARCHAR2(10) := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN '-' ELSE TO_CHAR(p_value(l_i)) END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION echo_flags(p_value flags) RETURN flags IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION seen_flags(p_value flags) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
		l_i VARCHAR2(10) := p_value.FIRST;
	BEGIN
		WHILE l_i IS NOT NULL LOOP
			l_seen := l_seen || l_i || '=' || CASE WHEN p_value(l_i) IS NULL THEN '-' ELSE CASE WHEN p_value(l_i) THEN 'TRUE' ELSE 'FALSE' END END || ' ';
			l_i := p_value.NEXT(l_i);
		END LOOP;
		RETURN p_value.COUNT || ': ' || l_seen;
	END;

	FUNCTION letters RETURN numbers IS
		l numbers;
	BEGIN
		l('b') := 2;
		l('A') := 1;
		l('a') := 3;
		l('0123456789') := NULL;
		RETURN l;
	END;

	PROCEDURE numbers_out(p_value OUT numbers) IS
	BEGIN
		p_value := letters;
	END;

	PROCEDURE add_one(p_value IN OUT numbers) IS
	BEGIN
		p_value('new') := p_value.COUNT;
	END;

	FUNCTION seen_two(p_first numbers, p_flag BOOLEAN, p_second texts) RETURN VARCHAR2 IS
	BEGIN
		RETURN seen_numbers(p_first) || '| ' || CASE WHEN p_flag THEN 'TRUE' ELSE 'FALSE' END || ' | '
				|| seen_texts(p_second);
	END;

	FUNCTION recs_of RETURN recs IS
		l recs;
	BEGIN
		l('a').id := 1;
		RETURN l;
	END;

	FUNCTION seen_recs(p_value recs) RETURN NUMBER IS
	BEGIN
		RETURN p_value.COUNT;
	END;

	FUNCTION objects_of RETURN objects IS
		l objects;
	BEGIN
		RETURN l;
	END;

	FUNCTION row_types_of RETURN row_types IS
		l row_types;
	BEGIN
		RETURN l;
	END;

	FUNCTION lists_of RETURN lists IS
		l lists;
	BEGIN
		RETURN l;
	END;

	FUNCTION national_clobs_of RETURN national_clobs IS
		l national_clobs;
	BEGIN
		RETURN l;
	END;

	FUNCTION long_raws_of RETURN long_raws IS
		l long_raws;
	BEGIN
		RETURN l;
	END;

	FUNCTION long_national_texts_of RETURN long_national_texts IS
		l long_national_texts;
	BEGIN
		RETURN l;
	END;

	FUNCTION echo_widest_raws(p_value widest_raws) RETURN widest_raws IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION clobs_made RETURN clobs IS
		l clobs;
	BEGIN
		l('b') := TO_CLOB(RPAD('x', 32000, 'x')) || TO_CLOB(RPAD('y', 8000, 'y'));
		l('A') := NULL;
		RETURN l;
	END;
END FIXTURE_INDEX_BY_TEXT;
/

-- Oracle's JSON type, from 21c on, which phase 3a leaves out: on an older database it is not created, and its test
-- skips itself. And an INDEX BY VARCHAR2 sent beside a JSON OUT and IN OUT: its block checks the keys before the call,
-- a branch, which on 21c failed with ORA-00600 before a call with a JSON OUT bind (#315)
BEGIN
	IF DBMS_DB_VERSION.VERSION >= 21 THEN
		EXECUTE IMMEDIATE q'[
			CREATE PACKAGE FIXTURE_INDEX_BY_TEXT_JSON AS
				TYPE docs IS TABLE OF JSON INDEX BY VARCHAR2(10);
				TYPE numbers IS TABLE OF NUMBER INDEX BY VARCHAR2(10);
				FUNCTION docs_of RETURN docs;
				PROCEDURE doc_of(p_value numbers, p_doc OUT JSON);
				PROCEDURE wrap(p_value numbers, p_doc IN OUT JSON);
				FUNCTION counted(p_value numbers) RETURN JSON;
			END FIXTURE_INDEX_BY_TEXT_JSON;]';
		EXECUTE IMMEDIATE q'[
			CREATE PACKAGE BODY FIXTURE_INDEX_BY_TEXT_JSON AS
				FUNCTION docs_of RETURN docs IS
					l docs;
				BEGIN
					RETURN l;
				END;

				PROCEDURE doc_of(p_value numbers, p_doc OUT JSON) IS
				BEGIN
					p_doc := JSON('{"count":' || p_value.COUNT || ',"first":"' || p_value.FIRST || '"}');
				END;

				PROCEDURE wrap(p_value numbers, p_doc IN OUT JSON) IS
				BEGIN
					p_doc := JSON('{"count":' || p_value.COUNT || ',"was":' || JSON_SERIALIZE(p_doc) || '}');
				END;

				FUNCTION counted(p_value numbers) RETURN JSON IS
				BEGIN
					RETURN JSON('{"count":' || p_value.COUNT || '}');
				END;
			END FIXTURE_INDEX_BY_TEXT_JSON;]';
	END IF;
END;
/
