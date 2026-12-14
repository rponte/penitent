--
-- RECORDs with NOT NULL fields (#436), in every form PL/SQL has one: written NOT NULL, a NOT NULL subtype of STANDARD,
-- SIMPLE_INTEGER (not NATURALN nor POSITIVEN: a RECORD of NATURAL, POSITIVE or SIGNTYPE fails ORA-17060 in the driver),
-- a SUBTYPE ... NOT NULL of the package, and anchored to a NOT NULL variable; beside the fields that only look like one
-- to the compiler, an INDEX BY, or hold one, a nested RECORD; a record of more NOT NULL fields than a block reports
-- errors of, names in quotes, and a %ROWTYPE, whose fields do not inherit the columns' NOT NULL. NotNullFieldTest
-- sends each.
--

CREATE TABLE fixture_nn_row (
	a NUMBER NOT NULL,
	b VARCHAR2(10)
);

CREATE OR REPLACE PACKAGE FIXTURE_NOT_NULL AS

	SUBTYPE nn_t IS NUMBER NOT NULL;

	g_anchor NUMBER NOT NULL := 3;

	TYPE kinds_t IS RECORD (
		written   NUMBER NOT NULL := 7,
		free      VARCHAR2(10),
		simple    SIMPLE_INTEGER := 0,
		subtyped  nn_t := 5,
		anchored  g_anchor%TYPE := 3,
		text      VARCHAR2(10) NOT NULL := 'x',
		day       DATE NOT NULL := DATE '2000-01-01'
	);

	TYPE kinds_list_t IS TABLE OF kinds_t;

	TYPE inner_t IS RECORD (
		x NUMBER NOT NULL := 1,
		y VARCHAR2(10)
	);

	TYPE outer_t IS RECORD (
		name  VARCHAR2(10),
		inner inner_t
	);

	TYPE ib_t IS TABLE OF NUMBER INDEX BY PLS_INTEGER;

	TYPE with_ib_t IS RECORD (
		k NUMBER,
		l ib_t
	);

	-- 14 NOT NULL fields between free ones: more than the 10 a block reports
	TYPE wide_t IS RECORD (
		f01 NUMBER NOT NULL := 1, f02 NUMBER NOT NULL := 1, f03 NUMBER, f04 NUMBER NOT NULL := 1,
		f05 NUMBER NOT NULL := 1, f06 NUMBER NOT NULL := 1, f07 NUMBER NOT NULL := 1, f08 NUMBER NOT NULL := 1,
		f09 NUMBER NOT NULL := 1, f10 NUMBER NOT NULL := 1, f11 NUMBER NOT NULL := 1, f12 NUMBER,
		f13 NUMBER NOT NULL := 1, f14 NUMBER NOT NULL := 1, f15 NUMBER NOT NULL := 1, f16 NUMBER
	);

	TYPE "MixedRec" IS RECORD (
		"camelNn"    NUMBER NOT NULL := 1,
		"free field" VARCHAR2(10)
	);

	FUNCTION seen(p kinds_t) RETURN VARCHAR2;

	FUNCTION echo(p kinds_t) RETURN kinds_t;

	PROCEDURE add_one(p IN OUT kinds_t);

	FUNCTION count_of(p kinds_list_t) RETURN NUMBER;

	FUNCTION seen_outer(p outer_t) RETURN VARCHAR2;

	FUNCTION k_of(p with_ib_t) RETURN NUMBER;

	FUNCTION sum_of(p wide_t) RETURN NUMBER;

	FUNCTION camel_of(p "MixedRec") RETURN NUMBER;

	FUNCTION seen_row(p fixture_nn_row%ROWTYPE) RETURN VARCHAR2;

END FIXTURE_NOT_NULL;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_NOT_NULL AS

	FUNCTION seen(p kinds_t) RETURN VARCHAR2 IS
	BEGIN
		RETURN p.written || '/' || NVL(p.free, '-') || '/' || p.text;
	END;

	FUNCTION echo(p kinds_t) RETURN kinds_t IS
	BEGIN
		RETURN p;
	END;

	PROCEDURE add_one(p IN OUT kinds_t) IS
	BEGIN
		p.written := p.written + 1;
	END;

	FUNCTION count_of(p kinds_list_t) RETURN NUMBER IS
	BEGIN
		RETURN p.COUNT;
	END;

	FUNCTION seen_outer(p outer_t) RETURN VARCHAR2 IS
	BEGIN
		RETURN NVL(p.name, '-') || '/' || p.inner.x;
	END;

	FUNCTION k_of(p with_ib_t) RETURN NUMBER IS
	BEGIN
		RETURN p.k;
	END;

	FUNCTION sum_of(p wide_t) RETURN NUMBER IS
	BEGIN
		RETURN p.f01 + p.f02 + p.f04 + p.f05 + p.f06 + p.f07 + p.f08 + p.f09 + p.f10 + p.f11 + p.f13 + p.f14 + p.f15;
	END;

	FUNCTION camel_of(p "MixedRec") RETURN NUMBER IS
	BEGIN
		RETURN p."camelNn";
	END;

	FUNCTION seen_row(p fixture_nn_row%ROWTYPE) RETURN VARCHAR2 IS
	BEGIN
		RETURN CASE WHEN p.a IS NULL THEN 'null' ELSE TO_CHAR(p.a) END || '/' || NVL(p.b, '-');
	END;

END FIXTURE_NOT_NULL;
/
