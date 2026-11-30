-- The examples of docs/converters.md: a date a routine keeps as text, in its own format.

CREATE OR REPLACE PACKAGE CUSTOMER_DATES_PKG AS

	FUNCTION last_order_on(p_id NUMBER) RETURN VARCHAR2;          -- '28/11/2026'
	FUNCTION customers_since(p_day VARCHAR2) RETURN NUMBER;      -- p_day as 'DD/MM/YYYY'
	FUNCTION customers_born_since(p_day DATE) RETURN NUMBER;
	FUNCTION customers_created_since(p_at TIMESTAMP) RETURN NUMBER;
	FUNCTION opens_at(p_id NUMBER) RETURN INTERVAL DAY TO SECOND;   -- a time of day, as the time since midnight
	FUNCTION closes_at(p_id NUMBER) RETURN VARCHAR2;                -- a time of day as text, '18:30'

END CUSTOMER_DATES_PKG;
/

CREATE OR REPLACE PACKAGE BODY CUSTOMER_DATES_PKG AS

	FUNCTION last_order_on(p_id NUMBER) RETURN VARCHAR2 IS
	BEGIN
		RETURN '28/11/2026';
	END;

	FUNCTION customers_since(p_day VARCHAR2) RETURN NUMBER IS
		l_count NUMBER;
	BEGIN
		SELECT COUNT(*) INTO l_count FROM CUSTOMERS WHERE BORN_ON >= TO_DATE(p_day, 'DD/MM/YYYY');
		RETURN l_count;
	END;

	FUNCTION customers_born_since(p_day DATE) RETURN NUMBER IS
	BEGIN
		RETURN customers_since(TO_CHAR(p_day, 'DD/MM/YYYY'));
	END;

	FUNCTION customers_created_since(p_at TIMESTAMP) RETURN NUMBER IS
		l_count NUMBER;
	BEGIN
		SELECT COUNT(*) INTO l_count FROM CUSTOMERS WHERE CREATED_AT >= p_at;
		RETURN l_count;
	END;

	FUNCTION opens_at(p_id NUMBER) RETURN INTERVAL DAY TO SECOND IS
	BEGIN
		RETURN TO_DSINTERVAL('0 09:00:00');
	END;

	FUNCTION closes_at(p_id NUMBER) RETURN VARCHAR2 IS
	BEGIN
		RETURN '18:30';
	END;

END CUSTOMER_DATES_PKG;
/
