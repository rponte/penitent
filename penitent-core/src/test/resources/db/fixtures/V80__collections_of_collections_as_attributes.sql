--
-- A collection of collections as an attribute (#612): of an OBJECT, of a package RECORD, of a %ROWTYPE, and one whose
-- innermost elements are OBJECTs. Each routine hands its value back, and says what PL/SQL received.
--

CREATE TYPE ADDRESS_GRID_T AS TABLE OF ADDRESS_LIST_T;
/

CREATE TYPE SITE_MAP_T AS OBJECT
(
	NAME    VARCHAR2(20),
	BLOCKS  ADDRESS_GRID_T
);
/

CREATE TYPE WORD_ROW_T AS VARRAY(10) OF VARCHAR2(20);
/

CREATE TYPE WORD_GRID_T AS VARRAY(10) OF WORD_ROW_T;
/

CREATE TYPE TSTZ_GRID_T AS TABLE OF TSTZ_LIST_T;
/

CREATE TYPE STAMP_SHEET_T AS OBJECT
(
	STAMPS  TSTZ_GRID_T
);
/

CREATE TYPE NUMBER_GRID_T AS TABLE OF NUMBER_VARRAY_T;
/

CREATE TYPE FLAG_SHEET_T AS OBJECT
(
	FLAGS  NUMBER_GRID_T
);
/

CREATE TABLE FIXTURE_WORD_GRID
(
	ID     NUMBER,
	CELLS  WORD_GRID_T
);

CREATE OR REPLACE PACKAGE FIXTURE_NESTED_ATTRS AS

	TYPE names IS TABLE OF VARCHAR2(60);
	TYPE matrix IS TABLE OF names;

	TYPE report IS RECORD
	(
		title  VARCHAR2(20),
		cells  MATRIX_T,
		local  matrix
	);

	FUNCTION echo_grid(p_value GRID_T) RETURN GRID_T;
	FUNCTION grid_seen(p_value GRID_T) RETURN VARCHAR2;
	FUNCTION echo_report(p_value report) RETURN report;
	FUNCTION report_seen(p_value report) RETURN VARCHAR2;
	FUNCTION echo_site_map(p_value SITE_MAP_T) RETURN SITE_MAP_T;
	FUNCTION echo_word_grid(p_value FIXTURE_WORD_GRID%ROWTYPE) RETURN FIXTURE_WORD_GRID%ROWTYPE;
	FUNCTION new_grid RETURN GRID_T;
	FUNCTION echo_stamp_sheet(p_value STAMP_SHEET_T) RETURN STAMP_SHEET_T;
	FUNCTION echo_flag_sheet(p_value FLAG_SHEET_T) RETURN FLAG_SHEET_T;
	FUNCTION flag_sheet_seen(p_value FLAG_SHEET_T) RETURN VARCHAR2;

END FIXTURE_NESTED_ATTRS;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_NESTED_ATTRS AS

	FUNCTION echo_grid(p_value GRID_T) RETURN GRID_T IS BEGIN RETURN p_value; END;

	-- each inner collection as count:elements, NULL as -, the attribute NULL as null
	FUNCTION grid_seen(p_value GRID_T) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
	BEGIN
		IF p_value.cells IS NULL THEN
			RETURN 'null';
		END IF;
		FOR i IN 1 .. p_value.cells.COUNT LOOP
			IF p_value.cells(i) IS NULL THEN
				l_seen := l_seen || '[-]';
			ELSE
				l_seen := l_seen || '[' || p_value.cells(i).COUNT || ':';
				FOR j IN 1 .. p_value.cells(i).COUNT LOOP
					l_seen := l_seen || NVL(p_value.cells(i)(j), '-') || ',';
				END LOOP;
				l_seen := l_seen || ']';
			END IF;
		END LOOP;
		RETURN l_seen;
	END;

	FUNCTION echo_report(p_value report) RETURN report IS BEGIN RETURN p_value; END;

	FUNCTION report_seen(p_value report) RETURN VARCHAR2 IS
	BEGIN
		RETURN p_value.title || '/' || p_value.cells.COUNT || '/' || p_value.cells(1)(1)
			|| '/' || p_value.local.COUNT || '/' || p_value.local(1)(2);
	END;

	FUNCTION echo_site_map(p_value SITE_MAP_T) RETURN SITE_MAP_T IS BEGIN RETURN p_value; END;

	FUNCTION echo_word_grid(p_value FIXTURE_WORD_GRID%ROWTYPE) RETURN FIXTURE_WORD_GRID%ROWTYPE IS
	BEGIN
		RETURN p_value;
	END;

	FUNCTION new_grid RETURN GRID_T IS
	BEGIN
		RETURN GRID_T(MATRIX_T(NAME_LIST_T('a', 'b'), NAME_LIST_T(), NULL));
	END;

	FUNCTION echo_stamp_sheet(p_value STAMP_SHEET_T) RETURN STAMP_SHEET_T IS BEGIN RETURN p_value; END;

	FUNCTION echo_flag_sheet(p_value FLAG_SHEET_T) RETURN FLAG_SHEET_T IS BEGIN RETURN p_value; END;

	FUNCTION flag_sheet_seen(p_value FLAG_SHEET_T) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
	BEGIN
		FOR i IN 1 .. p_value.flags.COUNT LOOP
			FOR j IN 1 .. p_value.flags(i).COUNT LOOP
				l_seen := l_seen || NVL(TO_CHAR(p_value.flags(i)(j)), '-') || ',';
			END LOOP;
			l_seen := l_seen || ';';
		END LOOP;
		RETURN l_seen;
	END;

END FIXTURE_NESTED_ATTRS;
/

--
-- A collection of collections whose innermost elements are composites: an OBJECT, a package RECORD and a %ROWTYPE, as
-- a parameter, a return value and a RECORD's field; and a RECORD with a NOT NULL field.
--

CREATE TABLE FIXTURE_GRID_ROW
(
	ID    NUMBER,
	NAME  VARCHAR2(20)
);

CREATE OR REPLACE PACKAGE FIXTURE_NESTED_RECS AS

	TYPE rec IS RECORD (id NUMBER, name VARCHAR2(20));
	TYPE recs IS TABLE OF rec;
	TYPE rec_grid IS TABLE OF recs;

	TYPE row_list IS TABLE OF FIXTURE_GRID_ROW%ROWTYPE;
	TYPE row_grid IS TABLE OF row_list;

	TYPE holder IS RECORD
	(
		title      VARCHAR2(20),
		recs       rec_grid,
		grid_rows  row_grid,
		addresses  ADDRESS_GRID_T
	);

	TYPE strict IS RECORD (id NUMBER, name VARCHAR2(20) NOT NULL := 'x');
	TYPE stricts IS TABLE OF strict;
	TYPE strict_grid IS TABLE OF stricts;

	FUNCTION echo_recs(p_value recs) RETURN recs;
	FUNCTION echo_rec_grid(p_value rec_grid) RETURN rec_grid;
	FUNCTION rec_grid_seen(p_value rec_grid) RETURN VARCHAR2;
	FUNCTION echo_row_grid(p_value row_grid) RETURN row_grid;
	FUNCTION echo_address_grid(p_value ADDRESS_GRID_T) RETURN ADDRESS_GRID_T;
	FUNCTION echo_holder(p_value holder) RETURN holder;
	FUNCTION count_stricts(p_value strict_grid) RETURN NUMBER;

END FIXTURE_NESTED_RECS;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_NESTED_RECS AS

	FUNCTION echo_recs(p_value recs) RETURN recs IS BEGIN RETURN p_value; END;

	FUNCTION echo_rec_grid(p_value rec_grid) RETURN rec_grid IS BEGIN RETURN p_value; END;

	-- each inner collection as id:name pairs, NULL as -
	FUNCTION rec_grid_seen(p_value rec_grid) RETURN VARCHAR2 IS
		l_seen VARCHAR2(4000);
	BEGIN
		FOR i IN 1 .. p_value.COUNT LOOP
			IF p_value(i) IS NULL THEN
				l_seen := l_seen || '[-]';
			ELSE
				l_seen := l_seen || '[';
				FOR j IN 1 .. p_value(i).COUNT LOOP
					l_seen := l_seen || NVL(TO_CHAR(p_value(i)(j).id), '-') || ':' || NVL(p_value(i)(j).name, '-') || ',';
				END LOOP;
				l_seen := l_seen || ']';
			END IF;
		END LOOP;
		RETURN l_seen;
	END;

	FUNCTION echo_row_grid(p_value row_grid) RETURN row_grid IS BEGIN RETURN p_value; END;

	FUNCTION echo_address_grid(p_value ADDRESS_GRID_T) RETURN ADDRESS_GRID_T IS BEGIN RETURN p_value; END;

	FUNCTION echo_holder(p_value holder) RETURN holder IS BEGIN RETURN p_value; END;

	FUNCTION count_stricts(p_value strict_grid) RETURN NUMBER IS BEGIN RETURN p_value.COUNT; END;

END FIXTURE_NESTED_RECS;
/
