--
-- Cursors of another schema's packages, whose %ROWTYPE a package of penitent_it_core takes (#382): one granted to it,
-- and one that is not, behind a package that is. Before 18c, as on Oracle 12.2, the dictionary does not name such an
-- argument's cursor: the library finds the granted one by its shape among the cursors of the packages the spec
-- depends on, and refuses the one it cannot see.
--
CREATE TABLE OWNER_ROW_SRC
(
	ID     NUMBER(10),
	LABEL  VARCHAR2(30 CHAR),
	AMOUNT NUMBER(10,2)
);

CREATE OR REPLACE PACKAGE OWNER_ROW_CURSORS AS
	CURSOR rows_of IS SELECT ID, LABEL, AMOUNT FROM OWNER_ROW_SRC;
END OWNER_ROW_CURSORS;
/

GRANT EXECUTE ON OWNER_ROW_CURSORS TO penitent_it_core;

-- not granted: penitent_it_core sees neither the package nor its cursor
CREATE OR REPLACE PACKAGE OWNER_HIDDEN_CURSORS AS
	CURSOR hidden IS SELECT ID, LABEL FROM OWNER_ROW_SRC;
END OWNER_HIDDEN_CURSORS;
/

CREATE OR REPLACE PACKAGE OWNER_HIDDEN_CONSUMER AS
	FUNCTION id_of(p_value OWNER_HIDDEN_CURSORS.hidden%ROWTYPE) RETURN NUMBER;
END OWNER_HIDDEN_CONSUMER;
/

CREATE OR REPLACE PACKAGE BODY OWNER_HIDDEN_CONSUMER AS
	FUNCTION id_of(p_value OWNER_HIDDEN_CURSORS.hidden%ROWTYPE) RETURN NUMBER IS BEGIN RETURN p_value.ID; END;
END OWNER_HIDDEN_CONSUMER;
/

GRANT EXECUTE ON OWNER_HIDDEN_CONSUMER TO penitent_it_core;
