--
-- Routines that take a cursor, IN and IN OUT, weak and strong, in a package and standalone (#358). Penitent reads a
-- cursor but never sends one, so a call refuses them; the blocks of CursorParametersTest feed them a cursor opened in
-- PL/SQL, over a query or over a collection sent from Java.
--

CREATE TYPE CURSOR_ROW_T AS OBJECT (ID NUMBER, DESCRIPTION VARCHAR2(60));
/

CREATE TYPE CURSOR_ROW_LIST_T AS TABLE OF CURSOR_ROW_T;
/

CREATE OR REPLACE PACKAGE FIXTURE_CURSOR_IN AS
	TYPE t_cur IS REF CURSOR RETURN FIXTURE_ITEM%ROWTYPE;
	TYPE row_rec IS RECORD (ID NUMBER, DESCRIPTION VARCHAR2(60));
	TYPE row_list IS TABLE OF row_rec;
	TYPE item_list IS TABLE OF FIXTURE_ITEM%ROWTYPE;

	FUNCTION sum_ids(p_rows IN SYS_REFCURSOR) RETURN NUMBER;
	FUNCTION sum_strong(p_rows IN t_cur) RETURN NUMBER;
	PROCEDURE sum_out(p_rows IN SYS_REFCURSOR, p_total OUT NUMBER);
	PROCEDURE echo(p_rows IN OUT SYS_REFCURSOR);
END FIXTURE_CURSOR_IN;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_CURSOR_IN AS
	FUNCTION sum_ids(p_rows IN SYS_REFCURSOR) RETURN NUMBER IS
		l_total NUMBER := 0;
		l_id NUMBER;
		l_description VARCHAR2(60);
	BEGIN
		LOOP
			FETCH p_rows INTO l_id, l_description;
			EXIT WHEN p_rows%NOTFOUND;
			l_total := l_total + l_id;
		END LOOP;
		CLOSE p_rows;
		RETURN l_total;
	END;

	FUNCTION sum_strong(p_rows IN t_cur) RETURN NUMBER IS
		l_total NUMBER := 0;
		l_row FIXTURE_ITEM%ROWTYPE;
	BEGIN
		LOOP
			FETCH p_rows INTO l_row;
			EXIT WHEN p_rows%NOTFOUND;
			l_total := l_total + l_row.id;
		END LOOP;
		CLOSE p_rows;
		RETURN l_total;
	END;

	PROCEDURE sum_out(p_rows IN SYS_REFCURSOR, p_total OUT NUMBER) IS
	BEGIN
		p_total := sum_ids(p_rows);
	END;

	-- reads what came in, and opens the same variable again over its total
	PROCEDURE echo(p_rows IN OUT SYS_REFCURSOR) IS
		l_total NUMBER := sum_ids(p_rows);
	BEGIN
		OPEN p_rows FOR SELECT l_total AS id, 'total' AS description FROM DUAL;
	END;
END FIXTURE_CURSOR_IN;
/

CREATE OR REPLACE FUNCTION FIXTURE_CURSOR_SUM(p_rows IN SYS_REFCURSOR) RETURN NUMBER IS
BEGIN
	RETURN FIXTURE_CURSOR_IN.sum_ids(p_rows);
END;
/

CREATE OR REPLACE PROCEDURE FIXTURE_CURSOR_ECHO(p_rows IN OUT SYS_REFCURSOR) IS
BEGIN
	FIXTURE_CURSOR_IN.echo(p_rows);
END;
/

-- the documentation's example: a routine that sums the orders a cursor brings, fed by a block (docs/anonymous-blocks.md)
CREATE TYPE ORDER_LINE_T AS OBJECT (ID NUMBER, TOTAL NUMBER);
/

CREATE TYPE ORDER_LINE_LIST_T AS TABLE OF ORDER_LINE_T;
/

CREATE OR REPLACE PACKAGE ORDER_TOTALS_PKG AS
	FUNCTION total_of(p_orders SYS_REFCURSOR) RETURN NUMBER;
END ORDER_TOTALS_PKG;
/

CREATE OR REPLACE PACKAGE BODY ORDER_TOTALS_PKG AS
	FUNCTION total_of(p_orders SYS_REFCURSOR) RETURN NUMBER IS
		l_total NUMBER := 0;
		l_id NUMBER;
		l_value NUMBER;
	BEGIN
		LOOP
			FETCH p_orders INTO l_id, l_value;
			EXIT WHEN p_orders%NOTFOUND;
			l_total := l_total + l_value;
		END LOOP;
		CLOSE p_orders;
		RETURN l_total;
	END;
END ORDER_TOTALS_PKG;
/
