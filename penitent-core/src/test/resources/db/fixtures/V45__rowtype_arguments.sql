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

-- a table and a cursor of the same types, whose columns are named otherwise (#350): before 18c, the dictionary names
-- neither argument's, a table of its columns' names binds the first, as #351 does, and the cursor the second, its
-- columns named as the second argument's fields, not as the first's
CREATE TABLE FIXTURE_ROWTYPE_PAIR (CODE NUMBER(10), LABEL VARCHAR2(60 CHAR))
/

CREATE OR REPLACE PACKAGE FIXTURE_ROWTYPE_TWINS AS
	CURSOR renamed_items IS SELECT ID AS NUM, DESCRIPTION AS TEXT FROM FIXTURE_ITEM;
	FUNCTION code_of(p_value FIXTURE_ROWTYPE_PAIR%ROWTYPE) RETURN NUMBER;
	FUNCTION text_of(p_value renamed_items%ROWTYPE) RETURN VARCHAR2;
END FIXTURE_ROWTYPE_TWINS;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_ROWTYPE_TWINS AS
	FUNCTION code_of(p_value FIXTURE_ROWTYPE_PAIR%ROWTYPE) RETURN NUMBER IS BEGIN RETURN p_value.CODE; END;
	FUNCTION text_of(p_value renamed_items%ROWTYPE) RETURN VARCHAR2 IS BEGIN RETURN p_value.TEXT; END;
END FIXTURE_ROWTYPE_TWINS;
/

-- two tables of the same columns, in the same order, of the same types (#351): before 18c, the dictionary names
-- neither argument's table, and both bind as the first by owner and name, FIXTURE_ROWTYPE_PAIR, which makes the same
-- call, values in and out
CREATE TABLE FIXTURE_ROWTYPE_PAIR_COPY (CODE NUMBER(10), LABEL VARCHAR2(60 CHAR))
/

CREATE OR REPLACE PACKAGE FIXTURE_ROWTYPE_SAME AS
	FUNCTION label_of(p_value FIXTURE_ROWTYPE_PAIR%ROWTYPE) RETURN VARCHAR2;
	FUNCTION copied(p_value FIXTURE_ROWTYPE_PAIR_COPY%ROWTYPE) RETURN FIXTURE_ROWTYPE_PAIR_COPY%ROWTYPE;
	PROCEDURE relabel(p_value IN OUT FIXTURE_ROWTYPE_PAIR_COPY%ROWTYPE);
END FIXTURE_ROWTYPE_SAME;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_ROWTYPE_SAME AS
	FUNCTION label_of(p_value FIXTURE_ROWTYPE_PAIR%ROWTYPE) RETURN VARCHAR2 IS BEGIN RETURN p_value.LABEL; END;
	FUNCTION copied(p_value FIXTURE_ROWTYPE_PAIR_COPY%ROWTYPE) RETURN FIXTURE_ROWTYPE_PAIR_COPY%ROWTYPE IS
		l_copy FIXTURE_ROWTYPE_PAIR_COPY%ROWTYPE := p_value;
	BEGIN
		l_copy.LABEL := 'copy of ' || p_value.LABEL;
		RETURN l_copy;
	END;
	PROCEDURE relabel(p_value IN OUT FIXTURE_ROWTYPE_PAIR_COPY%ROWTYPE) IS
	BEGIN
		p_value.CODE := p_value.CODE + 1;
		p_value.LABEL := 'relabeled ' || p_value.LABEL;
	END;
END FIXTURE_ROWTYPE_SAME;
/

-- a RECORD with a field of a cursor's %ROWTYPE that no routine takes or returns, only a block (#350): before 18c, the
-- dictionary names the cursor's columns ATTR_1, ATTR_2..., and no argument lists them by their names
CREATE OR REPLACE PACKAGE FIXTURE_CURSOR_FIELD_ONLY AS
	CURSOR item_ids IS SELECT ID, DESCRIPTION FROM FIXTURE_ITEM;
	TYPE holder_t IS RECORD (item item_ids%ROWTYPE, note VARCHAR2(30));
END FIXTURE_CURSOR_FIELD_ONLY;
/
