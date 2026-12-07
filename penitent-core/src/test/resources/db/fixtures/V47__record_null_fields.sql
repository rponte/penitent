--
-- A RECORD field sent NULL from Java (#368). PL/SQL has no NULL record: assigning NULL to one sets each of its fields
-- to NULL, recursively, and IS NULL on one does not compile. Each routine writes into such a field field by field, or
-- hands it back, so that a test sees whether the write comes back; the OBJECT and collection fields are controls,
-- which can be NULL in PL/SQL.
--

CREATE OR REPLACE PACKAGE FIXTURE_RECORD_NULLS AS
	TYPE quote_t IS RECORD (uf VARCHAR2(2), value NUMBER);
	TYPE leg_t IS RECORD (origin VARCHAR2(2), quote quote_t);
	TYPE trip_t IS RECORD (name VARCHAR2(10), leg leg_t);
	TYPE leg_list IS TABLE OF leg_t;
	TYPE defaulted_t IS RECORD (uf VARCHAR2(2) := 'XX', value NUMBER);
	TYPE with_default_t IS RECORD (origin VARCHAR2(2), quote defaulted_t);
	TYPE strict_t IS RECORD (uf VARCHAR2(2) NOT NULL := 'XX', value NUMBER);
	TYPE with_strict_t IS RECORD (origin VARCHAR2(2), quote strict_t);
	TYPE with_object_t IS RECORD (origin VARCHAR2(2), address ADDRESS_T);
	TYPE with_list_t IS RECORD (origin VARCHAR2(2), names NAME_LIST_T);
	TYPE holder_t IS RECORD (item FIXTURE_ITEM%ROWTYPE, note VARCHAR2(30));

	FUNCTION echo_leg(p_value leg_t) RETURN leg_t;
	FUNCTION fill_leg(p_value leg_t) RETURN leg_t;
	FUNCTION filled_quote(p_value leg_t) RETURN quote_t;
	FUNCTION seen(p_value leg_t) RETURN VARCHAR2;
	PROCEDURE fill_in_out(p_value IN OUT leg_t);
	PROCEDURE fill_out(p_value OUT leg_t);
	FUNCTION fill_top(p_value quote_t) RETURN quote_t;
	FUNCTION echo_trip(p_value trip_t) RETURN trip_t;
	FUNCTION fill_trip(p_value trip_t) RETURN trip_t;
	FUNCTION fill_legs(p_value leg_list) RETURN leg_list;
	FUNCTION fill_defaulted(p_value with_default_t) RETURN with_default_t;
	FUNCTION fill_strict(p_value with_strict_t) RETURN with_strict_t;
	FUNCTION fill_strict_top(p_value strict_t) RETURN strict_t;
	FUNCTION echo_with_object(p_value with_object_t) RETURN with_object_t;
	FUNCTION write_into_object(p_value with_object_t) RETURN VARCHAR2;
	FUNCTION echo_with_list(p_value with_list_t) RETURN with_list_t;
	FUNCTION fill_holder(p_value holder_t) RETURN holder_t;
END FIXTURE_RECORD_NULLS;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_RECORD_NULLS AS
	FUNCTION echo_leg(p_value leg_t) RETURN leg_t IS BEGIN RETURN p_value; END;

	FUNCTION fill_leg(p_value leg_t) RETURN leg_t IS
		l leg_t := p_value;
	BEGIN
		l.quote.uf := 'SP';
		RETURN l;
	END;

	FUNCTION filled_quote(p_value leg_t) RETURN quote_t IS
		l leg_t := p_value;
	BEGIN
		l.quote.uf := 'SP';
		RETURN l.quote;
	END;

	-- what PL/SQL reads in the field, with what it wrote into it
	FUNCTION seen(p_value leg_t) RETURN VARCHAR2 IS
		l leg_t := p_value;
		l_before VARCHAR2(40) := 'uf=' || NVL(l.quote.uf, '-') || ' value=' || NVL(TO_CHAR(l.quote.value), '-');
	BEGIN
		l.quote.uf := 'SP';
		RETURN l_before || ', then uf=' || l.quote.uf;
	END;

	PROCEDURE fill_in_out(p_value IN OUT leg_t) IS
	BEGIN
		p_value.quote.uf := 'SP';
	END;

	PROCEDURE fill_out(p_value OUT leg_t) IS
	BEGIN
		p_value.origin := 'RJ';
		p_value.quote.uf := 'SP';
	END;

	FUNCTION fill_top(p_value quote_t) RETURN quote_t IS
		l quote_t := p_value;
	BEGIN
		l.uf := 'SP';
		RETURN l;
	END;

	FUNCTION echo_trip(p_value trip_t) RETURN trip_t IS BEGIN RETURN p_value; END;

	FUNCTION fill_trip(p_value trip_t) RETURN trip_t IS
		l trip_t := p_value;
	BEGIN
		l.leg.origin := 'RJ';
		l.leg.quote.uf := 'SP';
		RETURN l;
	END;

	FUNCTION fill_legs(p_value leg_list) RETURN leg_list IS
		l leg_list := p_value;
	BEGIN
		FOR i IN 1 .. l.COUNT LOOP
			l(i).quote.uf := 'SP';
		END LOOP;
		RETURN l;
	END;

	FUNCTION fill_defaulted(p_value with_default_t) RETURN with_default_t IS
		l with_default_t := p_value;
	BEGIN
		l.quote.value := 1;
		RETURN l;
	END;

	-- a NOT NULL field, whose type must give it a default
	FUNCTION fill_strict(p_value with_strict_t) RETURN with_strict_t IS
		l with_strict_t := p_value;
	BEGIN
		l.quote.value := 1;
		RETURN l;
	END;

	FUNCTION fill_strict_top(p_value strict_t) RETURN strict_t IS
		l strict_t := p_value;
	BEGIN
		l.value := 1;
		RETURN l;
	END;

	FUNCTION echo_with_object(p_value with_object_t) RETURN with_object_t IS BEGIN RETURN p_value; END;

	-- an OBJECT field can be NULL in PL/SQL, and writing into one raises ORA-06530
	FUNCTION write_into_object(p_value with_object_t) RETURN VARCHAR2 IS
		l with_object_t := p_value;
	BEGIN
		l.address.street := 'Main';
		RETURN 'written';
	EXCEPTION
		WHEN ACCESS_INTO_NULL THEN
			RETURN 'ORA-06530';
	END;

	FUNCTION echo_with_list(p_value with_list_t) RETURN with_list_t IS BEGIN RETURN p_value; END;

	FUNCTION fill_holder(p_value holder_t) RETURN holder_t IS
		l holder_t := p_value;
	BEGIN
		l.item.DESCRIPTION := 'filled';
		RETURN l;
	END;
END FIXTURE_RECORD_NULLS;
/
