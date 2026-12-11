--
-- The nested cursor example of docs/types.md as a package function instead of a block: a function that returns a
-- cursor with a CURSOR(...) column, over the CUSTOMERS and ORDERS of the documentation. DocsTypesTest runs it.
--

CREATE OR REPLACE PACKAGE CUSTOMER_API AS

	FUNCTION with_orders(p_from_id NUMBER, p_to_id NUMBER) RETURN SYS_REFCURSOR;

END CUSTOMER_API;
/

CREATE OR REPLACE PACKAGE BODY CUSTOMER_API AS

	FUNCTION with_orders(p_from_id NUMBER, p_to_id NUMBER) RETURN SYS_REFCURSOR IS
		c SYS_REFCURSOR;
	BEGIN
		OPEN c FOR
			SELECT c.id, c.name,
			       CURSOR(SELECT o.id, o.total, o.status
			                FROM orders o
			               WHERE o.customer_id = c.id
			               ORDER BY o.id) AS orders
			  FROM customers c
			 WHERE c.id BETWEEN p_from_id AND p_to_id
			 ORDER BY c.id;
		RETURN c;
	END;

END CUSTOMER_API;
/
