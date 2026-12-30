-- The fixtures of penitent-test, and of its examples on the Testing page, which shows some of these lines.
-- Statements end with a line holding only a slash.

CREATE TABLE freight_item (
  id NUMBER PRIMARY KEY,
  uf VARCHAR2(2)
)
/

-- an object type and a collection of it, for routines that take them
CREATE OR REPLACE TYPE freight_item_t AS OBJECT (
  id NUMBER,
  uf VARCHAR2(2)
)
/

CREATE OR REPLACE TYPE freight_item_list_t AS TABLE OF freight_item_t
/

-- a collection of scalars, and an object type with an object type and collections as attributes
CREATE OR REPLACE TYPE freight_tags_t AS TABLE OF VARCHAR2(20)
/

CREATE OR REPLACE TYPE freight_codes_v AS VARRAY(5) OF NUMBER
/

-- an object type with a DATE and a TIMESTAMP
CREATE OR REPLACE TYPE freight_event_t AS OBJECT (
  id         NUMBER,
  happened   DATE,
  stamped_at TIMESTAMP
)
/

CREATE OR REPLACE TYPE freight_shipment_t AS OBJECT (
  code  VARCHAR2(10),
  item  freight_item_t,
  items freight_item_list_t,
  tags  freight_tags_t,
  codes freight_codes_v
)
/

-- a view, which a test replaces in its edition
CREATE OR REPLACE VIEW freight_items_v AS
  SELECT id, uf FROM freight_item
/

-- exceptions a package declares, which a stub raises and a caller catches by name
CREATE OR REPLACE PACKAGE freight_errors AS
  no_quote EXCEPTION;
END freight_errors;
/

CREATE OR REPLACE PACKAGE freights AS
  SUBTYPE money IS NUMBER(10,2);
  unknown_uf EXCEPTION;
  TYPE freight_rows_t IS TABLE OF freight_item%ROWTYPE;
  TYPE freight_ids_t IS TABLE OF NUMBER INDEX BY PLS_INTEGER;

  FUNCTION calculate(p_origin freight_item.uf%TYPE, p_destination VARCHAR2 DEFAULT 'SP') RETURN money;
  FUNCTION calculate(p_weight NUMBER) RETURN NUMBER;
  PROCEDURE quote(p_uf IN VARCHAR2, p_value OUT money);
  FUNCTION count_items(p_uf VARCHAR2) RETURN NUMBER;
  FUNCTION label(p_day DATE) RETURN VARCHAR2;
  FUNCTION real_one RETURN VARCHAR2;
  FUNCTION calls RETURN PLS_INTEGER;
  FUNCTION total(p_origin VARCHAR2, p_destination VARCHAR2) RETURN NUMBER;
  FUNCTION weigh(p_items freight_item_list_t, p_origin VARCHAR2) RETURN NUMBER;
  PROCEDURE register(p_item freight_item_t);
  FUNCTION describe(p_row freight_item%ROWTYPE) RETURN VARCHAR2;
  FUNCTION find(p_id NUMBER) RETURN freight_item%ROWTYPE;
  FUNCTION count_rows(p_rows freight_rows_t) RETURN NUMBER;
  FUNCTION rows_of(p_count NUMBER) RETURN freight_rows_t;
  FUNCTION describe_region(p_region penitent_it_mocks_registry.region%ROWTYPE) RETURN VARCHAR2;
  FUNCTION item_of(p_id NUMBER) RETURN freight_item_t;
  FUNCTION items_of(p_uf VARCHAR2) RETURN freight_item_list_t;
  FUNCTION shipment_of(p_code VARCHAR2) RETURN freight_shipment_t;
  FUNCTION tags_of(p_uf VARCHAR2) RETURN freight_tags_t;
  PROCEDURE load_item(p_id NUMBER, p_item OUT freight_item_t);
  FUNCTION count_items_of(p_uf VARCHAR2) RETURN NUMBER;
  FUNCTION ids_of(p_uf VARCHAR2) RETURN freight_ids_t;
  FUNCTION event_of(p_id NUMBER) RETURN freight_event_t;
  FUNCTION count_view_items(p_uf VARCHAR2) RETURN NUMBER;
  FUNCTION describe_flag(p_flag BOOLEAN) RETURN VARCHAR2;
  PROCEDURE integrate(p_operation NUMBER, p_name VARCHAR2);
END freights;
/

CREATE OR REPLACE PACKAGE BODY freights AS
  g_calls PLS_INTEGER := 0;

  -- private, used by the real routines
  FUNCTION base_rate(p_uf VARCHAR2) RETURN NUMBER IS
  BEGIN
    RETURN CASE p_uf WHEN 'CE' THEN 50 ELSE 10 END;
  END base_rate;

  FUNCTION calculate(p_origin freight_item.uf%TYPE, p_destination VARCHAR2 DEFAULT 'SP') RETURN money IS
    l_value money;
  BEGIN
    g_calls := g_calls + 1;
    l_value := base_rate(p_destination) * 1.5;
    RETURN l_value;
  END calculate;

  FUNCTION calculate(p_weight NUMBER) RETURN NUMBER IS
  BEGIN
    g_calls := g_calls + 1;
    RETURN p_weight * 2;
  END calculate;

  PROCEDURE quote(p_uf IN VARCHAR2, p_value OUT money) AS
  BEGIN
    p_value := base_rate(p_uf);
  END;

  -- reads the schema's data, as most routines do
  FUNCTION count_items(p_uf VARCHAR2) RETURN NUMBER IS
    l_count NUMBER;
  BEGIN
    SELECT COUNT(*) INTO l_count FROM freight_item WHERE uf = p_uf;
    RETURN l_count;
  END count_items;

  FUNCTION label(p_day DATE) RETURN VARCHAR2 IS
  BEGIN
    RETURN TO_CHAR(p_day, 'YYYY-MM-DD');
  END label;

  FUNCTION real_one RETURN VARCHAR2 IS BEGIN RETURN 'REAL'; END;

  FUNCTION calls RETURN PLS_INTEGER IS BEGIN RETURN g_calls; END calls;

  -- calls another routine of the same package
  FUNCTION total(p_origin VARCHAR2, p_destination VARCHAR2) RETURN NUMBER IS
  BEGIN
    RETURN 100 + calculate(p_origin, p_destination);
  END total;

  -- take an object type, a collection and a record
  FUNCTION weigh(p_items freight_item_list_t, p_origin VARCHAR2) RETURN NUMBER IS
  BEGIN
    RETURN p_items.COUNT;
  END weigh;

  PROCEDURE register(p_item freight_item_t) IS
  BEGIN
    INSERT INTO freight_item (id, uf) VALUES (p_item.id, p_item.uf);
  END register;

  FUNCTION describe(p_row freight_item%ROWTYPE) RETURN VARCHAR2 IS
  BEGIN
    RETURN p_row.id || '/' || p_row.uf;
  END describe;

  -- give back records, and take and give back collections of them
  FUNCTION find(p_id NUMBER) RETURN freight_item%ROWTYPE IS
    l_row freight_item%ROWTYPE;
  BEGIN
    l_row.id := p_id;
    l_row.uf := 'CE';
    RETURN l_row;
  END find;

  FUNCTION count_rows(p_rows freight_rows_t) RETURN NUMBER IS
  BEGIN
    RETURN p_rows.COUNT;
  END count_rows;

  FUNCTION rows_of(p_count NUMBER) RETURN freight_rows_t IS
    l_rows freight_rows_t := freight_rows_t();
  BEGIN
    FOR i IN 1 .. p_count LOOP
      l_rows.EXTEND;
      l_rows(i).id := i;
      l_rows(i).uf := 'SP';
    END LOOP;
    RETURN l_rows;
  END rows_of;

  -- takes a row of a table of another schema, which has no editions
  FUNCTION describe_region(p_region penitent_it_mocks_registry.region%ROWTYPE) RETURN VARCHAR2 IS
  BEGIN
    RETURN p_region.id || '/' || p_region.uf;
  END describe_region;

  -- give back object types and collections, which stubs answer with
  FUNCTION item_of(p_id NUMBER) RETURN freight_item_t IS
  BEGIN
    RETURN freight_item_t(p_id, 'XX');
  END item_of;

  FUNCTION items_of(p_uf VARCHAR2) RETURN freight_item_list_t IS
  BEGIN
    RETURN freight_item_list_t(freight_item_t(1, p_uf));
  END items_of;

  FUNCTION shipment_of(p_code VARCHAR2) RETURN freight_shipment_t IS
  BEGIN
    RETURN freight_shipment_t(p_code, NULL, NULL, NULL, NULL);
  END shipment_of;

  FUNCTION tags_of(p_uf VARCHAR2) RETURN freight_tags_t IS
  BEGIN
    RETURN freight_tags_t(p_uf);
  END tags_of;

  PROCEDURE load_item(p_id NUMBER, p_item OUT freight_item_t) IS
  BEGIN
    p_item := freight_item_t(p_id, 'XX');
  END load_item;

  -- calls items_of from PL/SQL
  FUNCTION count_items_of(p_uf VARCHAR2) RETURN NUMBER IS
  BEGIN
    RETURN items_of(p_uf).COUNT;
  END count_items_of;

  FUNCTION ids_of(p_uf VARCHAR2) RETURN freight_ids_t IS
    l_ids freight_ids_t;
  BEGIN
    l_ids(1) := 1;
    RETURN l_ids;
  END ids_of;

  FUNCTION event_of(p_id NUMBER) RETURN freight_event_t IS
  BEGIN
    RETURN freight_event_t(p_id, NULL, NULL);
  END event_of;

  -- reads the view
  FUNCTION count_view_items(p_uf VARCHAR2) RETURN NUMBER IS
    l_count NUMBER;
  BEGIN
    SELECT COUNT(*) INTO l_count FROM freight_items_v WHERE uf = p_uf;
    RETURN l_count;
  END count_view_items;

  -- take primitives in Java: a BOOLEAN, and a number with a name
  FUNCTION describe_flag(p_flag BOOLEAN) RETURN VARCHAR2 IS
  BEGIN
    RETURN CASE WHEN p_flag THEN 'yes' ELSE 'no' END;
  END describe_flag;

  PROCEDURE integrate(p_operation NUMBER, p_name VARCHAR2) IS
  BEGIN
    NULL;
  END integrate;
END freights;
/

CREATE OR REPLACE PACKAGE checkout AS
  FUNCTION total(p_origin VARCHAR2, p_destination VARCHAR2) RETURN NUMBER;
END checkout;
/

CREATE OR REPLACE PACKAGE BODY checkout AS
  FUNCTION total(p_origin VARCHAR2, p_destination VARCHAR2) RETURN NUMBER IS
  BEGIN
    RETURN 100 + freights.calculate(p_origin, p_destination);
  END total;
END checkout;
/

-- catches, by name, the exceptions freights.calculate may raise
CREATE OR REPLACE PACKAGE safe_checkout AS
  FUNCTION total(p_origin VARCHAR2, p_destination VARCHAR2) RETURN NUMBER;
END safe_checkout;
/

CREATE OR REPLACE PACKAGE BODY safe_checkout AS
  FUNCTION total(p_origin VARCHAR2, p_destination VARCHAR2) RETURN NUMBER IS
  BEGIN
    RETURN 100 + freights.calculate(p_origin, p_destination);
  EXCEPTION
    WHEN freights.unknown_uf THEN RETURN -1;
    WHEN freight_errors.no_quote THEN RETURN -2;
  END total;
END safe_checkout;
/

-- standalone routines, outside any package: their real code fails, so a test passes only through a stub
CREATE OR REPLACE FUNCTION tax_rate(p_uf VARCHAR2) RETURN NUMBER IS
BEGIN
  RAISE_APPLICATION_ERROR(-20400, 'the real tax_rate reads a table the tests do not have');
END tax_rate;
/

CREATE OR REPLACE PROCEDURE notify_tax_office(p_invoice NUMBER) IS
BEGIN
  RAISE_APPLICATION_ERROR(-20401, 'the real notify_tax_office calls the tax office');
END notify_tax_office;
/

CREATE OR REPLACE PROCEDURE quote_tax(p_uf IN VARCHAR2, p_rate OUT NUMBER) IS
BEGIN
  RAISE_APPLICATION_ERROR(-20402, 'the real quote_tax calls the tax office');
END quote_tax;
/

-- calls tax_rate from PL/SQL
CREATE OR REPLACE FUNCTION invoice_total(p_value NUMBER, p_uf VARCHAR2) RETURN NUMBER IS
BEGIN
  RETURN p_value * (1 + tax_rate(p_uf));
END invoice_total;
/

-- a package whose body is wrapped, which the mocks cannot read
BEGIN
  DBMS_DDL.CREATE_WRAPPED(q'[
    CREATE OR REPLACE PACKAGE wrapped_one AS FUNCTION secret RETURN NUMBER; END wrapped_one;]');
  DBMS_DDL.CREATE_WRAPPED(q'[
    CREATE OR REPLACE PACKAGE BODY wrapped_one AS
      FUNCTION secret RETURN NUMBER IS BEGIN RETURN 42; END secret;
    END wrapped_one;]');
END;
/

-- a standalone function whose source is wrapped
BEGIN
  DBMS_DDL.CREATE_WRAPPED(q'[
    CREATE OR REPLACE FUNCTION wrapped_rate RETURN NUMBER IS BEGIN RETURN 1; END wrapped_rate;]');
END;
/

-- records, %ROWTYPE and INDEX BY that stubs answer with; the real routines fail, so a test passes only through a stub
CREATE TABLE freight_note (
  id NUMBER PRIMARY KEY,
  "Note Text" VARCHAR2(30)
)
/

-- tables whose names need quotes: mixed case, and a space
CREATE TABLE "Crate" (id NUMBER PRIMARY KEY, uf VARCHAR2(2))
/

CREATE TABLE "Freight Box" (id NUMBER PRIMARY KEY, uf VARCHAR2(2))
/

-- a view, whose %ROWTYPE a stub returns
CREATE OR REPLACE VIEW freight_item_v AS SELECT id, uf FROM freight_item
/

-- a table with a virtual and an invisible column, and one with an object type and a VARRAY as columns
CREATE TABLE freight_parcel (
  id NUMBER PRIMARY KEY,
  weight NUMBER,
  double_weight NUMBER GENERATED ALWAYS AS (weight * 2) VIRTUAL
)
/

-- the invisible column, last; invisible columns came with 12.1, and on Oracle 11.2 the table has none (#684)
BEGIN
  IF DBMS_DB_VERSION.VERSION >= 12 THEN
    EXECUTE IMMEDIATE 'ALTER TABLE freight_parcel ADD (secret VARCHAR2(5) INVISIBLE)';
  END IF;
END;
/

-- on Oracle 11.2, legacy, whose editions cover object types too, no table can have a column of the schema's own
-- object types (ORA-38818): there, of the same types in the registry's schema, without editions, the way out
-- penitent-mock-admin-11g.sql names (#454)
BEGIN
  IF DBMS_DB_VERSION.VERSION >= 12 THEN
    EXECUTE IMMEDIATE 'CREATE TABLE freight_bundle (id NUMBER PRIMARY KEY, item freight_item_t, codes freight_codes_v)';
  ELSE
    EXECUTE IMMEDIATE 'CREATE TABLE freight_bundle (id NUMBER PRIMARY KEY,'
        || ' item penitent_it_mocks_registry.freight_item_t, codes penitent_it_mocks_registry.freight_codes_v)';
  END IF;
END;
/

CREATE OR REPLACE PACKAGE freight_records AS
  TYPE quote_t IS RECORD (uf VARCHAR2(2), value NUMBER);
  TYPE leg_t IS RECORD (origin VARCHAR2(2), quote quote_t);
  TYPE quotes_t IS TABLE OF quote_t;
  TYPE quotes_by_index_t IS TABLE OF quote_t INDEX BY PLS_INTEGER;
  TYPE ufs_t IS TABLE OF VARCHAR2(2) INDEX BY PLS_INTEGER;
  TYPE ufs_by_key_t IS TABLE OF VARCHAR2(2) INDEX BY VARCHAR2(2);
  TYPE route_t IS RECORD (name VARCHAR2(10), ufs ufs_t);
  -- a RECORD with a %ROWTYPE field (#349)
  TYPE stock_t IS RECORD (item freight_item%ROWTYPE, note VARCHAR2(10));

  FUNCTION quote_of(p_uf VARCHAR2) RETURN quote_t;
  PROCEDURE quote(p_uf VARCHAR2, p_quote OUT quote_t);
  PROCEDURE settle(p_uf VARCHAR2, p_day DATE, p_quote OUT quote_t);
  PROCEDURE settle_later(p_uf VARCHAR2, p_day DATE DEFAULT SYSDATE, p_quote OUT quote_t);
  FUNCTION leg_of(p_origin VARCHAR2) RETURN leg_t;
  FUNCTION quotes_of(p_uf VARCHAR2) RETURN quotes_t;
  FUNCTION quotes_by_index(p_uf VARCHAR2) RETURN quotes_by_index_t;
  FUNCTION ufs RETURN ufs_t;
  FUNCTION ufs_by_key RETURN ufs_by_key_t;
  FUNCTION item_of(p_id NUMBER) RETURN freight_item%ROWTYPE;
  PROCEDURE load_item(p_id NUMBER, p_item OUT freight_item%ROWTYPE);
  FUNCTION note_of(p_id NUMBER) RETURN freight_note%ROWTYPE;
  -- calls quote_of and item_of, as PL/SQL that uses a stub would
  FUNCTION describe(p_uf VARCHAR2, p_id NUMBER) RETURN VARCHAR2;
  -- a %ROWTYPE of a table whose name needs quotes: the describe ones are real, the others fail
  FUNCTION describe_crate(p_crate "Crate"%ROWTYPE) RETURN VARCHAR2;
  FUNCTION crate_of(p_id NUMBER) RETURN "Crate"%ROWTYPE;
  FUNCTION describe_box(p_box "Freight Box"%ROWTYPE) RETURN VARCHAR2;
  FUNCTION box_of(p_id NUMBER) RETURN "Freight Box"%ROWTYPE;
  -- a %ROWTYPE of a view, of a table with virtual and invisible columns, and of one with composite columns
  FUNCTION item_view_of(p_id NUMBER) RETURN freight_item_v%ROWTYPE;
  FUNCTION parcel_of(p_id NUMBER) RETURN freight_parcel%ROWTYPE;
  FUNCTION bundle_of(p_id NUMBER) RETURN freight_bundle%ROWTYPE;
  -- a RECORD holding an INDEX BY
  FUNCTION route_of(p_name VARCHAR2) RETURN route_t;
  -- a RECORD with a %ROWTYPE field
  FUNCTION stock_of(p_id NUMBER) RETURN stock_t;
END freight_records;
/

CREATE OR REPLACE PACKAGE BODY freight_records AS
  FUNCTION quote_of(p_uf VARCHAR2) RETURN quote_t IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real quote_of');
  END quote_of;

  PROCEDURE quote(p_uf VARCHAR2, p_quote OUT quote_t) IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real quote');
  END quote;

  PROCEDURE settle(p_uf VARCHAR2, p_day DATE, p_quote OUT quote_t) IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real settle');
  END settle;

  PROCEDURE settle_later(p_uf VARCHAR2, p_day DATE DEFAULT SYSDATE, p_quote OUT quote_t) IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real settle_later');
  END settle_later;

  FUNCTION leg_of(p_origin VARCHAR2) RETURN leg_t IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real leg_of');
  END leg_of;

  FUNCTION quotes_of(p_uf VARCHAR2) RETURN quotes_t IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real quotes_of');
  END quotes_of;

  FUNCTION quotes_by_index(p_uf VARCHAR2) RETURN quotes_by_index_t IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real quotes_by_index');
  END quotes_by_index;

  FUNCTION ufs RETURN ufs_t IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real ufs');
  END ufs;

  FUNCTION ufs_by_key RETURN ufs_by_key_t IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real ufs_by_key');
  END ufs_by_key;

  FUNCTION item_of(p_id NUMBER) RETURN freight_item%ROWTYPE IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real item_of');
  END item_of;

  PROCEDURE load_item(p_id NUMBER, p_item OUT freight_item%ROWTYPE) IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real load_item');
  END load_item;

  FUNCTION note_of(p_id NUMBER) RETURN freight_note%ROWTYPE IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real note_of');
  END note_of;

  FUNCTION describe(p_uf VARCHAR2, p_id NUMBER) RETURN VARCHAR2 IS
    l_quote quote_t := quote_of(p_uf);
    l_item freight_item%ROWTYPE := item_of(p_id);
  BEGIN
    -- with its own decimal separator: an implicit conversion takes the session's, which the JVM's locale sets
    RETURN l_quote.uf || '=' || TO_CHAR(l_quote.value, 'TM9', 'NLS_NUMERIC_CHARACTERS=''.,''') || ', ' || l_item.id
      || '/' || l_item.uf;
  END describe;

  FUNCTION describe_crate(p_crate "Crate"%ROWTYPE) RETURN VARCHAR2 IS
  BEGIN
    RETURN p_crate.id || '/' || p_crate.uf;
  END describe_crate;

  FUNCTION crate_of(p_id NUMBER) RETURN "Crate"%ROWTYPE IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real crate_of');
  END crate_of;

  FUNCTION describe_box(p_box "Freight Box"%ROWTYPE) RETURN VARCHAR2 IS
  BEGIN
    RETURN p_box.id || '/' || p_box.uf;
  END describe_box;

  FUNCTION box_of(p_id NUMBER) RETURN "Freight Box"%ROWTYPE IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real box_of');
  END box_of;

  FUNCTION item_view_of(p_id NUMBER) RETURN freight_item_v%ROWTYPE IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real item_view_of');
  END item_view_of;

  FUNCTION parcel_of(p_id NUMBER) RETURN freight_parcel%ROWTYPE IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real parcel_of');
  END parcel_of;

  FUNCTION bundle_of(p_id NUMBER) RETURN freight_bundle%ROWTYPE IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real bundle_of');
  END bundle_of;

  FUNCTION route_of(p_name VARCHAR2) RETURN route_t IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real route_of');
  END route_of;

  FUNCTION stock_of(p_id NUMBER) RETURN stock_t IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20410, 'the real stock_of');
  END stock_of;
END freight_records;
/

-- scalars a stub returns directly: a BOOLEAN, a TIMESTAMP and a DATE; the real routines fail
CREATE OR REPLACE PACKAGE freight_scalars AS
  FUNCTION is_open(p_uf VARCHAR2) RETURN BOOLEAN;
  FUNCTION shipped_at(p_id NUMBER) RETURN TIMESTAMP;
  FUNCTION due_on(p_id NUMBER) RETURN DATE;
  -- calls is_open, as PL/SQL that uses a stub would
  FUNCTION status_of(p_uf VARCHAR2) RETURN VARCHAR2;
END freight_scalars;
/

CREATE OR REPLACE PACKAGE BODY freight_scalars AS
  FUNCTION is_open(p_uf VARCHAR2) RETURN BOOLEAN IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20420, 'the real is_open');
  END is_open;

  FUNCTION shipped_at(p_id NUMBER) RETURN TIMESTAMP IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20420, 'the real shipped_at');
  END shipped_at;

  FUNCTION due_on(p_id NUMBER) RETURN DATE IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20420, 'the real due_on');
  END due_on;

  FUNCTION status_of(p_uf VARCHAR2) RETURN VARCHAR2 IS
  BEGIN
    RETURN CASE WHEN is_open(p_uf) THEN 'open' WHEN NOT is_open(p_uf) THEN 'closed' ELSE 'unknown' END;
  END status_of;
END freight_scalars;
/

-- scalars a stub writes through the application's mapping: an enum, a UUID, a boolean as text or a number, dates
-- from java.util and java.sql, an Optional, NaN and infinities, and a converter; the real routines fail
CREATE OR REPLACE PACKAGE freight_types AS
  FUNCTION uf_of(p_id NUMBER) RETURN VARCHAR2;
  FUNCTION token_of(p_id NUMBER) RETURN VARCHAR2;
  FUNCTION active_yn(p_id NUMBER) RETURN VARCHAR2;
  FUNCTION active_num(p_id NUMBER) RETURN NUMBER;
  FUNCTION created_on(p_id NUMBER) RETURN DATE;
  FUNCTION stamped_at(p_id NUMBER) RETURN TIMESTAMP;
  FUNCTION note_of(p_id NUMBER) RETURN VARCHAR2;
  FUNCTION ratio_of(p_id NUMBER) RETURN BINARY_DOUBLE;
  FUNCTION ratio_f(p_id NUMBER) RETURN BINARY_FLOAT;
  FUNCTION code_of(p_id NUMBER) RETURN VARCHAR2;
  PROCEDURE load(p_id NUMBER, p_uf OUT VARCHAR2, p_active OUT VARCHAR2, p_created OUT DATE, p_code OUT VARCHAR2);
  -- calls uf_of and active_yn, as PL/SQL that uses a stub would
  FUNCTION describe(p_id NUMBER) RETURN VARCHAR2;
END freight_types;
/

CREATE OR REPLACE PACKAGE BODY freight_types AS
  FUNCTION uf_of(p_id NUMBER) RETURN VARCHAR2 IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20430, 'the real uf_of');
  END uf_of;

  FUNCTION token_of(p_id NUMBER) RETURN VARCHAR2 IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20430, 'the real token_of');
  END token_of;

  FUNCTION active_yn(p_id NUMBER) RETURN VARCHAR2 IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20430, 'the real active_yn');
  END active_yn;

  FUNCTION active_num(p_id NUMBER) RETURN NUMBER IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20430, 'the real active_num');
  END active_num;

  FUNCTION created_on(p_id NUMBER) RETURN DATE IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20430, 'the real created_on');
  END created_on;

  FUNCTION stamped_at(p_id NUMBER) RETURN TIMESTAMP IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20430, 'the real stamped_at');
  END stamped_at;

  FUNCTION note_of(p_id NUMBER) RETURN VARCHAR2 IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20430, 'the real note_of');
  END note_of;

  FUNCTION ratio_of(p_id NUMBER) RETURN BINARY_DOUBLE IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20430, 'the real ratio_of');
  END ratio_of;

  FUNCTION ratio_f(p_id NUMBER) RETURN BINARY_FLOAT IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20430, 'the real ratio_f');
  END ratio_f;

  FUNCTION code_of(p_id NUMBER) RETURN VARCHAR2 IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20430, 'the real code_of');
  END code_of;

  PROCEDURE load(p_id NUMBER, p_uf OUT VARCHAR2, p_active OUT VARCHAR2, p_created OUT DATE, p_code OUT VARCHAR2) IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20430, 'the real load');
  END load;

  FUNCTION describe(p_id NUMBER) RETURN VARCHAR2 IS
  BEGIN
    RETURN uf_of(p_id) || '/' || active_yn(p_id);
  END describe;
END freight_types;
/

-- time zones, intervals, binaries and a large CLOB, which a stub writes as PL/SQL; the real routines fail
CREATE OR REPLACE PACKAGE freight_extras AS
  FUNCTION departs_at(p_id NUMBER) RETURN TIMESTAMP WITH TIME ZONE;
  FUNCTION arrives_at(p_id NUMBER) RETURN TIMESTAMP WITH TIME ZONE;
  FUNCTION logged_at(p_id NUMBER) RETURN TIMESTAMP WITH LOCAL TIME ZONE;
  FUNCTION transit_of(p_id NUMBER) RETURN INTERVAL DAY TO SECOND;
  FUNCTION warranty_of(p_id NUMBER) RETURN INTERVAL YEAR TO MONTH;
  FUNCTION digest_of(p_id NUMBER) RETURN RAW;
  FUNCTION label_of(p_id NUMBER) RETURN BLOB;
  FUNCTION manifest_of(p_id NUMBER) RETURN CLOB;
  PROCEDURE track(p_id NUMBER, p_departs OUT TIMESTAMP WITH TIME ZONE, p_transit OUT INTERVAL DAY TO SECOND,
                  p_digest OUT RAW, p_manifest OUT CLOB);
  -- reads manifest_of, as PL/SQL that uses a stub would
  FUNCTION manifest_length(p_id NUMBER) RETURN NUMBER;
END freight_extras;
/

CREATE OR REPLACE PACKAGE BODY freight_extras AS
  FUNCTION departs_at(p_id NUMBER) RETURN TIMESTAMP WITH TIME ZONE IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20440, 'the real departs_at');
  END departs_at;

  FUNCTION arrives_at(p_id NUMBER) RETURN TIMESTAMP WITH TIME ZONE IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20440, 'the real arrives_at');
  END arrives_at;

  FUNCTION logged_at(p_id NUMBER) RETURN TIMESTAMP WITH LOCAL TIME ZONE IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20440, 'the real logged_at');
  END logged_at;

  FUNCTION transit_of(p_id NUMBER) RETURN INTERVAL DAY TO SECOND IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20440, 'the real transit_of');
  END transit_of;

  FUNCTION warranty_of(p_id NUMBER) RETURN INTERVAL YEAR TO MONTH IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20440, 'the real warranty_of');
  END warranty_of;

  FUNCTION digest_of(p_id NUMBER) RETURN RAW IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20440, 'the real digest_of');
  END digest_of;

  FUNCTION label_of(p_id NUMBER) RETURN BLOB IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20440, 'the real label_of');
  END label_of;

  FUNCTION manifest_of(p_id NUMBER) RETURN CLOB IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20440, 'the real manifest_of');
  END manifest_of;

  PROCEDURE track(p_id NUMBER, p_departs OUT TIMESTAMP WITH TIME ZONE, p_transit OUT INTERVAL DAY TO SECOND,
                  p_digest OUT RAW, p_manifest OUT CLOB) IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20440, 'the real track');
  END track;

  FUNCTION manifest_length(p_id NUMBER) RETURN NUMBER IS
  BEGIN
    RETURN DBMS_LOB.GETLENGTH(manifest_of(p_id));
  END manifest_length;
END freight_extras;
/

-- a routine per type of argument, which a stub matches by value and verify counts by value; the real routines fail
CREATE OR REPLACE PACKAGE freight_args AS
  FUNCTION takes_text(p_value VARCHAR2) RETURN NUMBER;
  FUNCTION takes_clob(p_value CLOB) RETURN NUMBER;
  FUNCTION takes_blob(p_value BLOB) RETURN NUMBER;
  FUNCTION takes_raw(p_value RAW) RETURN NUMBER;
  FUNCTION takes_tstz(p_value TIMESTAMP WITH TIME ZONE) RETURN NUMBER;
  FUNCTION takes_tsltz(p_value TIMESTAMP WITH LOCAL TIME ZONE) RETURN NUMBER;
  FUNCTION takes_days(p_value INTERVAL DAY TO SECOND) RETURN NUMBER;
  FUNCTION takes_months(p_value INTERVAL YEAR TO MONTH) RETURN NUMBER;
  FUNCTION takes_double(p_value BINARY_DOUBLE) RETURN NUMBER;
  FUNCTION takes_uf(p_value VARCHAR2) RETURN NUMBER;
  FUNCTION takes_token(p_value VARCHAR2) RETURN NUMBER;
  FUNCTION takes_flag(p_value VARCHAR2) RETURN NUMBER;
  FUNCTION takes_date(p_value DATE) RETURN NUMBER;
  FUNCTION takes_code(p_value VARCHAR2) RETURN NUMBER;
  FUNCTION takes_ts(p_value TIMESTAMP) RETURN NUMBER;
END freight_args;
/

CREATE OR REPLACE PACKAGE BODY freight_args AS
  FUNCTION takes_text(p_value VARCHAR2) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20450, 'real'); END;
  FUNCTION takes_clob(p_value CLOB) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20450, 'real'); END;
  FUNCTION takes_blob(p_value BLOB) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20450, 'real'); END;
  FUNCTION takes_raw(p_value RAW) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20450, 'real'); END;
  FUNCTION takes_tstz(p_value TIMESTAMP WITH TIME ZONE) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20450, 'real'); END;
  FUNCTION takes_tsltz(p_value TIMESTAMP WITH LOCAL TIME ZONE) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20450, 'real'); END;
  FUNCTION takes_days(p_value INTERVAL DAY TO SECOND) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20450, 'real'); END;
  FUNCTION takes_months(p_value INTERVAL YEAR TO MONTH) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20450, 'real'); END;
  FUNCTION takes_double(p_value BINARY_DOUBLE) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20450, 'real'); END;
  FUNCTION takes_uf(p_value VARCHAR2) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20450, 'real'); END;
  FUNCTION takes_token(p_value VARCHAR2) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20450, 'real'); END;
  FUNCTION takes_flag(p_value VARCHAR2) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20450, 'real'); END;
  FUNCTION takes_date(p_value DATE) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20450, 'real'); END;
  FUNCTION takes_code(p_value VARCHAR2) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20450, 'real'); END;
  FUNCTION takes_ts(p_value TIMESTAMP) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20450, 'real'); END;
END freight_args;
/

-- composites a stub returns, in the cases #69 lists: attributes and elements of time zones, binaries and LOBs,
-- collections declared in a package, and a collection of collections; the real routines fail
CREATE OR REPLACE TYPE freight_stamp_t AS OBJECT (
  id         NUMBER,
  departs_at TIMESTAMP WITH TIME ZONE,
  logged_at  TIMESTAMP WITH LOCAL TIME ZONE
)
/

CREATE OR REPLACE TYPE freight_payload_t AS OBJECT (
  id     NUMBER,
  digest RAW(16),
  doc    CLOB,
  image  BLOB
)
/

CREATE OR REPLACE TYPE freight_stamps_t AS TABLE OF TIMESTAMP WITH TIME ZONE
/

CREATE OR REPLACE TYPE freight_digests_t AS TABLE OF RAW(16)
/

CREATE OR REPLACE TYPE freight_matrix_t AS TABLE OF freight_tags_t
/

CREATE OR REPLACE PACKAGE freight_composites AS
  TYPE ufs_t IS TABLE OF VARCHAR2(2);
  TYPE codes_t IS VARRAY(5) OF NUMBER;
  TYPE items_t IS TABLE OF freight_item_t;

  FUNCTION stamp_of(p_id NUMBER) RETURN freight_stamp_t;
  FUNCTION payload_of(p_id NUMBER) RETURN freight_payload_t;
  FUNCTION stamps_of(p_id NUMBER) RETURN freight_stamps_t;
  FUNCTION digests_of(p_id NUMBER) RETURN freight_digests_t;
  FUNCTION matrix_of(p_id NUMBER) RETURN freight_matrix_t;
  FUNCTION ufs_of(p_id NUMBER) RETURN ufs_t;
  FUNCTION codes_of(p_id NUMBER) RETURN codes_t;
  FUNCTION items_of(p_id NUMBER) RETURN items_t;
END freight_composites;
/

CREATE OR REPLACE PACKAGE BODY freight_composites AS
  FUNCTION stamp_of(p_id NUMBER) RETURN freight_stamp_t IS BEGIN RAISE_APPLICATION_ERROR(-20460, 'real'); END;
  FUNCTION payload_of(p_id NUMBER) RETURN freight_payload_t IS BEGIN RAISE_APPLICATION_ERROR(-20460, 'real'); END;
  FUNCTION stamps_of(p_id NUMBER) RETURN freight_stamps_t IS BEGIN RAISE_APPLICATION_ERROR(-20460, 'real'); END;
  FUNCTION digests_of(p_id NUMBER) RETURN freight_digests_t IS BEGIN RAISE_APPLICATION_ERROR(-20460, 'real'); END;
  FUNCTION matrix_of(p_id NUMBER) RETURN freight_matrix_t IS BEGIN RAISE_APPLICATION_ERROR(-20460, 'real'); END;
  FUNCTION ufs_of(p_id NUMBER) RETURN ufs_t IS BEGIN RAISE_APPLICATION_ERROR(-20460, 'real'); END;
  FUNCTION codes_of(p_id NUMBER) RETURN codes_t IS BEGIN RAISE_APPLICATION_ERROR(-20460, 'real'); END;
  FUNCTION items_of(p_id NUMBER) RETURN items_t IS BEGIN RAISE_APPLICATION_ERROR(-20460, 'real'); END;
END freight_composites;
/

-- an object type with a BOOLEAN attribute, which only Oracle 23ai takes in SQL types
BEGIN
  IF DBMS_DB_VERSION.VERSION >= 23 THEN
    EXECUTE IMMEDIATE 'CREATE OR REPLACE TYPE freight_flag_t AS OBJECT (id NUMBER, active BOOLEAN)';
    EXECUTE IMMEDIATE 'CREATE OR REPLACE PACKAGE freight_flags AS FUNCTION flag_of(p_id NUMBER) RETURN freight_flag_t;'
      || ' END freight_flags;';
    EXECUTE IMMEDIATE 'CREATE OR REPLACE PACKAGE BODY freight_flags AS FUNCTION flag_of(p_id NUMBER) RETURN'
      || ' freight_flag_t IS BEGIN RAISE_APPLICATION_ERROR(-20460, ''real''); END; END freight_flags;';
  END IF;
END;
/

-- composites whose quoted names hold a dot, which a name split on every dot would cut in two: a table, an object type,
-- a collection, a package RECORD and a collection of rows, and a package whose name holds a dot; the real routines
-- fail
CREATE TABLE "Dot.Crate" (ID NUMBER, NAME VARCHAR2(20))
/

CREATE OR REPLACE TYPE "Dot.Crate_T" AS OBJECT (ID NUMBER, NAME VARCHAR2(20))
/

CREATE OR REPLACE TYPE "Dot.Crates" AS TABLE OF "Dot.Crate_T"
/

-- an object type and a type of a package that the driver gives the same name, PENITENT_IT_MOCKS.Twin.Box_T
CREATE OR REPLACE TYPE "Twin.Box_T" AS OBJECT (ID NUMBER, NAME VARCHAR2(20))
/

CREATE OR REPLACE PACKAGE "Twin" AS
  TYPE "Box_T" IS RECORD (ID NUMBER, NAME VARCHAR2(20));
END "Twin";
/

CREATE OR REPLACE PACKAGE freight_dots AS
  TYPE "Dot.Rec" IS RECORD (ID NUMBER, NAME VARCHAR2(20));
  TYPE "Dot.Rows" IS TABLE OF "Dot.Crate"%ROWTYPE;

  FUNCTION row_of(p_id NUMBER) RETURN "Dot.Crate"%ROWTYPE;
  FUNCTION object_of(p_id NUMBER) RETURN "Dot.Crate_T";
  FUNCTION objects_of(p_id NUMBER) RETURN "Dot.Crates";
  FUNCTION record_of(p_id NUMBER) RETURN "Dot.Rec";
  FUNCTION rows_of(p_id NUMBER) RETURN "Dot.Rows";
  FUNCTION name_of(p_crate "Dot.Crate_T") RETURN VARCHAR2;
  FUNCTION twin_of(p_id NUMBER) RETURN "Twin.Box_T";
END freight_dots;
/

CREATE OR REPLACE PACKAGE BODY freight_dots AS
  FUNCTION row_of(p_id NUMBER) RETURN "Dot.Crate"%ROWTYPE IS BEGIN RAISE_APPLICATION_ERROR(-20460, 'real'); END;
  FUNCTION object_of(p_id NUMBER) RETURN "Dot.Crate_T" IS BEGIN RAISE_APPLICATION_ERROR(-20460, 'real'); END;
  FUNCTION objects_of(p_id NUMBER) RETURN "Dot.Crates" IS BEGIN RAISE_APPLICATION_ERROR(-20460, 'real'); END;
  FUNCTION record_of(p_id NUMBER) RETURN "Dot.Rec" IS BEGIN RAISE_APPLICATION_ERROR(-20460, 'real'); END;
  FUNCTION rows_of(p_id NUMBER) RETURN "Dot.Rows" IS BEGIN RAISE_APPLICATION_ERROR(-20460, 'real'); END;
  FUNCTION name_of(p_crate "Dot.Crate_T") RETURN VARCHAR2 IS BEGIN RAISE_APPLICATION_ERROR(-20460, 'real'); END;
  FUNCTION twin_of(p_id NUMBER) RETURN "Twin.Box_T" IS BEGIN RAISE_APPLICATION_ERROR(-20460, 'real'); END;
END freight_dots;
/

CREATE OR REPLACE PACKAGE "Freight.Dots" AS
  TYPE item_rec IS RECORD (ID NUMBER, NAME VARCHAR2(20));

  FUNCTION item_of(p_id NUMBER) RETURN item_rec;
END "Freight.Dots";
/

CREATE OR REPLACE PACKAGE BODY "Freight.Dots" AS
  FUNCTION item_of(p_id NUMBER) RETURN item_rec IS BEGIN RAISE_APPLICATION_ERROR(-20460, 'real'); END;
END "Freight.Dots";
/

-- Oracle's JSON type, from 21c on (#133): a function and a procedure with JSON, whose real code fails, and a function
-- that calls the first from PL/SQL. Created only where the type exists; the version is checked rather than an error
-- caught, so that a mistake in the DDL still fails here.
BEGIN
  IF DBMS_DB_VERSION.VERSION >= 21 THEN
    EXECUTE IMMEDIATE q'[
      CREATE OR REPLACE PACKAGE freight_docs AS
        FUNCTION quote_of(p_order JSON) RETURN JSON;
        PROCEDURE label_of(p_order JSON, p_label OUT JSON);
        PROCEDURE wrap_doc(p_doc IN OUT JSON);
        FUNCTION describe_quote(p_order JSON) RETURN VARCHAR2;
        FUNCTION list_of(p_items JSON) RETURN JSON;
      END freight_docs;]';
    EXECUTE IMMEDIATE q'[
      CREATE OR REPLACE PACKAGE BODY freight_docs AS
        FUNCTION quote_of(p_order JSON) RETURN JSON IS
        BEGIN
          RAISE_APPLICATION_ERROR(-20470, 'the real quote_of');
        END quote_of;
        PROCEDURE label_of(p_order JSON, p_label OUT JSON) IS
        BEGIN
          RAISE_APPLICATION_ERROR(-20470, 'the real label_of');
        END label_of;
        PROCEDURE wrap_doc(p_doc IN OUT JSON) IS
        BEGIN
          RAISE_APPLICATION_ERROR(-20470, 'the real wrap_doc');
        END wrap_doc;
        FUNCTION describe_quote(p_order JSON) RETURN VARCHAR2 IS
        BEGIN
          RETURN JSON_SERIALIZE(quote_of(p_order));
        END describe_quote;
        FUNCTION list_of(p_items JSON) RETURN JSON IS
        BEGIN
          RAISE_APPLICATION_ERROR(-20470, 'the real list_of');
        END list_of;
      END freight_docs;]';
  END IF;
END;
/

-- procedures with IN OUT parameters, which a stub matches by the value that came in and sets with out(value) or
-- inOut(cameIn, goesOut), and verify counts by the value that came in; beside them, a pure OUT and an IN, and a
-- PLS_INTEGER and a NATURALN, which Penitent passes through a PLS_INTEGER variable (#484, #488). The real
-- procedures fail
CREATE OR REPLACE PACKAGE freight_stamps AS
  PROCEDURE stamp(p_text IN OUT VARCHAR2);
  PROCEDURE stamp_note(p_note IN OUT CLOB);
  PROCEDURE stamp_item(p_item IN OUT freight_item_t);
  PROCEDURE stamp_both(p_code VARCHAR2, p_text IN OUT VARCHAR2, p_label OUT VARCHAR2);
  PROCEDURE count_up(p_count IN OUT PLS_INTEGER);
  PROCEDURE count_up_n(p_count IN OUT NATURALN);
END freight_stamps;
/

CREATE OR REPLACE PACKAGE BODY freight_stamps AS
  PROCEDURE stamp(p_text IN OUT VARCHAR2) IS BEGIN RAISE_APPLICATION_ERROR(-20480, 'the real stamp'); END;
  PROCEDURE stamp_note(p_note IN OUT CLOB) IS BEGIN RAISE_APPLICATION_ERROR(-20480, 'the real stamp_note'); END;
  PROCEDURE stamp_item(p_item IN OUT freight_item_t) IS BEGIN RAISE_APPLICATION_ERROR(-20480, 'the real stamp_item'); END;
  PROCEDURE stamp_both(p_code VARCHAR2, p_text IN OUT VARCHAR2, p_label OUT VARCHAR2) IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20480, 'the real stamp_both');
  END;
  PROCEDURE count_up(p_count IN OUT PLS_INTEGER) IS BEGIN RAISE_APPLICATION_ERROR(-20480, 'the real count_up'); END;
  PROCEDURE count_up_n(p_count IN OUT NATURALN) IS BEGIN RAISE_APPLICATION_ERROR(-20480, 'the real count_up_n'); END;
END freight_stamps;
/

-- routines that take an object type, which a stub matches by value and verify counts by value (#259); the real
-- routines fail. freight_composite_calls calls them from PL/SQL
-- a nested table of national text
CREATE OR REPLACE TYPE freight_names_t AS TABLE OF NVARCHAR2(20)
/

-- an object type that is not final, whose value may be of a subtype, which the mocks do not write so far
CREATE OR REPLACE TYPE freight_base_t AS OBJECT (id NUMBER) NOT FINAL
/

-- an object type with an attribute of each other scalar type an object type takes, beside those above
CREATE OR REPLACE TYPE freight_measure_t AS OBJECT (
  id     NUMBER,
  amount NUMBER(10,2),
  days   INTERVAL DAY(3) TO SECOND(6),
  months INTERVAL YEAR(3) TO MONTH,
  weight BINARY_DOUBLE,
  ratio  BINARY_FLOAT,
  code   CHAR(3),
  name   NVARCHAR2(20),
  note   NCLOB
)
/

CREATE OR REPLACE PACKAGE freight_composite_args AS
  FUNCTION takes_item(p_item freight_item_t) RETURN NUMBER;
  FUNCTION takes_item_and_uf(p_item freight_item_t, p_uf VARCHAR2) RETURN NUMBER;
  FUNCTION takes_event(p_event freight_event_t) RETURN NUMBER;
  FUNCTION takes_stamp(p_stamp freight_stamp_t) RETURN NUMBER;
  FUNCTION takes_payload(p_payload freight_payload_t) RETURN NUMBER;
  FUNCTION takes_measure(p_measure freight_measure_t) RETURN NUMBER;
  FUNCTION takes_shipment(p_shipment freight_shipment_t) RETURN NUMBER;
  FUNCTION takes_items(p_items freight_item_list_t) RETURN NUMBER;
  FUNCTION takes_tags(p_tags freight_tags_t) RETURN NUMBER;
  FUNCTION takes_codes(p_codes freight_codes_v) RETURN NUMBER;
  FUNCTION takes_matrix(p_matrix freight_matrix_t) RETURN NUMBER;
  FUNCTION takes_stamps(p_stamps freight_stamps_t) RETURN NUMBER;
  FUNCTION takes_base(p_base freight_base_t) RETURN NUMBER;
  FUNCTION takes_names(p_names freight_names_t) RETURN NUMBER;
END freight_composite_args;
/

CREATE OR REPLACE PACKAGE BODY freight_composite_args AS
  FUNCTION takes_item(p_item freight_item_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20490, 'real'); END;
  FUNCTION takes_item_and_uf(p_item freight_item_t, p_uf VARCHAR2) RETURN NUMBER IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20490, 'real');
  END;
  FUNCTION takes_event(p_event freight_event_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20490, 'real'); END;
  FUNCTION takes_stamp(p_stamp freight_stamp_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20490, 'real'); END;
  FUNCTION takes_payload(p_payload freight_payload_t) RETURN NUMBER IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20490, 'real');
  END;
  FUNCTION takes_measure(p_measure freight_measure_t) RETURN NUMBER IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20490, 'real');
  END;
  FUNCTION takes_shipment(p_shipment freight_shipment_t) RETURN NUMBER IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20490, 'real');
  END;
  FUNCTION takes_items(p_items freight_item_list_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20490, 'real'); END;
  FUNCTION takes_tags(p_tags freight_tags_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20490, 'real'); END;
  FUNCTION takes_codes(p_codes freight_codes_v) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20490, 'real'); END;
  FUNCTION takes_matrix(p_matrix freight_matrix_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20490, 'real'); END;
  FUNCTION takes_stamps(p_stamps freight_stamps_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20490, 'real'); END;
  FUNCTION takes_base(p_base freight_base_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20490, 'real'); END;
  FUNCTION takes_names(p_names freight_names_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20490, 'real'); END;
END freight_composite_args;
/

-- an object type with a BOOLEAN attribute as an argument, where Oracle 23ai has the type
BEGIN
  IF DBMS_DB_VERSION.VERSION >= 23 THEN
    EXECUTE IMMEDIATE 'CREATE OR REPLACE PACKAGE freight_flag_args AS FUNCTION takes_flag(p_flag freight_flag_t)'
      || ' RETURN NUMBER; END freight_flag_args;';
    EXECUTE IMMEDIATE 'CREATE OR REPLACE PACKAGE BODY freight_flag_args AS FUNCTION takes_flag(p_flag freight_flag_t)'
      || ' RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20490, ''real''); END; END freight_flag_args;';
  END IF;
END;
/

CREATE OR REPLACE PACKAGE freight_composite_calls AS
  FUNCTION item_from_plsql(p_id NUMBER, p_uf VARCHAR2) RETURN NUMBER;
  FUNCTION null_item_from_plsql RETURN NUMBER;
  FUNCTION sparse_items_from_plsql RETURN NUMBER;
  FUNCTION event_from_plsql(p_id NUMBER) RETURN NUMBER;
  FUNCTION shipment_from_plsql(p_code VARCHAR2) RETURN NUMBER;
END freight_composite_calls;
/

CREATE OR REPLACE PACKAGE BODY freight_composite_calls AS
  FUNCTION item_from_plsql(p_id NUMBER, p_uf VARCHAR2) RETURN NUMBER IS
  BEGIN
    RETURN freight_composite_args.takes_item(freight_item_t(p_id, p_uf));
  END item_from_plsql;

  FUNCTION null_item_from_plsql RETURN NUMBER IS
    l_item freight_item_t;
  BEGIN
    RETURN freight_composite_args.takes_item(l_item);
  END null_item_from_plsql;

  -- a nested table with a gap, which Java cannot send: (1, SP), (3, RJ) once the second is deleted
  FUNCTION sparse_items_from_plsql RETURN NUMBER IS
    l_items freight_item_list_t := freight_item_list_t(freight_item_t(1, 'SP'), freight_item_t(2, 'CE'),
      freight_item_t(3, 'RJ'));
  BEGIN
    l_items.DELETE(2);
    RETURN freight_composite_args.takes_items(l_items);
  END sparse_items_from_plsql;

  -- what a test cannot predict, filled in PL/SQL: the moment of the call (#322)
  FUNCTION event_from_plsql(p_id NUMBER) RETURN NUMBER IS
  BEGIN
    RETURN freight_composite_args.takes_event(freight_event_t(p_id, SYSDATE, SYSTIMESTAMP));
  END event_from_plsql;

  -- a shipment whose item, items and tags PL/SQL fills, the UF of each item from the moment of the call (#322)
  FUNCTION shipment_from_plsql(p_code VARCHAR2) RETURN NUMBER IS
    l_uf VARCHAR2(2) := TO_CHAR(SYSTIMESTAMP, 'FF2');
  BEGIN
    RETURN freight_composite_args.takes_shipment(freight_shipment_t(p_code, freight_item_t(1, l_uf),
      freight_item_list_t(freight_item_t(1, l_uf), freight_item_t(2, l_uf)), freight_tags_t(l_uf),
      freight_codes_v(1, 2)));
  END shipment_from_plsql;
END freight_composite_calls;
/

-- routines that take a record, a %ROWTYPE and collections of a package, which a stub matches by value and verify
-- counts by value (#259), and an INDEX BY, which Java does not send; the real routines fail. freight_record_calls
-- calls them from PL/SQL
CREATE OR REPLACE PACKAGE freight_record_args AS
  FUNCTION takes_quote(p_quote freight_records.quote_t) RETURN NUMBER;
  FUNCTION takes_leg(p_leg freight_records.leg_t) RETURN NUMBER;
  FUNCTION takes_row(p_row freight_item%ROWTYPE) RETURN NUMBER;
  FUNCTION takes_parcel(p_parcel freight_parcel%ROWTYPE) RETURN NUMBER;
  FUNCTION takes_stock(p_stock freight_records.stock_t) RETURN NUMBER;
  FUNCTION takes_quotes(p_quotes freight_records.quotes_t) RETURN NUMBER;
  FUNCTION takes_quotes_by_index(p_quotes freight_records.quotes_by_index_t) RETURN NUMBER;
  FUNCTION takes_ufs(p_ufs freight_records.ufs_t) RETURN NUMBER;
  FUNCTION takes_rows(p_rows freights.freight_rows_t) RETURN NUMBER;
  FUNCTION takes_items(p_items freight_composites.items_t) RETURN NUMBER;
  FUNCTION takes_codes(p_codes freight_composites.codes_t) RETURN NUMBER;
  -- a cursor, which Java does not send either (#358)
  FUNCTION takes_cursor(p_rows SYS_REFCURSOR) RETURN NUMBER;
  PROCEDURE changes_cursor(p_rows IN OUT SYS_REFCURSOR);
END freight_record_args;
/

CREATE OR REPLACE PACKAGE BODY freight_record_args AS
  FUNCTION takes_quote(p_quote freight_records.quote_t) RETURN NUMBER IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20495, 'real');
  END;
  FUNCTION takes_leg(p_leg freight_records.leg_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20495, 'real'); END;
  FUNCTION takes_row(p_row freight_item%ROWTYPE) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20495, 'real'); END;
  FUNCTION takes_parcel(p_parcel freight_parcel%ROWTYPE) RETURN NUMBER IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20495, 'real');
  END;
  FUNCTION takes_stock(p_stock freight_records.stock_t) RETURN NUMBER IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20495, 'real');
  END;
  FUNCTION takes_quotes(p_quotes freight_records.quotes_t) RETURN NUMBER IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20495, 'real');
  END;
  FUNCTION takes_quotes_by_index(p_quotes freight_records.quotes_by_index_t) RETURN NUMBER IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20495, 'real');
  END;
  FUNCTION takes_ufs(p_ufs freight_records.ufs_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20495, 'real'); END;
  FUNCTION takes_rows(p_rows freights.freight_rows_t) RETURN NUMBER IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20495, 'real');
  END;
  FUNCTION takes_items(p_items freight_composites.items_t) RETURN NUMBER IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20495, 'real');
  END;
  FUNCTION takes_codes(p_codes freight_composites.codes_t) RETURN NUMBER IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20495, 'real');
  END;
  FUNCTION takes_cursor(p_rows SYS_REFCURSOR) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20495, 'real'); END;
  PROCEDURE changes_cursor(p_rows IN OUT SYS_REFCURSOR) IS BEGIN RAISE_APPLICATION_ERROR(-20495, 'real'); END;
END freight_record_args;
/

-- routines that hand back a cursor, weak and strong, which a stub cannot write yet (#63, #421)
CREATE OR REPLACE PACKAGE freight_cursors AS
  TYPE quote_t IS RECORD (value NUMBER, uf VARCHAR2(2));
  TYPE quotes_cursor_t IS REF CURSOR RETURN quote_t;
  FUNCTION quotes(p_uf VARCHAR2) RETURN SYS_REFCURSOR;
  FUNCTION typed_quotes(p_uf VARCHAR2) RETURN quotes_cursor_t;
  PROCEDURE find_quotes(p_uf VARCHAR2, p_rows OUT SYS_REFCURSOR);
END freight_cursors;
/

CREATE OR REPLACE PACKAGE BODY freight_cursors AS
  FUNCTION quotes(p_uf VARCHAR2) RETURN SYS_REFCURSOR IS
    c SYS_REFCURSOR;
  BEGIN
    OPEN c FOR SELECT 10 AS value, p_uf AS uf FROM dual;
    RETURN c;
  END;
  FUNCTION typed_quotes(p_uf VARCHAR2) RETURN quotes_cursor_t IS
    c quotes_cursor_t;
  BEGIN
    OPEN c FOR SELECT 10 AS value, p_uf AS uf FROM dual;
    RETURN c;
  END;
  PROCEDURE find_quotes(p_uf VARCHAR2, p_rows OUT SYS_REFCURSOR) IS
  BEGIN
    p_rows := quotes(p_uf);
  END;
END freight_cursors;
/

-- a table of FREIGHT_ITEM's columns, whose name comes first, which FREIGHT_ALIKE_ARGS depends on too: before 18c, as
-- on Oracle 12.2, the dictionary does not name the table of a %ROWTYPE argument, and the core names this one, of the
-- same shape, for FREIGHT_ITEM's; the real routine fails (#351)
CREATE TABLE freight_alike_item (
  id NUMBER PRIMARY KEY,
  uf VARCHAR2(2)
)
/

CREATE OR REPLACE PACKAGE freight_alike_args AS
  TYPE alike_rows_t IS TABLE OF freight_alike_item%ROWTYPE;
  FUNCTION takes_row(p_row freight_item%ROWTYPE) RETURN NUMBER;
END freight_alike_args;
/

CREATE OR REPLACE PACKAGE BODY freight_alike_args AS
  FUNCTION takes_row(p_row freight_item%ROWTYPE) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20495, 'real'); END;
END freight_alike_args;
/

-- a cursor's %ROWTYPE, of columns no table has, which a stub returns, sets as OUT and matches by value: the driver
-- binds it as FREIGHT_CURSOR_ARGS.ITEM_NOTES%ROWTYPE; before 18c, the core finds the cursor by its shape (#350). The
-- real routines fail
CREATE OR REPLACE PACKAGE freight_cursor_args AS
  CURSOR item_notes IS SELECT id, uf, CAST(NULL AS VARCHAR2(10)) AS note FROM freight_item;
  FUNCTION row_of(p_id NUMBER) RETURN item_notes%ROWTYPE;
  PROCEDURE load_row(p_id NUMBER, p_row OUT item_notes%ROWTYPE);
  FUNCTION takes_row(p_row item_notes%ROWTYPE) RETURN NUMBER;
END freight_cursor_args;
/

CREATE OR REPLACE PACKAGE BODY freight_cursor_args AS
  FUNCTION row_of(p_id NUMBER) RETURN item_notes%ROWTYPE IS BEGIN RAISE_APPLICATION_ERROR(-20495, 'real'); END;
  PROCEDURE load_row(p_id NUMBER, p_row OUT item_notes%ROWTYPE) IS BEGIN RAISE_APPLICATION_ERROR(-20495, 'real'); END;
  FUNCTION takes_row(p_row item_notes%ROWTYPE) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20495, 'real'); END;
END freight_cursor_args;
/

-- a cursor's %ROWTYPE beside a cursor of the same bare types, another scale and fraction, read first (#429): before
-- 18c, the core binds it as the cursor whose types are its exactly, so a stub's NUMBER(10,2) and TIMESTAMP(6) come
-- and go whole. The real routines fail
CREATE TABLE freight_exact_src (a_amount NUMBER(10), b_amount NUMBER(10,2), a_placed TIMESTAMP(0), b_placed TIMESTAMP(6))
/

CREATE OR REPLACE PACKAGE freight_exact_args AS
  CURSOR a_rows IS SELECT a_amount AS amount, a_placed AS placed FROM freight_exact_src;
  CURSOR b_rows IS SELECT b_amount AS amount, b_placed AS placed FROM freight_exact_src;
  FUNCTION row_of(p_id NUMBER) RETURN b_rows%ROWTYPE;
  PROCEDURE load_row(p_id NUMBER, p_row OUT b_rows%ROWTYPE);
  FUNCTION takes_row(p_row b_rows%ROWTYPE) RETURN NUMBER;
END freight_exact_args;
/

CREATE OR REPLACE PACKAGE BODY freight_exact_args AS
  FUNCTION row_of(p_id NUMBER) RETURN b_rows%ROWTYPE IS BEGIN RAISE_APPLICATION_ERROR(-20495, 'real'); END;
  PROCEDURE load_row(p_id NUMBER, p_row OUT b_rows%ROWTYPE) IS BEGIN RAISE_APPLICATION_ERROR(-20495, 'real'); END;
  FUNCTION takes_row(p_row b_rows%ROWTYPE) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20495, 'real'); END;
END freight_exact_args;
/

-- a cursor's %ROWTYPE of another package, FREIGHT_CURSOR_ARGS.ITEM_NOTES, which a stub returns, sets as OUT and
-- matches by value (#382): before 18c, the core finds it among the cursors of the packages the spec depends on, and
-- names its columns as the argument's fields. The real routines fail
CREATE OR REPLACE PACKAGE freight_other_cursor_args AS
  FUNCTION row_of(p_id NUMBER) RETURN freight_cursor_args.item_notes%ROWTYPE;
  PROCEDURE load_row(p_id NUMBER, p_row OUT freight_cursor_args.item_notes%ROWTYPE);
  FUNCTION takes_row(p_row freight_cursor_args.item_notes%ROWTYPE) RETURN NUMBER;
END freight_other_cursor_args;
/

CREATE OR REPLACE PACKAGE BODY freight_other_cursor_args AS
  FUNCTION row_of(p_id NUMBER) RETURN freight_cursor_args.item_notes%ROWTYPE IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20495, 'real');
  END;
  PROCEDURE load_row(p_id NUMBER, p_row OUT freight_cursor_args.item_notes%ROWTYPE) IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20495, 'real');
  END;
  FUNCTION takes_row(p_row freight_cursor_args.item_notes%ROWTYPE) RETURN NUMBER IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20495, 'real');
  END;
END freight_other_cursor_args;
/

CREATE OR REPLACE PACKAGE freight_record_calls AS
  FUNCTION quote_from_plsql(p_uf VARCHAR2, p_value NUMBER) RETURN NUMBER;
END freight_record_calls;
/

CREATE OR REPLACE PACKAGE BODY freight_record_calls AS
  FUNCTION quote_from_plsql(p_uf VARCHAR2, p_value NUMBER) RETURN NUMBER IS
    l_quote freight_records.quote_t;
  BEGIN
    l_quote.uf := p_uf;
    l_quote.value := p_value;
    RETURN freight_record_args.takes_quote(l_quote);
  END quote_from_plsql;
END freight_record_calls;
/

-- JSON kept as text, as on 19c, which a method declares as PlsqlJson (#325): a function of VARCHAR2, one of CLOB, one
-- of NVARCHAR2 and a procedure with an IN OUT VARCHAR2; the real routines fail
CREATE OR REPLACE PACKAGE freight_json_text AS
  FUNCTION quote_text(p_order VARCHAR2) RETURN VARCHAR2;
  FUNCTION quote_clob(p_order CLOB) RETURN CLOB;
  FUNCTION quote_national(p_order NVARCHAR2) RETURN NVARCHAR2;
  PROCEDURE wrap_text(p_doc IN OUT VARCHAR2);
END freight_json_text;
/

CREATE OR REPLACE PACKAGE BODY freight_json_text AS
  FUNCTION quote_text(p_order VARCHAR2) RETURN VARCHAR2 IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20490, 'the real quote_text');
  END quote_text;
  FUNCTION quote_clob(p_order CLOB) RETURN CLOB IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20490, 'the real quote_clob');
  END quote_clob;
  FUNCTION quote_national(p_order NVARCHAR2) RETURN NVARCHAR2 IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20490, 'the real quote_national');
  END quote_national;
  PROCEDURE wrap_text(p_doc IN OUT VARCHAR2) IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20490, 'the real wrap_text');
  END wrap_text;
END freight_json_text;
/

-- a package with state, for a stub made after the test used it (#57): open_batch keeps a batch that add_item reads,
-- and quote is the routine a test stubs
CREATE OR REPLACE PACKAGE freight_batch AS
  PROCEDURE open_batch(p_id NUMBER);
  FUNCTION add_item(p_uf VARCHAR2) RETURN NUMBER;
  FUNCTION quote(p_uf VARCHAR2) RETURN NUMBER;
END freight_batch;
/

CREATE OR REPLACE PACKAGE BODY freight_batch AS
  g_batch NUMBER;

  PROCEDURE open_batch(p_id NUMBER) IS
  BEGIN
    g_batch := p_id;
  END open_batch;

  FUNCTION add_item(p_uf VARCHAR2) RETURN NUMBER IS
  BEGIN
    IF g_batch IS NULL THEN
      RAISE_APPLICATION_ERROR(-20057, 'no batch open');
    END IF;
    RETURN g_batch;
  END add_item;

  FUNCTION quote(p_uf VARCHAR2) RETURN NUMBER IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20058, 'the real quote');
  END quote;
END freight_batch;
/

-- two tables of the same columns, in the same order, of the same types, and a package that takes a row of each: on
-- Oracle 12.2, whose dictionary does not name a %ROWTYPE argument's table, both bind as the first by owner and name,
-- FREIGHT_ITEM, which makes the same call (#351)
CREATE TABLE freight_item_archive (
  id NUMBER PRIMARY KEY,
  uf VARCHAR2(2)
)
/

CREATE OR REPLACE PACKAGE freight_archive AS
  FUNCTION describe(p_row freight_item%ROWTYPE) RETURN VARCHAR2;
  FUNCTION describe_archived(p_row freight_item_archive%ROWTYPE) RETURN VARCHAR2;
END freight_archive;
/

CREATE OR REPLACE PACKAGE BODY freight_archive AS
  FUNCTION describe(p_row freight_item%ROWTYPE) RETURN VARCHAR2 IS
  BEGIN
    RETURN p_row.id || '/' || p_row.uf;
  END describe;

  FUNCTION describe_archived(p_row freight_item_archive%ROWTYPE) RETURN VARCHAR2 IS
  BEGIN
    RETURN 'archived ' || p_row.id || '/' || p_row.uf;
  END describe_archived;
END freight_archive;
/

-- national text in each composite a stub writes, which a database whose character set is not Unicode cannot hold
-- outside a national literal (#397): an object type, a nested table, a RECORD, an INDEX BY, returned, as the core
-- sends none, and a %ROWTYPE. The real routines fail
CREATE OR REPLACE TYPE freight_label_t AS OBJECT (
  id   NUMBER,
  name NVARCHAR2(20),
  code NCHAR(4),
  note NCLOB
)
/

CREATE OR REPLACE TYPE freight_label_list_t AS TABLE OF NVARCHAR2(20)
/

CREATE TABLE freight_label (
  id   NUMBER PRIMARY KEY,
  name NVARCHAR2(20)
)
/

CREATE OR REPLACE PACKAGE freight_labels AS
  TYPE label_rec IS RECORD (id NUMBER, name NVARCHAR2(20), code NCHAR(4));
  TYPE label_map IS TABLE OF NVARCHAR2(20) INDEX BY PLS_INTEGER;
  FUNCTION object_id(p_label freight_label_t) RETURN NUMBER;
  FUNCTION object_of(p_id NUMBER) RETURN freight_label_t;
  FUNCTION list_count(p_names freight_label_list_t) RETURN NUMBER;
  FUNCTION list_of(p_id NUMBER) RETURN freight_label_list_t;
  FUNCTION record_id(p_label label_rec) RETURN NUMBER;
  FUNCTION record_of(p_id NUMBER) RETURN label_rec;
  FUNCTION map_of(p_id NUMBER) RETURN label_map;
  FUNCTION row_id(p_label freight_label%ROWTYPE) RETURN NUMBER;
  FUNCTION row_of(p_id NUMBER) RETURN freight_label%ROWTYPE;
END freight_labels;
/

CREATE OR REPLACE PACKAGE BODY freight_labels AS
  FUNCTION object_id(p_label freight_label_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20490, 'real'); END;
  FUNCTION object_of(p_id NUMBER) RETURN freight_label_t IS BEGIN RAISE_APPLICATION_ERROR(-20490, 'real'); END;
  FUNCTION list_count(p_names freight_label_list_t) RETURN NUMBER IS
  BEGIN
    RAISE_APPLICATION_ERROR(-20490, 'real');
  END;
  FUNCTION list_of(p_id NUMBER) RETURN freight_label_list_t IS BEGIN RAISE_APPLICATION_ERROR(-20490, 'real'); END;
  FUNCTION record_id(p_label label_rec) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20490, 'real'); END;
  FUNCTION record_of(p_id NUMBER) RETURN label_rec IS BEGIN RAISE_APPLICATION_ERROR(-20490, 'real'); END;
  FUNCTION map_of(p_id NUMBER) RETURN label_map IS BEGIN RAISE_APPLICATION_ERROR(-20490, 'real'); END;
  FUNCTION row_id(p_label freight_label%ROWTYPE) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20490, 'real'); END;
  FUNCTION row_of(p_id NUMBER) RETURN freight_label%ROWTYPE IS BEGIN RAISE_APPLICATION_ERROR(-20490, 'real'); END;
END freight_labels;
/

-- a RECORD with a NOT NULL field (#436), which a stub returns and matches; the real routines fail
CREATE OR REPLACE PACKAGE freight_not_null AS
  TYPE opts_t IS RECORD (delay NUMBER NOT NULL := 0, note VARCHAR2(10));
  FUNCTION opts_of(p_uf VARCHAR2) RETURN opts_t;
  FUNCTION takes_opts(p_opts opts_t) RETURN NUMBER;
END freight_not_null;
/

CREATE OR REPLACE PACKAGE BODY freight_not_null AS
  FUNCTION opts_of(p_uf VARCHAR2) RETURN opts_t IS BEGIN RAISE_APPLICATION_ERROR(-20450, 'real'); END;
  FUNCTION takes_opts(p_opts opts_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20450, 'real'); END;
END freight_not_null;
/

-- a collection of collections as an attribute (#612): of an object type, of a package RECORD, and one whose innermost
-- elements are object types; the real routines fail
CREATE OR REPLACE TYPE freight_grid_t AS OBJECT (id NUMBER, cells freight_matrix_t)
/

CREATE OR REPLACE TYPE freight_item_grid_t AS TABLE OF freight_item_list_t
/

CREATE OR REPLACE TYPE freight_lot_t AS OBJECT (id NUMBER, items freight_item_grid_t)
/

CREATE OR REPLACE PACKAGE freight_grids AS
  TYPE report_t IS RECORD (title VARCHAR2(20), cells freight_matrix_t);

  FUNCTION grid_of(p_id NUMBER) RETURN freight_grid_t;
  PROCEDURE load_grid(p_id NUMBER, p_grid OUT freight_grid_t);
  FUNCTION report_of(p_id NUMBER) RETURN report_t;
  FUNCTION lot_of(p_id NUMBER) RETURN freight_lot_t;
  FUNCTION takes_grid(p_grid freight_grid_t) RETURN NUMBER;
  FUNCTION takes_report(p_report report_t) RETURN NUMBER;
END freight_grids;
/

CREATE OR REPLACE PACKAGE BODY freight_grids AS
  FUNCTION grid_of(p_id NUMBER) RETURN freight_grid_t IS BEGIN RAISE_APPLICATION_ERROR(-20612, 'real'); END;
  PROCEDURE load_grid(p_id NUMBER, p_grid OUT freight_grid_t) IS BEGIN RAISE_APPLICATION_ERROR(-20612, 'real'); END;
  FUNCTION report_of(p_id NUMBER) RETURN report_t IS BEGIN RAISE_APPLICATION_ERROR(-20612, 'real'); END;
  FUNCTION lot_of(p_id NUMBER) RETURN freight_lot_t IS BEGIN RAISE_APPLICATION_ERROR(-20612, 'real'); END;
  FUNCTION takes_grid(p_grid freight_grid_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20612, 'real'); END;
  FUNCTION takes_report(p_report report_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20612, 'real'); END;
END freight_grids;
/

-- a collection of collections whose innermost elements are a package RECORD and a %ROWTYPE (#612), returned, matched
-- and held by a RECORD; the real routines fail
CREATE OR REPLACE PACKAGE freight_rec_grids AS
  TYPE rec_t IS RECORD (id NUMBER, uf VARCHAR2(2));
  TYPE recs_t IS TABLE OF rec_t;
  TYPE rec_grid_t IS TABLE OF recs_t;
  TYPE rows_t IS TABLE OF freight_item%ROWTYPE;
  TYPE row_grid_t IS TABLE OF rows_t;
  TYPE holder_t IS RECORD (title VARCHAR2(20), recs rec_grid_t, item_rows row_grid_t);

  FUNCTION rec_grid_of(p_id NUMBER) RETURN rec_grid_t;
  FUNCTION row_grid_of(p_id NUMBER) RETURN row_grid_t;
  FUNCTION holder_of(p_id NUMBER) RETURN holder_t;
  FUNCTION takes_rec_grid(p_grid rec_grid_t) RETURN NUMBER;
  FUNCTION takes_row_grid(p_grid row_grid_t) RETURN NUMBER;
END freight_rec_grids;
/

CREATE OR REPLACE PACKAGE BODY freight_rec_grids AS
  FUNCTION rec_grid_of(p_id NUMBER) RETURN rec_grid_t IS BEGIN RAISE_APPLICATION_ERROR(-20612, 'real'); END;
  FUNCTION row_grid_of(p_id NUMBER) RETURN row_grid_t IS BEGIN RAISE_APPLICATION_ERROR(-20612, 'real'); END;
  FUNCTION holder_of(p_id NUMBER) RETURN holder_t IS BEGIN RAISE_APPLICATION_ERROR(-20612, 'real'); END;
  FUNCTION takes_rec_grid(p_grid rec_grid_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20612, 'real'); END;
  FUNCTION takes_row_grid(p_grid row_grid_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20612, 'real'); END;
END freight_rec_grids;
/

-- an INDEX BY PLS_INTEGER with its keys (#227): returned, set as an OUT, taken as an IN and an IN OUT, of numbers, of
-- a package RECORD, of an object type and of a %ROWTYPE; the real routines fail
CREATE OR REPLACE PACKAGE freight_index_by AS
  TYPE qty_by_id IS TABLE OF NUMBER INDEX BY PLS_INTEGER;
  TYPE stop_t IS RECORD (id NUMBER, uf VARCHAR2(2));
  TYPE stops_by_id IS TABLE OF stop_t INDEX BY PLS_INTEGER;
  TYPE items_by_id IS TABLE OF freight_item_t INDEX BY PLS_INTEGER;
  TYPE rows_by_id IS TABLE OF freight_item%ROWTYPE INDEX BY PLS_INTEGER;
  TYPE trip_t IS RECORD (name VARCHAR2(10), qty qty_by_id);

  FUNCTION qty_of(p_id NUMBER) RETURN qty_by_id;
  PROCEDURE load_qty(p_id NUMBER, p_qty OUT qty_by_id);
  FUNCTION stops_of(p_id NUMBER) RETURN stops_by_id;
  FUNCTION takes_qty(p_qty qty_by_id) RETURN NUMBER;
  FUNCTION takes_stops(p_stops stops_by_id) RETURN NUMBER;
  PROCEDURE add_qty(p_qty IN OUT qty_by_id);
  FUNCTION items_of(p_id NUMBER) RETURN items_by_id;
  FUNCTION takes_items(p_items items_by_id) RETURN NUMBER;
  FUNCTION rows_of(p_id NUMBER) RETURN rows_by_id;
  FUNCTION takes_rows(p_rows rows_by_id) RETURN NUMBER;
  FUNCTION trip_of(p_id NUMBER) RETURN trip_t;
  FUNCTION takes_trip(p_trip trip_t) RETURN NUMBER;
END freight_index_by;
/

CREATE OR REPLACE PACKAGE BODY freight_index_by AS
  FUNCTION qty_of(p_id NUMBER) RETURN qty_by_id IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  PROCEDURE load_qty(p_id NUMBER, p_qty OUT qty_by_id) IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION stops_of(p_id NUMBER) RETURN stops_by_id IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION takes_qty(p_qty qty_by_id) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION takes_stops(p_stops stops_by_id) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  PROCEDURE add_qty(p_qty IN OUT qty_by_id) IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION items_of(p_id NUMBER) RETURN items_by_id IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION takes_items(p_items items_by_id) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION rows_of(p_id NUMBER) RETURN rows_by_id IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION takes_rows(p_rows rows_by_id) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION trip_of(p_id NUMBER) RETURN trip_t IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION takes_trip(p_trip trip_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
END freight_index_by;
/

-- An INDEX BY VARCHAR2 of each kind of scalar (#227, phase 3a), which a stub returns, sets and matches with its keys.
-- The real routines fail, so a test passes only through the mock.
CREATE OR REPLACE PACKAGE freight_index_by_text AS
  TYPE qty_by_uf IS TABLE OF NUMBER INDEX BY VARCHAR2(10);
  TYPE names_by_uf IS TABLE OF VARCHAR2(40) INDEX BY VARCHAR2(10);
  TYPE national_by_uf IS TABLE OF NVARCHAR2(20) INDEX BY VARCHAR2(10);
  TYPE raws_by_uf IS TABLE OF RAW(10) INDEX BY VARCHAR2(10);
  TYPE dates_by_uf IS TABLE OF DATE INDEX BY VARCHAR2(10);
  TYPE stamps_by_uf IS TABLE OF TIMESTAMP(9) INDEX BY VARCHAR2(10);
  TYPE flags_by_uf IS TABLE OF BOOLEAN INDEX BY VARCHAR2(10);
  TYPE notes_by_uf IS TABLE OF CLOB INDEX BY VARCHAR2(10);
  TYPE notes_by_id IS TABLE OF CLOB INDEX BY PLS_INTEGER;
  TYPE stop_t IS RECORD (id NUMBER, uf VARCHAR2(2));
  TYPE stops_by_uf IS TABLE OF stop_t INDEX BY VARCHAR2(10);

  FUNCTION qty_of(p_id NUMBER) RETURN qty_by_uf;
  PROCEDURE load_qty(p_id NUMBER, p_qty OUT qty_by_uf);
  FUNCTION takes_qty(p_qty qty_by_uf) RETURN NUMBER;
  PROCEDURE add_qty(p_qty IN OUT qty_by_uf);
  FUNCTION names_of(p_id NUMBER) RETURN names_by_uf;
  FUNCTION takes_names(p_names names_by_uf) RETURN NUMBER;
  FUNCTION national_of(p_id NUMBER) RETURN national_by_uf;
  FUNCTION raws_of(p_id NUMBER) RETURN raws_by_uf;
  FUNCTION dates_of(p_id NUMBER) RETURN dates_by_uf;
  FUNCTION stamps_of(p_id NUMBER) RETURN stamps_by_uf;
  FUNCTION takes_stamps(p_stamps stamps_by_uf) RETURN NUMBER;
  FUNCTION flags_of(p_id NUMBER) RETURN flags_by_uf;
  FUNCTION takes_flags(p_flags flags_by_uf) RETURN NUMBER;
  FUNCTION notes_of(p_id NUMBER) RETURN notes_by_uf;
  PROCEDURE load_notes(p_id NUMBER, p_notes OUT notes_by_id);
  FUNCTION stops_of(p_id NUMBER) RETURN stops_by_uf;
END freight_index_by_text;
/

CREATE OR REPLACE PACKAGE BODY freight_index_by_text AS
  FUNCTION qty_of(p_id NUMBER) RETURN qty_by_uf IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  PROCEDURE load_qty(p_id NUMBER, p_qty OUT qty_by_uf) IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION takes_qty(p_qty qty_by_uf) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  PROCEDURE add_qty(p_qty IN OUT qty_by_uf) IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION names_of(p_id NUMBER) RETURN names_by_uf IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION takes_names(p_names names_by_uf) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION national_of(p_id NUMBER) RETURN national_by_uf IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION raws_of(p_id NUMBER) RETURN raws_by_uf IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION dates_of(p_id NUMBER) RETURN dates_by_uf IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION stamps_of(p_id NUMBER) RETURN stamps_by_uf IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION takes_stamps(p_stamps stamps_by_uf) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION flags_of(p_id NUMBER) RETURN flags_by_uf IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION takes_flags(p_flags flags_by_uf) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION notes_of(p_id NUMBER) RETURN notes_by_uf IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  PROCEDURE load_notes(p_id NUMBER, p_notes OUT notes_by_id) IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
  FUNCTION stops_of(p_id NUMBER) RETURN stops_by_uf IS BEGIN RAISE_APPLICATION_ERROR(-20227, 'real'); END;
END freight_index_by_text;
/

-- A RECORD with a BOOLEAN field and collections of BOOLEAN, which a stub matches by value on every version (#649):
-- before 23ai, the dictionary names their BOOLEAN PL/SQL BOOLEAN. The real routines fail, so a test passes only through
-- the mock.
CREATE OR REPLACE PACKAGE freight_boolean_fields AS
  TYPE flag_t IS RECORD (id NUMBER, active BOOLEAN);
  TYPE flag_list_t IS TABLE OF BOOLEAN;
  TYPE flags_by_id_t IS TABLE OF BOOLEAN INDEX BY PLS_INTEGER;

  FUNCTION takes_flag(p_flag flag_t) RETURN NUMBER;
  FUNCTION takes_list(p_flags flag_list_t) RETURN NUMBER;
  FUNCTION takes_by_id(p_flags flags_by_id_t) RETURN NUMBER;
END freight_boolean_fields;
/

CREATE OR REPLACE PACKAGE BODY freight_boolean_fields AS
  FUNCTION takes_flag(p_flag flag_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20649, 'real'); END;
  FUNCTION takes_list(p_flags flag_list_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20649, 'real'); END;
  FUNCTION takes_by_id(p_flags flags_by_id_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20649, 'real'); END;
END freight_boolean_fields;
/

-- A collection declared in a package of an OBJECT type evolved by ALTER TYPE, which the driver cannot describe (#653):
-- a stub of a routine that takes or returns one is refused, as a call is. Created once: a second ALTER TYPE would add
-- the attribute again. The real routines fail, so a test passes only through the mock. On Oracle 11.2, legacy, a type
-- of a schema with editions cannot be evolved (ORA-22348): there it is the registry's, evolved there, through a
-- synonym (#454).
BEGIN
  IF DBMS_DB_VERSION.VERSION < 12 THEN
    EXECUTE IMMEDIATE 'CREATE SYNONYM freight_evolved_agent_t FOR penitent_it_mocks_registry.freight_evolved_agent_t';
    RETURN;
  END IF;
  EXECUTE IMMEDIATE 'CREATE TYPE freight_evolved_agent_t AS OBJECT (name VARCHAR2(30))';
  EXECUTE IMMEDIATE 'ALTER TYPE freight_evolved_agent_t ADD ATTRIBUTE (address VARCHAR2(100)) CASCADE';
EXCEPTION
  WHEN OTHERS THEN
    IF SQLCODE != -955 THEN
      RAISE;
    END IF;
END;
/

CREATE OR REPLACE PACKAGE freight_evolved AS
  TYPE agents_t IS TABLE OF freight_evolved_agent_t INDEX BY PLS_INTEGER;

  FUNCTION agents_of(p_id NUMBER) RETURN agents_t;
  FUNCTION takes_agents(p_agents agents_t) RETURN NUMBER;
END freight_evolved;
/

CREATE OR REPLACE PACKAGE BODY freight_evolved AS
  FUNCTION agents_of(p_id NUMBER) RETURN agents_t IS BEGIN RAISE_APPLICATION_ERROR(-20653, 'real'); END;
  FUNCTION takes_agents(p_agents agents_t) RETURN NUMBER IS BEGIN RAISE_APPLICATION_ERROR(-20653, 'real'); END;
END freight_evolved;
/
