--
-- RECORDs with fields of STANDARD's constrained integer subtypes (#478): NATURAL, NATURALN, POSITIVE, POSITIVEN and
-- SIGNTYPE, beside a package's subtype of one and a RANGE subtype of PLS_INTEGER, which the database does not describe
-- to the driver, ORA-17060. One record of a single field for each subtype, a record of all of them, a collection of it
-- and a record holding it; and a record of the integer types of PL/SQL it does describe. MADE and FILL log each call,
-- in a transaction of their own, so that a test sees that a refused call never ran. RecordConstrainedSubtypeTest sends,
-- reads and returns each.
--

CREATE TABLE fixture_rec_subtypes_calls (routine VARCHAR2(30));

CREATE OR REPLACE PACKAGE FIXTURE_REC_SUBTYPES AS

	SUBTYPE my_nat_t IS NATURAL;

	SUBTYPE small_t IS PLS_INTEGER RANGE 1 .. 10;

	TYPE nat_t IS RECORD (a NATURAL);

	TYPE natn_t IS RECORD (a NATURALN := 0);

	TYPE pos_t IS RECORD (a POSITIVE);

	TYPE posn_t IS RECORD (a POSITIVEN := 1);

	TYPE sign_t IS RECORD (a SIGNTYPE);

	TYPE my_nat_rec_t IS RECORD (a my_nat_t);

	TYPE small_rec_t IS RECORD (a small_t);

	TYPE all_t IS RECORD (
		nat   NATURAL,
		natn  NATURALN := 0,
		pos   POSITIVE,
		posn  POSITIVEN := 1,
		sign  SIGNTYPE,
		name  VARCHAR2(10)
	);

	TYPE all_list_t IS TABLE OF all_t;

	SUBTYPE plain_sub_t IS PLS_INTEGER;

	TYPE plain_t IS RECORD (
		bin     BINARY_INTEGER,
		pls     PLS_INTEGER,
		simple  SIMPLE_INTEGER := 0,
		pls_nn  PLS_INTEGER NOT NULL := 0,
		sub     plain_sub_t
	);

	TYPE outer_t IS RECORD (
		label VARCHAR2(10),
		inner all_t
	);

	FUNCTION of_nat(p nat_t) RETURN VARCHAR2;

	FUNCTION of_natn(p natn_t) RETURN VARCHAR2;

	FUNCTION of_pos(p pos_t) RETURN VARCHAR2;

	FUNCTION of_posn(p posn_t) RETURN VARCHAR2;

	FUNCTION of_sign(p sign_t) RETURN VARCHAR2;

	FUNCTION of_my_nat(p my_nat_rec_t) RETURN VARCHAR2;

	FUNCTION of_small(p small_rec_t) RETURN VARCHAR2;

	FUNCTION seen(p all_t) RETURN VARCHAR2;

	FUNCTION echo(p all_t) RETURN all_t;

	FUNCTION made(p_base NUMBER) RETURN all_t;

	PROCEDURE fill(p_base NUMBER, p OUT all_t);

	PROCEDURE add_one(p IN OUT all_t);

	FUNCTION count_of(p all_list_t) RETURN NUMBER;

	FUNCTION seen_outer(p outer_t) RETURN VARCHAR2;

	FUNCTION plain_echo(p plain_t) RETURN plain_t;

	FUNCTION calls RETURN NUMBER;

END FIXTURE_REC_SUBTYPES;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_REC_SUBTYPES AS

	FUNCTION shown(p_value NUMBER) RETURN VARCHAR2 IS
	BEGIN
		RETURN NVL(TO_CHAR(p_value), '-');
	END;

	FUNCTION of_nat(p nat_t) RETURN VARCHAR2 IS
	BEGIN
		RETURN shown(p.a);
	END;

	FUNCTION of_natn(p natn_t) RETURN VARCHAR2 IS
	BEGIN
		RETURN shown(p.a);
	END;

	FUNCTION of_pos(p pos_t) RETURN VARCHAR2 IS
	BEGIN
		RETURN shown(p.a);
	END;

	FUNCTION of_posn(p posn_t) RETURN VARCHAR2 IS
	BEGIN
		RETURN shown(p.a);
	END;

	FUNCTION of_sign(p sign_t) RETURN VARCHAR2 IS
	BEGIN
		RETURN shown(p.a);
	END;

	FUNCTION of_my_nat(p my_nat_rec_t) RETURN VARCHAR2 IS
	BEGIN
		RETURN shown(p.a);
	END;

	FUNCTION of_small(p small_rec_t) RETURN VARCHAR2 IS
	BEGIN
		RETURN shown(p.a);
	END;

	FUNCTION seen(p all_t) RETURN VARCHAR2 IS
	BEGIN
		RETURN shown(p.nat) || '/' || shown(p.natn) || '/' || shown(p.pos) || '/' || shown(p.posn) || '/'
				|| shown(p.sign) || '/' || NVL(p.name, '-');
	END;

	FUNCTION echo(p all_t) RETURN all_t IS
	BEGIN
		RETURN p;
	END;

	PROCEDURE logged(p_routine VARCHAR2) IS
		PRAGMA AUTONOMOUS_TRANSACTION;
	BEGIN
		INSERT INTO fixture_rec_subtypes_calls VALUES (p_routine);
		COMMIT;
	END;

	FUNCTION made(p_base NUMBER) RETURN all_t IS
		r all_t;
	BEGIN
		logged('MADE');
		r.nat := p_base;
		r.natn := p_base + 1;
		r.pos := p_base + 2;
		r.posn := p_base + 3;
		r.sign := SIGN(p_base - 1);
		r.name := 'made';
		RETURN r;
	END;

	PROCEDURE fill(p_base NUMBER, p OUT all_t) IS
	BEGIN
		logged('FILL');
		p := made(p_base);
	END;

	PROCEDURE add_one(p IN OUT all_t) IS
	BEGIN
		p.nat := p.nat + 1;
		p.natn := p.natn + 1;
		p.pos := p.pos + 1;
		p.posn := p.posn + 1;
		p.sign := -p.sign;
	END;

	FUNCTION count_of(p all_list_t) RETURN NUMBER IS
	BEGIN
		RETURN p.COUNT;
	END;

	FUNCTION seen_outer(p outer_t) RETURN VARCHAR2 IS
	BEGIN
		RETURN NVL(p.label, '-') || ':' || seen(p.inner);
	END;

	FUNCTION plain_echo(p plain_t) RETURN plain_t IS
	BEGIN
		RETURN p;
	END;

	FUNCTION calls RETURN NUMBER IS
		n NUMBER;
	BEGIN
		SELECT COUNT(*) INTO n FROM fixture_rec_subtypes_calls;
		RETURN n;
	END;

END FIXTURE_REC_SUBTYPES;
/
