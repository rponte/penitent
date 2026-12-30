-- Penitent mocks, prerequisites for a DBA, on Oracle 11.2 only: run once, on a TEST database only.
--
-- Oracle 11.2 is legacy, supported on a best-effort basis (#257): every other version takes penitent-mock-admin.sql,
-- and this script refuses them before changing anything. Replace ${schema} with the schema that owns the mocked
-- packages; Flyway replaces it by itself, from a placeholder of that name.
--
-- ENABLE EDITIONS cannot be undone. On 11.2 it has no FOR, which 12.1 brought: it editions every editionable type of
-- the schema at once, as Oracle's 11.2 documentation lists them, object types and triggers included, not only the
-- packages, routines, views and synonyms the mocks replace (#454).
--
-- Oracle refuses an object that editions do not cover depending on one they do (ORA-38819). FORCE, which skips the
-- check, leaves that object INVALID for good: a table whose column is of the schema's own object type, the usual case
-- in a legacy schema, is then unreadable (ORA-04063), so this script never uses it, and stops with ORA-20998 instead,
-- naming each object that depends on the schema without editions, and what to do. An object type in another schema,
-- one without editions, is not in the way: the way out for such a table. Oracle also refuses a user who owns an
-- object type evolved by ALTER TYPE (ORA-38820), which the script names too.
--
-- Once enabled, no new table can have a column of the schema's own object types (ORA-38818), and none of them can be
-- evolved by ALTER TYPE (ORA-22348): run this script after the migrations that create or evolve such types, and
-- create new ones in another schema.
--
-- Measured on 11.2.0.4 EE and 11.2.0.2 XE.

DECLARE
    -- the schema, as the dictionary names it
    l_schema CONSTANT VARCHAR2(30) := UPPER('${schema}');
    -- what ENABLE EDITIONS editions on Oracle 11.2: every editionable type, as its documentation lists them
    c_editionable CONSTANT VARCHAR2(200) :=
        ',SYNONYM,VIEW,FUNCTION,LIBRARY,PACKAGE,PACKAGE BODY,PROCEDURE,TRIGGER,TYPE,TYPE BODY,';

    l_enabled VARCHAR2(1);

    e_noneditioned_dependents EXCEPTION;
    PRAGMA EXCEPTION_INIT(e_noneditioned_dependents, -38819);
    e_evolved_type EXCEPTION;
    PRAGMA EXCEPTION_INIT(e_evolved_type, -38820);

    -- The objects, editions not covering them, that depend on the schema's editionable objects: one line each, with
    -- what to do.
    FUNCTION noneditioned_dependents RETURN VARCHAR2 IS
        l_lines VARCHAR2(1500);
        l_line  VARCHAR2(600);
        l_more  PLS_INTEGER := 0;
    BEGIN
        FOR d IN (
            SELECT DISTINCT d.owner, d.name, d.type, d.referenced_name, d.referenced_type
              FROM dba_dependencies d
             WHERE d.referenced_owner = l_schema
               AND INSTR(c_editionable, ',' || d.referenced_type || ',') > 0
               -- editioned with it, or already: an object of an editionable type whose owner has editions
               AND NOT (d.owner <> 'PUBLIC' AND INSTR(c_editionable, ',' || d.type || ',') > 0
                    AND (d.owner = l_schema OR EXISTS (
                        SELECT 1 FROM dba_users u WHERE u.username = d.owner AND u.editions_enabled = 'Y')))
             ORDER BY d.owner, d.name, d.type)
        LOOP
            l_line := d.owner || '.' || d.name || ', ' || CASE
                WHEN d.owner = 'PUBLIC' AND d.type = 'SYNONYM' THEN
                    'a public synonym for ' || l_schema || '.' || d.referenced_name || ': a public synonym is never'
                    || ' editioned; drop it, or replace it with private synonyms in the schemas that use it'
                WHEN d.referenced_type IN ('TYPE', 'TYPE BODY') THEN
                    'a ' || LOWER(d.type) || ' that uses ' || l_schema || '.' || d.referenced_name || ', an object'
                    || ' type, which Oracle 11.2 editions with everything else: create the type in a schema without'
                    || ' editions, and use it from there, or make the ' || LOWER(d.type) || ' not depend on it'
                WHEN d.type = 'MATERIALIZED VIEW' THEN
                    'a materialized view that depends on ' || l_schema || '.' || d.referenced_name || ', which'
                    || ' Oracle 11.2 cannot give an evaluation edition: make it not depend on ' || l_schema || '.'
                    || d.referenced_name
                WHEN d.owner = l_schema THEN
                    'a ' || LOWER(d.type) || ' that depends on ' || l_schema || '.' || d.referenced_name || ': editions'
                    || ' do not cover a ' || LOWER(d.type) || '; make it not depend on ' || l_schema || '.'
                    || d.referenced_name
                ELSE
                    'a ' || LOWER(d.type) || ' of another schema that depends on ' || l_schema || '.'
                    || d.referenced_name || ': enable editions for ' || d.owner || ' first, or make it not depend on '
                    || l_schema || '.' || d.referenced_name
                END;
            IF NVL(LENGTH(l_lines), 0) + LENGTH(l_line) < 1400 THEN
                l_lines := l_lines || CHR(10) || '  - ' || l_line;
            ELSE
                l_more := l_more + 1;
            END IF;
        END LOOP;
        IF l_lines IS NULL THEN
            RETURN CHR(10) || '  - the dictionary does not say which: look in DBA_DEPENDENCIES for the objects that'
                    || ' depend on the objects of ' || l_schema;
        END IF;
        IF l_more > 0 THEN
            l_lines := l_lines || CHR(10) || '  - and ' || l_more || ' more';
        END IF;
        RETURN l_lines;
    END noneditioned_dependents;

    -- The schema's object types that ALTER TYPE evolved: one line each.
    FUNCTION evolved_types RETURN VARCHAR2 IS
        l_lines VARCHAR2(1500);
    BEGIN
        FOR t IN (SELECT type_name FROM dba_type_versions WHERE owner = l_schema
                   GROUP BY type_name HAVING MAX(version#) > 1 ORDER BY type_name)
        LOOP
            IF NVL(LENGTH(l_lines), 0) < 1400 THEN
                l_lines := l_lines || CHR(10) || '  - ' || l_schema || '.' || t.type_name;
            END IF;
        END LOOP;
        RETURN NVL(l_lines, CHR(10) || '  - the dictionary does not say which: look in DBA_TYPE_VERSIONS');
    END evolved_types;
BEGIN
    IF DBMS_DB_VERSION.VERSION <> 11 OR DBMS_DB_VERSION.RELEASE <> 2 THEN
        RAISE_APPLICATION_ERROR(-20998, 'penitent-mock-admin-11g.sql is for Oracle 11.2 only, and this database is'
                || ' Oracle ' || DBMS_DB_VERSION.VERSION || '.' || DBMS_DB_VERSION.RELEASE || ': '
                || CASE WHEN DBMS_DB_VERSION.VERSION >= 12 THEN 'apply penitent-mock-admin.sql instead, which'
                || ' editions only what the mocks need' ELSE 'editions, which the mocks need, came with 11.2' END
                || '. Nothing was changed.');
    END IF;
    -- who is at work, for a DBA looking at V$SESSION, the ASH or the audit trail: this script, nothing left behind
    DBMS_APPLICATION_INFO.SET_MODULE('penitent-mock-admin-11g.sql', 'enable editions');
    SELECT editions_enabled INTO l_enabled FROM dba_users WHERE username = l_schema;
    IF l_enabled <> 'Y' THEN
        BEGIN
            EXECUTE IMMEDIATE 'ALTER USER ${schema} ENABLE EDITIONS';
        EXCEPTION
            WHEN e_noneditioned_dependents THEN
                RAISE_APPLICATION_ERROR(-20998, 'penitent-mock-admin-11g.sql: cannot enable editions for '
                        || l_schema || ': Oracle 11.2 editions every editionable type at once, object types'
                        || ' included, and refuses an object that editions do not cover depending on one they do'
                        || ' (ORA-38819), and these do:' || noneditioned_dependents() || CHR(10)
                        || 'FORCE is not used: it would leave them INVALID for good, a table unreadable. Nothing was'
                        || ' changed.');
            WHEN e_evolved_type THEN
                RAISE_APPLICATION_ERROR(-20998, 'penitent-mock-admin-11g.sql: cannot enable editions for '
                        || l_schema || ': Oracle 11.2 does not enable them for a user who owns an object type'
                        || ' evolved by ALTER TYPE (ORA-38820), and these are:' || evolved_types() || CHR(10)
                        || 'Reset each with ALTER TYPE ... RESET, which Oracle allows for a type no table uses, or'
                        || ' create it in a schema without editions. Nothing was changed.');
        END;
    END IF;
    EXECUTE IMMEDIATE 'GRANT CREATE ANY EDITION, DROP ANY EDITION TO ${schema}';
    DBMS_APPLICATION_INFO.SET_MODULE(NULL, NULL);
EXCEPTION
    WHEN OTHERS THEN
        DBMS_APPLICATION_INFO.SET_MODULE(NULL, NULL);
        RAISE;
END;
/
