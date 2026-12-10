--
-- Cursors with nested cursor columns, CURSOR(...), read into a List (#121): parents with one child, two and none,
-- two cursor columns, two levels, a child that fails while read, a child of several types, and many parents.
--

CREATE OR REPLACE PACKAGE FIXTURE_NESTED_LISTS AS
	FUNCTION orders RETURN SYS_REFCURSOR;
	PROCEDURE out_orders(p_orders OUT SYS_REFCURSOR);
	FUNCTION no_orders RETURN SYS_REFCURSOR;
	FUNCTION two_lists RETURN SYS_REFCURSOR;
	FUNCTION customers RETURN SYS_REFCURSOR;
	FUNCTION failing RETURN SYS_REFCURSOR;
	FUNCTION typed RETURN SYS_REFCURSOR;
	FUNCTION many_orders(p_count NUMBER) RETURN SYS_REFCURSOR;
END FIXTURE_NESTED_LISTS;
/

CREATE OR REPLACE PACKAGE BODY FIXTURE_NESTED_LISTS AS
	-- order 1 has item 11, order 2 has 21 and 22, order 3 has none: each list tells its parent
	FUNCTION orders RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR
			SELECT o.id,
			       CURSOR(SELECT o.id * 10 + l.n AS n
			                FROM (SELECT LEVEL AS n FROM dual CONNECT BY LEVEL <= 2) l
			               WHERE l.n <= MOD(o.id, 3)
			               ORDER BY l.n) AS items
			  FROM (SELECT LEVEL AS id FROM dual CONNECT BY LEVEL <= 3) o
			 ORDER BY o.id;
		RETURN c;
	END;

	PROCEDURE out_orders(p_orders OUT SYS_REFCURSOR) IS
	BEGIN
		p_orders := orders();
	END;

	FUNCTION no_orders RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR
			SELECT 1 AS id, CURSOR(SELECT 1 AS n FROM dual) AS items FROM dual WHERE 1 = 0;
		RETURN c;
	END;

	FUNCTION two_lists RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR
			SELECT o.id,
			       CURSOR(SELECT o.id * 10 + l.n AS n
			                FROM (SELECT LEVEL AS n FROM dual CONNECT BY LEVEL <= 2) l
			               WHERE l.n <= MOD(o.id, 3)
			               ORDER BY l.n) AS items,
			       CURSOR(SELECT 'note ' || o.id AS text FROM dual) AS notes
			  FROM (SELECT LEVEL AS id FROM dual CONNECT BY LEVEL <= 2) o
			 ORDER BY o.id;
		RETURN c;
	END;

	-- customer 1 has order 1, customer 2 has orders 1 and 2; order k has k items, k * 10 + 1 on
	FUNCTION customers RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR
			SELECT cu.id,
			       CURSOR(SELECT o.id,
			                     CURSOR(SELECT o.id * 10 + l.n AS n
			                              FROM (SELECT LEVEL AS n FROM dual CONNECT BY LEVEL <= 2) l
			                             WHERE l.n <= o.id
			                             ORDER BY l.n) AS items
			                FROM (SELECT LEVEL AS id FROM dual CONNECT BY LEVEL <= 2) o
			               WHERE o.id <= cu.id
			               ORDER BY o.id) AS orders
			  FROM (SELECT LEVEL AS id FROM dual CONNECT BY LEVEL <= 2) cu
			 ORDER BY cu.id;
		RETURN c;
	END;

	-- the second order's items divide by zero, ORA-01476, which the database says only as they are fetched
	FUNCTION failing RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR
			SELECT o.id, CURSOR(SELECT 1 / (o.id - 2) AS n FROM dual) AS items
			  FROM (SELECT LEVEL AS id FROM dual CONNECT BY LEVEL <= 3) o
			 ORDER BY o.id;
		RETURN c;
	END;

	FUNCTION typed RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR
			SELECT 1 AS id,
			       CURSOR(SELECT TIMESTAMP '2026-12-10 10:20:30.123456' AS at,
			                     TO_CLOB(RPAD('x', 4000, 'x')) || TO_CLOB(RPAD('y', 1000, 'y')) AS body,
			                     DATE '2026-12-10' AS day
			                FROM dual) AS items
			  FROM dual;
		RETURN c;
	END;

	-- more parents than OPEN_CURSORS, each with two items
	FUNCTION many_orders(p_count NUMBER) RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR
			SELECT o.id,
			       CURSOR(SELECT o.id * 10 + l.n AS n
			                FROM (SELECT LEVEL AS n FROM dual CONNECT BY LEVEL <= 2) l
			               ORDER BY l.n) AS items
			  FROM (SELECT LEVEL AS id FROM dual CONNECT BY LEVEL <= p_count) o
			 ORDER BY o.id;
		RETURN c;
	END;
END FIXTURE_NESTED_LISTS;
/
