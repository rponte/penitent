--
-- A %ROWTYPE where Oracle 12.2's dictionary names its table and where it does not (#340): a collection of %ROWTYPE
-- is named in ALL_PLSQL_COLL_TYPES; a parameter, a return value, an OUT, an IN OUT and a cursor's %ROWTYPE are not,
-- in ALL_ARGUMENTS, before 18c. On every version.
--
CREATE OR REPLACE PACKAGE FIXTURE_ROWTYPE_ARGS AS
	CURSOR item_ids IS SELECT ID, DESCRIPTION FROM FIXTURE_ITEM;
	TYPE item_list IS TABLE OF FIXTURE_ITEM%ROWTYPE;
	FUNCTION echo_items(p_value item_list) RETURN item_list;
	FUNCTION echo_item(p_value FIXTURE_ITEM%ROWTYPE) RETURN FIXTURE_ITEM%ROWTYPE;
	FUNCTION description_of(p_value FIXTURE_ITEM%ROWTYPE) RETURN VARCHAR2;
	FUNCTION new_item(p_id NUMBER) RETURN FIXTURE_ITEM%ROWTYPE;
	PROCEDURE out_item(p_value OUT FIXTURE_ITEM%ROWTYPE);
	PROCEDURE renamed_item(p_value IN OUT FIXTURE_ITEM%ROWTYPE);
	FUNCTION id_of(p_value item_ids%ROWTYPE) RETURN NUMBER;
	FUNCTION echo_item_id(p_value item_ids%ROWTYPE) RETURN item_ids%ROWTYPE;
	FUNCTION new_item_id(p_id NUMBER) RETURN item_ids%ROWTYPE;
	PROCEDURE out_item_id(p_value OUT item_ids%ROWTYPE);
	PROCEDURE renamed_item_id(p_value IN OUT item_ids%ROWTYPE);
END FIXTURE_ROWTYPE_ARGS;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_ROWTYPE_ARGS AS
	FUNCTION echo_items(p_value item_list) RETURN item_list IS BEGIN RETURN p_value; END;
	FUNCTION echo_item(p_value FIXTURE_ITEM%ROWTYPE) RETURN FIXTURE_ITEM%ROWTYPE IS BEGIN RETURN p_value; END;
	FUNCTION description_of(p_value FIXTURE_ITEM%ROWTYPE) RETURN VARCHAR2 IS BEGIN RETURN p_value.DESCRIPTION; END;
	FUNCTION new_item(p_id NUMBER) RETURN FIXTURE_ITEM%ROWTYPE IS
		l_item FIXTURE_ITEM%ROWTYPE;
	BEGIN
		l_item.ID := p_id;
		l_item.DESCRIPTION := 'new';
		RETURN l_item;
	END;
	PROCEDURE out_item(p_value OUT FIXTURE_ITEM%ROWTYPE) IS
	BEGIN
		p_value.ID := 7;
		p_value.DESCRIPTION := 'out';
	END;
	PROCEDURE renamed_item(p_value IN OUT FIXTURE_ITEM%ROWTYPE) IS
	BEGIN
		p_value.DESCRIPTION := 'renamed ' || p_value.DESCRIPTION;
	END;
	FUNCTION id_of(p_value item_ids%ROWTYPE) RETURN NUMBER IS BEGIN RETURN p_value.ID; END;
	FUNCTION echo_item_id(p_value item_ids%ROWTYPE) RETURN item_ids%ROWTYPE IS BEGIN RETURN p_value; END;
	FUNCTION new_item_id(p_id NUMBER) RETURN item_ids%ROWTYPE IS
		l_row item_ids%ROWTYPE;
	BEGIN
		l_row.ID := p_id;
		l_row.DESCRIPTION := 'new';
		RETURN l_row;
	END;
	PROCEDURE out_item_id(p_value OUT item_ids%ROWTYPE) IS
	BEGIN
		p_value.ID := 7;
		p_value.DESCRIPTION := 'out';
	END;
	PROCEDURE renamed_item_id(p_value IN OUT item_ids%ROWTYPE) IS
	BEGIN
		p_value.DESCRIPTION := 'renamed ' || p_value.DESCRIPTION;
	END;
END FIXTURE_ROWTYPE_ARGS;
/

-- a cursor's %ROWTYPE of another package (#350): from 18c on, the dictionary names its package and cursor; before, it
-- names neither, and the package that takes it declares no cursor of its shape, nor depends on a table of it
CREATE OR REPLACE PACKAGE FIXTURE_ROWTYPE_OTHER AS
	FUNCTION id_of(p_value FIXTURE_ROWTYPE_ARGS.item_ids%ROWTYPE) RETURN NUMBER;
END FIXTURE_ROWTYPE_OTHER;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_ROWTYPE_OTHER AS
	FUNCTION id_of(p_value FIXTURE_ROWTYPE_ARGS.item_ids%ROWTYPE) RETURN NUMBER IS BEGIN RETURN p_value.ID; END;
END FIXTURE_ROWTYPE_OTHER;
/
