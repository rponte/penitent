--
-- A cursor with a nested cursor column, CURSOR(...), which Penitent reads only into a List (#121), any other type
-- refused clearly in every place a cursor is read (#389): a return value, an OUT, a block's, a one-column cursor, and
-- an empty one.
--

CREATE OR REPLACE PACKAGE FIXTURE_NESTED_CURSOR AS
	FUNCTION orders RETURN SYS_REFCURSOR;
	FUNCTION no_orders RETURN SYS_REFCURSOR;
	FUNCTION items_only RETURN SYS_REFCURSOR;
	PROCEDURE out_orders(p_orders OUT SYS_REFCURSOR);
	FUNCTION order_items RETURN SYS_REFCURSOR;
	FUNCTION many_orders(p_count NUMBER) RETURN SYS_REFCURSOR;
	PROCEDURE out_many_orders(p_count NUMBER, p_orders OUT SYS_REFCURSOR);
END FIXTURE_NESTED_CURSOR;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_NESTED_CURSOR AS
	FUNCTION orders RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR
			SELECT LEVEL AS id, CURSOR(SELECT LEVEL AS n FROM dual CONNECT BY LEVEL <= 2) AS items
			  FROM dual CONNECT BY LEVEL <= 2;
		RETURN c;
	END;

	FUNCTION no_orders RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR
			SELECT 1 AS id, CURSOR(SELECT 1 AS n FROM dual) AS items FROM dual WHERE 1 = 0;
		RETURN c;
	END;

	FUNCTION items_only RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR SELECT CURSOR(SELECT 1 AS n FROM dual) AS items FROM dual;
		RETURN c;
	END;

	PROCEDURE out_orders(p_orders OUT SYS_REFCURSOR) IS
	BEGIN
		p_orders := orders();
	END;

	-- the way out: the child rows in a cursor of their own, joined to their parent's key
	FUNCTION order_items RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR
			SELECT o.id AS order_id, i.n
			  FROM (SELECT LEVEL AS id FROM dual CONNECT BY LEVEL <= 2) o
			 CROSS JOIN (SELECT LEVEL AS n FROM dual CONNECT BY LEVEL <= 2) i
			 ORDER BY o.id, i.n;
		RETURN c;
	END;

	-- more orders than OPEN_CURSORS: each row opens its items' cursor on the server, read or not
	FUNCTION many_orders(p_count NUMBER) RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR
			SELECT LEVEL AS id, CURSOR(SELECT LEVEL AS n FROM dual CONNECT BY LEVEL <= 2) AS items
			  FROM dual CONNECT BY LEVEL <= p_count;
		RETURN c;
	END;

	PROCEDURE out_many_orders(p_count NUMBER, p_orders OUT SYS_REFCURSOR) IS
	BEGIN
		p_orders := many_orders(p_count);
	END;
END FIXTURE_NESTED_CURSOR;
/
