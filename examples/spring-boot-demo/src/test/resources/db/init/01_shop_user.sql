-- The demo's schema, SHOP, with only the privileges it needs, each stated: what to ask a DBA for. The README lists
-- them too, and ReadmeGrantsTest checks that both agree with what the database granted.
--
-- The container runs this script as SYS in the root container, once, when it starts for the first time.
--
-- The tests also enable editions on SHOP, for Penitent's mocks (penitent-test), through PlsqlMocks.prepare, which
-- grants CREATE ANY EDITION and DROP ANY EDITION as well. Hence a rule for every example: no object that editions do
-- not cover may depend on the demo's packages, such as a trigger, a materialized view, a virtual column, a
-- function-based index or the body of an object type calling them, or enabling editions fails with ORA-38819.

ALTER SESSION SET CONTAINER = FREEPDB1;

CREATE USER shop IDENTIFIED BY "shop";

-- to connect at all
GRANT CREATE SESSION TO shop;

-- the tables of the examples, and Flyway's history of the migrations
GRANT CREATE TABLE TO shop;

-- sequences of its own, as a table's identity column creates one
GRANT CREATE SEQUENCE TO shop;

-- views over the tables
GRANT CREATE VIEW TO shop;

-- packages, their bodies, and stand-alone functions and procedures
GRANT CREATE PROCEDURE TO shop;

-- OBJECT types and collections of the schema
GRANT CREATE TYPE TO shop;

-- another name for an object, as some schemas call their packages
GRANT CREATE SYNONYM TO shop;

-- example 8's DBMS_ALERT, which is not PUBLIC's: a session waits for an alert another signals
GRANT EXECUTE ON sys.dbms_alert TO shop;

-- example 8's DBMS_SCHEDULER: jobs of its own, created, run and dropped
GRANT CREATE JOB TO shop;

-- example 8's Transactional Event Queues: creating its queue, in a migration, and enqueuing and dequeuing on it
GRANT aq_administrator_role TO shop;
GRANT aq_user_role TO shop;
GRANT EXECUTE ON sys.dbms_aq TO shop;

-- example 8's DBMS_CRYPTO, which is not PUBLIC's: digests, keyed digests and ciphers
GRANT EXECUTE ON sys.dbms_crypto TO shop;

-- room for its rows: privileges alone do not let a table store any
ALTER USER shop QUOTA UNLIMITED ON users;
