--
-- The examples of docs/types.md, docs/errors.md and docs/converters.md for what 0.38.0 reads, sends or refuses anew,
-- under the names the pages use: an INDEX BY with its keys, a RECORD's NOT NULL field, a RECORD the database cannot
-- describe, a collection of an evolved type, a collection of collections as an attribute, a BFILE, and a
-- SIMPLE_INTEGER's NULL. DocsReleaseTest runs them, and DocsPagesTest checks that the pages' SQL comes from here.
--

CREATE TYPE SHELF_ROW_T AS TABLE OF VARCHAR2(20);
/

CREATE TYPE SHELF_ROWS_T AS TABLE OF SHELF_ROW_T;
/

CREATE TYPE SHELF_T AS OBJECT (label VARCHAR2(20), shelf_rows SHELF_ROWS_T);
/

CREATE TYPE RECIPIENT_T AS OBJECT (name VARCHAR2(30));
/

ALTER TYPE RECIPIENT_T ADD ATTRIBUTE (address VARCHAR2(100)) CASCADE;

CREATE OR REPLACE PACKAGE STOCK_PKG AS
	TYPE quantity_by_id_t IS TABLE OF NUMBER INDEX BY PLS_INTEGER;
	TYPE quantity_by_uf_t IS TABLE OF NUMBER INDEX BY VARCHAR2(2);

	FUNCTION quantities_by_id RETURN quantity_by_id_t;
	FUNCTION total_by_id(p_quantities quantity_by_id_t) RETURN NUMBER;
	FUNCTION quantities_by_uf RETURN quantity_by_uf_t;
	FUNCTION total_by_uf(p_quantities quantity_by_uf_t) RETURN NUMBER;
	FUNCTION echo_shelf(p_shelf SHELF_T) RETURN SHELF_T;
	FUNCTION reserve(p_quantity SIMPLE_INTEGER) RETURN NUMBER;
END STOCK_PKG;
/

CREATE OR REPLACE PACKAGE BODY STOCK_PKG AS
	FUNCTION quantities_by_id RETURN quantity_by_id_t IS
		l quantity_by_id_t;
	BEGIN
		l(42) := 10;
		l(7) := 3;
		RETURN l;
	END;

	FUNCTION total_by_id(p_quantities quantity_by_id_t) RETURN NUMBER IS
		t NUMBER := 0;
		i PLS_INTEGER := p_quantities.FIRST;
	BEGIN
		WHILE i IS NOT NULL LOOP
			t := t + p_quantities(i);
			i := p_quantities.NEXT(i);
		END LOOP;
		RETURN t;
	END;

	FUNCTION quantities_by_uf RETURN quantity_by_uf_t IS
		l quantity_by_uf_t;
	BEGIN
		l('SP') := 9;
		l('AC') := 3;
		RETURN l;
	END;

	FUNCTION total_by_uf(p_quantities quantity_by_uf_t) RETURN NUMBER IS
		t NUMBER := 0;
		k VARCHAR2(2) := p_quantities.FIRST;
	BEGIN
		WHILE k IS NOT NULL LOOP
			t := t + p_quantities(k);
			k := p_quantities.NEXT(k);
		END LOOP;
		RETURN t;
	END;

	FUNCTION echo_shelf(p_shelf SHELF_T) RETURN SHELF_T IS
	BEGIN
		RETURN p_shelf;
	END;

	FUNCTION reserve(p_quantity SIMPLE_INTEGER) RETURN NUMBER IS
	BEGIN
		RETURN p_quantity;
	END;
END STOCK_PKG;
/

CREATE OR REPLACE PACKAGE PARCELS_PKG AS
	TYPE parcel_t IS RECORD (code VARCHAR2(10), weight NUMBER NOT NULL := 0);
	TYPE box_t IS RECORD (code VARCHAR2(10), items NATURAL);
	TYPE counted_box_t IS RECORD (code VARCHAR2(10), items PLS_INTEGER);

	FUNCTION weigh(p_parcel parcel_t) RETURN NUMBER;
	FUNCTION box_of(p_code VARCHAR2) RETURN box_t;
	FUNCTION counted_box_of(p_code VARCHAR2) RETURN counted_box_t;
	FUNCTION photo_size(p_photo BFILE) RETURN NUMBER;
END PARCELS_PKG;
/

CREATE OR REPLACE PACKAGE BODY PARCELS_PKG AS
	FUNCTION weigh(p_parcel parcel_t) RETURN NUMBER IS
	BEGIN
		RETURN p_parcel.weight;
	END;

	FUNCTION box_of(p_code VARCHAR2) RETURN box_t IS
		b box_t;
	BEGIN
		b.code := p_code;
		b.items := 2;
		RETURN b;
	END;

	FUNCTION counted_box_of(p_code VARCHAR2) RETURN counted_box_t IS
		b counted_box_t;
	BEGIN
		b.code := p_code;
		b.items := 2;
		RETURN b;
	END;

	FUNCTION photo_size(p_photo BFILE) RETURN NUMBER IS
	BEGIN
		RETURN DBMS_LOB.GETLENGTH(p_photo);
	END;
END PARCELS_PKG;
/

CREATE OR REPLACE PACKAGE NOTICES_PKG AS
	TYPE recipients_t IS TABLE OF RECIPIENT_T INDEX BY PLS_INTEGER;
	TYPE notice_t IS RECORD (subject VARCHAR2(60), recipients recipients_t);

	FUNCTION sent(p_notice notice_t) RETURN VARCHAR2;
END NOTICES_PKG;
/

CREATE OR REPLACE PACKAGE BODY NOTICES_PKG AS
	FUNCTION sent(p_notice notice_t) RETURN VARCHAR2 IS
	BEGIN
		RETURN p_notice.subject;
	END;
END NOTICES_PKG;
/
