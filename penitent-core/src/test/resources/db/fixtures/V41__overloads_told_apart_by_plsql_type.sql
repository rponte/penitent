-- Overloads whose versions differ only in a collection or a composite, which a Java type cannot tell apart (#285):
-- @PlsqlType on the parameter names the version's type.

CREATE TYPE CHOICE_NAMES_T AS VARRAY(10) OF VARCHAR2(60);
/

CREATE TYPE CHOICE_ADDRESS_T AS OBJECT (STREET VARCHAR2(60), NUM NUMBER);
/

CREATE TYPE CHOICE_PLACE_T AS OBJECT (STREET VARCHAR2(60), NUM NUMBER);
/

CREATE OR REPLACE PACKAGE FIXTURE_TYPE_CHOICE AS

	TYPE name_list_t IS TABLE OF VARCHAR2(60);
	TYPE entry_t IS RECORD (STREET VARCHAR2(60), NUM NUMBER);

	-- a package's collection or a SQL VARRAY, as DBMS_OUTPUT.GET_LINES has
	FUNCTION which(p_names name_list_t) RETURN VARCHAR2;
	FUNCTION which(p_names choice_names_t) RETURN VARCHAR2;
	PROCEDURE fill(p_names OUT name_list_t);
	PROCEDURE fill(p_names OUT choice_names_t);
	PROCEDURE grow(p_names IN OUT name_list_t);
	PROCEDURE grow(p_names IN OUT choice_names_t);

	-- two OBJECTs and a RECORD of the same shape
	FUNCTION where_is(p_value choice_address_t) RETURN VARCHAR2;
	FUNCTION where_is(p_value choice_place_t) RETURN VARCHAR2;
	FUNCTION where_is(p_value entry_t) RETURN VARCHAR2;

	-- a collection in the second parameter, with a scalar before it
	FUNCTION second(p_count NUMBER, p_names name_list_t) RETURN VARCHAR2;
	FUNCTION second(p_count NUMBER, p_names choice_names_t) RETURN VARCHAR2;

	-- not overloaded
	FUNCTION only_names(p_names choice_names_t) RETURN NUMBER;

	-- two scalars a Java number fits equally well: @PlsqlType names no scalar
	FUNCTION scalar_tie(p_value NUMBER) RETURN VARCHAR2;
	FUNCTION scalar_tie(p_value BINARY_DOUBLE) RETURN VARCHAR2;

END FIXTURE_TYPE_CHOICE;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_TYPE_CHOICE AS

	-- a NULL collection has no COUNT: it shows as the version alone
	FUNCTION which(p_names name_list_t) RETURN VARCHAR2 IS
	BEGIN RETURN 'TABLE ' || CASE WHEN p_names IS NOT NULL THEN p_names.COUNT END; END;
	FUNCTION which(p_names choice_names_t) RETURN VARCHAR2 IS
	BEGIN RETURN 'VARRAY ' || CASE WHEN p_names IS NOT NULL THEN p_names.COUNT END; END;

	PROCEDURE fill(p_names OUT name_list_t) IS BEGIN p_names := name_list_t('table'); END;
	PROCEDURE fill(p_names OUT choice_names_t) IS BEGIN p_names := choice_names_t('varray'); END;

	PROCEDURE grow(p_names IN OUT name_list_t) IS
	BEGIN p_names.EXTEND; p_names(p_names.LAST) := 'table'; END;
	PROCEDURE grow(p_names IN OUT choice_names_t) IS
	BEGIN p_names.EXTEND; p_names(p_names.LAST) := 'varray'; END;

	FUNCTION where_is(p_value choice_address_t) RETURN VARCHAR2 IS BEGIN RETURN 'ADDRESS ' || p_value.street; END;
	FUNCTION where_is(p_value choice_place_t) RETURN VARCHAR2 IS BEGIN RETURN 'PLACE ' || p_value.street; END;
	FUNCTION where_is(p_value entry_t) RETURN VARCHAR2 IS BEGIN RETURN 'RECORD ' || p_value.street; END;

	FUNCTION second(p_count NUMBER, p_names name_list_t) RETURN VARCHAR2 IS
	BEGIN RETURN 'TABLE ' || p_count; END;
	FUNCTION second(p_count NUMBER, p_names choice_names_t) RETURN VARCHAR2 IS
	BEGIN RETURN 'VARRAY ' || p_count; END;

	FUNCTION only_names(p_names choice_names_t) RETURN NUMBER IS BEGIN RETURN p_names.COUNT; END;

	FUNCTION scalar_tie(p_value NUMBER) RETURN VARCHAR2 IS BEGIN RETURN 'NUMBER'; END;
	FUNCTION scalar_tie(p_value BINARY_DOUBLE) RETURN VARCHAR2 IS BEGIN RETURN 'BINARY_DOUBLE'; END;

END FIXTURE_TYPE_CHOICE;
/
