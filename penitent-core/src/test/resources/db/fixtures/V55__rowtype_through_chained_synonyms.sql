--
-- A table's %ROWTYPE through a synonym of a synonym of another schema's table. Before 18c the dictionary does not
-- name the table, which is found among the package's dependencies, the synonym followed by NAME_RESOLVE to the end of
-- its chain (#414).
--

CREATE SYNONYM PRIV_SYN_ITEM_AGAIN FOR PRIV_SYN_ITEM;

CREATE OR REPLACE PACKAGE FIXTURE_ROWTYPE_CHAIN AS
	FUNCTION item(p_in priv_syn_item_again%ROWTYPE) RETURN priv_syn_item_again%ROWTYPE;
END FIXTURE_ROWTYPE_CHAIN;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_ROWTYPE_CHAIN AS
	FUNCTION item(p_in priv_syn_item_again%ROWTYPE) RETURN priv_syn_item_again%ROWTYPE IS BEGIN RETURN p_in; END;
END FIXTURE_ROWTYPE_CHAIN;
/
