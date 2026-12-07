--
-- A package RECORD with a field of a %ROWTYPE (#349): of a table, of a table with a virtual and an invisible column,
-- of a table with an object type and collections as columns, of another schema's table, of a view and of a cursor;
-- in and back, as an OUT and an IN OUT, in a collection, and in another RECORD.
--

CREATE OR REPLACE PACKAGE FIXTURE_ROWTYPE_FIELDS AS
	CURSOR item_ids IS SELECT ID, DESCRIPTION FROM FIXTURE_ITEM;

	TYPE holder_t IS RECORD (item FIXTURE_ITEM%ROWTYPE, note VARCHAR2(30));
	TYPE holder_list IS TABLE OF holder_t;
	TYPE outer_t IS RECORD (holder holder_t, tag VARCHAR2(10));
	TYPE parcel_holder_t IS RECORD (parcel FIXTURE_PARCEL%ROWTYPE, note VARCHAR2(30));
	TYPE bundle_holder_t IS RECORD (bundle FIXTURE_BUNDLE%ROWTYPE, note VARCHAR2(30));
	TYPE owner_holder_t IS RECORD (item penitent_it_core_owner.OWNER_ITEM%ROWTYPE, note VARCHAR2(30));
	TYPE view_holder_t IS RECORD (item OWNER_ITEM_V%ROWTYPE, note VARCHAR2(30));
	TYPE cursor_holder_t IS RECORD (item item_ids%ROWTYPE, note VARCHAR2(30));

	FUNCTION echo_holder(p_value holder_t) RETURN holder_t;
	FUNCTION description_of(p_value holder_t) RETURN VARCHAR2;
	FUNCTION new_holder(p_id NUMBER) RETURN holder_t;
	PROCEDURE out_holder(p_value OUT holder_t);
	PROCEDURE renamed_holder(p_value IN OUT holder_t);
	FUNCTION echo_holders(p_value holder_list) RETURN holder_list;
	FUNCTION echo_outer(p_value outer_t) RETURN outer_t;
	FUNCTION echo_parcel_holder(p_value parcel_holder_t) RETURN parcel_holder_t;
	FUNCTION echo_bundle_holder(p_value bundle_holder_t) RETURN bundle_holder_t;
	FUNCTION echo_owner_holder(p_value owner_holder_t) RETURN owner_holder_t;
	FUNCTION echo_view_holder(p_value view_holder_t) RETURN view_holder_t;
	FUNCTION echo_cursor_holder(p_value cursor_holder_t) RETURN cursor_holder_t;
END FIXTURE_ROWTYPE_FIELDS;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_ROWTYPE_FIELDS AS
	FUNCTION echo_holder(p_value holder_t) RETURN holder_t IS BEGIN RETURN p_value; END;

	FUNCTION description_of(p_value holder_t) RETURN VARCHAR2 IS
	BEGIN
		RETURN p_value.item.DESCRIPTION || '/' || p_value.note;
	END;

	FUNCTION new_holder(p_id NUMBER) RETURN holder_t IS
		l_holder holder_t;
	BEGIN
		l_holder.item.ID := p_id;
		l_holder.item.DESCRIPTION := 'new';
		l_holder.item.REGISTERED_AT := DATE '2026-12-07';
		l_holder.note := 'made';
		RETURN l_holder;
	END;

	PROCEDURE out_holder(p_value OUT holder_t) IS
	BEGIN
		p_value.item.ID := 7;
		p_value.item.DESCRIPTION := 'out';
		p_value.note := 'set';
	END;

	PROCEDURE renamed_holder(p_value IN OUT holder_t) IS
	BEGIN
		p_value.item.DESCRIPTION := 'renamed ' || p_value.item.DESCRIPTION;
		p_value.note := 'renamed ' || p_value.note;
	END;

	FUNCTION echo_holders(p_value holder_list) RETURN holder_list IS BEGIN RETURN p_value; END;
	FUNCTION echo_outer(p_value outer_t) RETURN outer_t IS BEGIN RETURN p_value; END;
	FUNCTION echo_parcel_holder(p_value parcel_holder_t) RETURN parcel_holder_t IS BEGIN RETURN p_value; END;
	FUNCTION echo_bundle_holder(p_value bundle_holder_t) RETURN bundle_holder_t IS BEGIN RETURN p_value; END;
	FUNCTION echo_owner_holder(p_value owner_holder_t) RETURN owner_holder_t IS BEGIN RETURN p_value; END;
	FUNCTION echo_view_holder(p_value view_holder_t) RETURN view_holder_t IS BEGIN RETURN p_value; END;
	FUNCTION echo_cursor_holder(p_value cursor_holder_t) RETURN cursor_holder_t IS BEGIN RETURN p_value; END;
END FIXTURE_ROWTYPE_FIELDS;
/
