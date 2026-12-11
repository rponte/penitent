--
-- A cursor's %ROWTYPE of another package (#382): of this schema's, through a synonym of it, and of another schema's.
-- From 18c on, the dictionary names the package and the cursor; before, as on Oracle 12.2, the library finds it by its
-- exact types among the cursors of the packages the spec depends on, which the dictionary lists, and names its columns
-- as the argument's fields, which ALL_ARGUMENTS lists. On every version.
--
CREATE SYNONYM FIXTURE_ROWTYPE_ARGS_SYN FOR FIXTURE_ROWTYPE_ARGS
/

CREATE OR REPLACE PACKAGE FIXTURE_ROWTYPE_OTHERS AS
	FUNCTION id_via_synonym(p_value FIXTURE_ROWTYPE_ARGS_SYN.item_ids%ROWTYPE) RETURN NUMBER;
	FUNCTION label_of(p_value PENITENT_IT_CORE_OWNER.OWNER_ROW_CURSORS.rows_of%ROWTYPE) RETURN VARCHAR2;
	FUNCTION echo_row(p_value PENITENT_IT_CORE_OWNER.OWNER_ROW_CURSORS.rows_of%ROWTYPE)
		RETURN PENITENT_IT_CORE_OWNER.OWNER_ROW_CURSORS.rows_of%ROWTYPE;
	PROCEDURE out_row(p_value OUT PENITENT_IT_CORE_OWNER.OWNER_ROW_CURSORS.rows_of%ROWTYPE);
	PROCEDURE renamed_row(p_value IN OUT PENITENT_IT_CORE_OWNER.OWNER_ROW_CURSORS.rows_of%ROWTYPE);
END FIXTURE_ROWTYPE_OTHERS;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_ROWTYPE_OTHERS AS
	FUNCTION id_via_synonym(p_value FIXTURE_ROWTYPE_ARGS_SYN.item_ids%ROWTYPE) RETURN NUMBER IS
	BEGIN
		RETURN p_value.ID;
	END;
	FUNCTION label_of(p_value PENITENT_IT_CORE_OWNER.OWNER_ROW_CURSORS.rows_of%ROWTYPE) RETURN VARCHAR2 IS
	BEGIN
		RETURN p_value.LABEL;
	END;
	FUNCTION echo_row(p_value PENITENT_IT_CORE_OWNER.OWNER_ROW_CURSORS.rows_of%ROWTYPE)
		RETURN PENITENT_IT_CORE_OWNER.OWNER_ROW_CURSORS.rows_of%ROWTYPE IS
	BEGIN
		RETURN p_value;
	END;
	PROCEDURE out_row(p_value OUT PENITENT_IT_CORE_OWNER.OWNER_ROW_CURSORS.rows_of%ROWTYPE) IS
	BEGIN
		p_value.ID := 7;
		p_value.LABEL := 'out';
		p_value.AMOUNT := 1.55;
	END;
	PROCEDURE renamed_row(p_value IN OUT PENITENT_IT_CORE_OWNER.OWNER_ROW_CURSORS.rows_of%ROWTYPE) IS
	BEGIN
		p_value.LABEL := 'renamed ' || p_value.LABEL;
	END;
END FIXTURE_ROWTYPE_OTHERS;
/
