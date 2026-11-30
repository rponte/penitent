-- The example of docs/types.md for a JavaBean with both isActive() and getActive(): a customer's status.

CREATE TYPE CUSTOMER_FLAGS_T AS OBJECT (
	ACTIVE VARCHAR2(1)  -- 'Y', 'N' or NULL
);
/

CREATE OR REPLACE PACKAGE CUSTOMER_FLAGS_PKG AS

	FUNCTION status_of(p_id NUMBER) RETURN CUSTOMER_FLAGS_T;           -- 1 active, 2 inactive, 3 not known
	FUNCTION active_of(p_status CUSTOMER_FLAGS_T) RETURN VARCHAR2;     -- the attribute, 'NULL' for NULL

END CUSTOMER_FLAGS_PKG;
/

CREATE OR REPLACE PACKAGE BODY CUSTOMER_FLAGS_PKG AS

	FUNCTION status_of(p_id NUMBER) RETURN CUSTOMER_FLAGS_T IS
	BEGIN
		RETURN CUSTOMER_FLAGS_T(CASE p_id WHEN 1 THEN 'Y' WHEN 2 THEN 'N' END);
	END;

	FUNCTION active_of(p_status CUSTOMER_FLAGS_T) RETURN VARCHAR2 IS
	BEGIN
		RETURN NVL(p_status.active, 'NULL');
	END;

END CUSTOMER_FLAGS_PKG;
/
