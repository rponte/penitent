-- Penitent mocks, prerequisites for a DBA: run once, on a TEST database only.
--
-- ENABLE EDITIONS cannot be undone. It is limited to packages and standalone routines, which stubs rewrite, and views,
-- which scripts of the tests replace, so tables and object types of the schema are left as they are; and to synonyms,
-- only when the schema's own private synonyms point to one of those. Replace ${schema} with the schema that owns the
-- mocked packages; Flyway replaces it by itself, from a placeholder of that name.
--
-- Oracle refuses an object that editions do not cover depending on one they do (ORA-38819). FORCE, which skips the
-- check, leaves that object INVALID for good, as a recompilation cannot resolve an editioned object from one that is
-- not, so this script never uses it. Each type is enabled in a statement of its own, and when Oracle refuses one:
--
--   - if only the schema's own private synonyms depend on it, editions are enabled for synonyms too, together with
--     every type in one statement, as a synonym may point to a package whose body uses the synonym; the synonyms stay
--     valid, pointing where they did;
--   - otherwise the script stops with ORA-20998, before changing that type, naming each object that depends on it
--     without editions, such as a public synonym, a type body, a trigger, a table, a materialized view without an
--     evaluation edition, or another schema's object, and what to do about it.
--
-- Synonyms are not enabled otherwise: an object type, a table or a materialized view using one of the schema's private
-- synonyms, a common pattern, makes ENABLE EDITIONS FOR SYNONYM fail the same way. A test that applies a script with a
-- synonym, in a schema whose synonyms are not editioned, is refused with what to do.
--
-- For Oracle 12.1 and later. Oracle 11.2, which has no ENABLE EDITIONS FOR, takes penitent-mock-admin-11g.sql: this
-- script refuses it first, and its next block does not compile there, so nothing is changed.

BEGIN
    IF DBMS_DB_VERSION.VERSION < 12 THEN
        RAISE_APPLICATION_ERROR(-20998, 'penitent-mock-admin.sql is for Oracle 12.1 and later, and this database is'
                || ' Oracle ' || DBMS_DB_VERSION.VERSION || '.' || DBMS_DB_VERSION.RELEASE || ', legacy, which has no'
                || ' ENABLE EDITIONS FOR: apply penitent-mock-admin-11g.sql instead. Nothing was changed.');
    END IF;
END;
/

DECLARE
    -- the schema, as the dictionary names it
    l_schema CONSTANT VARCHAR2(128) := UPPER('${schema}');
    -- what the mocks need editioned, besides synonyms
    c_types  CONSTANT VARCHAR2(100) := 'PACKAGE, VIEW, FUNCTION, PROCEDURE';

    e_noneditioned_dependents EXCEPTION;
    PRAGMA EXCEPTION_INIT(e_noneditioned_dependents, -38819);

    FUNCTION editions_enabled_for(p_type VARCHAR2) RETURN BOOLEAN IS
        l_count NUMBER;
    BEGIN
        SELECT COUNT(*) INTO l_count FROM dba_editioned_types WHERE schema = l_schema AND object_type = p_type;
        RETURN l_count > 0;
    END editions_enabled_for;

    -- The objects, editions not covering them, that depend on the schema's objects of p_types, a list such as
    -- ',PACKAGE,PACKAGE BODY,': one line each, with what to do; p_only_own_synonyms says whether they are all private
    -- synonyms of the schema.
    FUNCTION noneditioned_dependents(p_types VARCHAR2, p_only_own_synonyms OUT BOOLEAN) RETURN VARCHAR2 IS
        l_lines VARCHAR2(1500);
        l_line  VARCHAR2(600);
        l_more  PLS_INTEGER := 0;
        l_any   BOOLEAN := FALSE;
    BEGIN
        p_only_own_synonyms := TRUE;
        FOR d IN (
            SELECT DISTINCT d.owner, d.name, d.type, d.referenced_name
              FROM dba_dependencies d
              LEFT JOIN dba_objects o ON o.owner = d.owner AND o.object_name = d.name AND o.object_type = d.type
             WHERE d.referenced_owner = l_schema
               AND INSTR(p_types, ',' || d.referenced_type || ',') > 0
               -- of a type being enabled, in the schema: enabled with it
               AND NOT (d.owner = l_schema AND INSTR(p_types, ',' || d.type || ',') > 0)
               -- editioned already
               AND NOT (d.owner <> 'PUBLIC' AND o.editionable = 'Y' AND EXISTS (
                       SELECT 1 FROM dba_editioned_types e WHERE e.schema = d.owner AND e.object_type = d.type))
               -- a materialized view with an evaluation edition may depend on editioned objects
               AND NOT (d.type = 'MATERIALIZED VIEW' AND EXISTS (
                       SELECT 1 FROM dba_mviews m
                        WHERE m.owner = d.owner AND m.mview_name = d.name AND m.evaluation_edition IS NOT NULL))
             ORDER BY d.owner, d.name, d.type)
        LOOP
            l_any := TRUE;
            IF d.owner = l_schema AND d.type = 'SYNONYM' THEN
                l_line := d.owner || '.' || d.name || ', a synonym for ' || l_schema || '.' || d.referenced_name
                        || ': editioned with the schema''s synonyms';
            ELSE
                p_only_own_synonyms := FALSE;
                l_line := d.owner || '.' || d.name || ', ' || CASE
                    WHEN d.owner = 'PUBLIC' AND d.type = 'SYNONYM' THEN
                        'a public synonym for ' || l_schema || '.' || d.referenced_name || ': a public synonym is'
                        || ' never editioned; drop it, or replace it with private synonyms in the schemas that use it'
                    WHEN d.type = 'MATERIALIZED VIEW' THEN
                        'a materialized view that depends on ' || l_schema || '.' || d.referenced_name || ': give it'
                        || ' an evaluation edition, with EVALUATE USING, or make it not depend on ' || l_schema
                        || '.' || d.referenced_name
                    WHEN d.owner = l_schema THEN
                        'a ' || LOWER(d.type) || ' that depends on ' || l_schema || '.' || d.referenced_name
                        || ': editions do not cover a ' || LOWER(d.type) || ' in ' || l_schema
                        || '; make it not depend on ' || l_schema || '.' || d.referenced_name
                    ELSE
                        'a ' || LOWER(d.type) || ' of another schema that depends on ' || l_schema || '.'
                        || d.referenced_name || ': enable editions for ' || d.owner || ' first, for its '
                        || REPLACE(LOWER(d.type) || 's', 'ys', 'ies') || ', or make it not depend on ' || l_schema
                        || '.' || d.referenced_name
                    END;
            END IF;
            IF NVL(LENGTH(l_lines), 0) + LENGTH(l_line) < 1400 THEN
                l_lines := l_lines || CHR(10) || '  - ' || l_line;
            ELSE
                l_more := l_more + 1;
            END IF;
        END LOOP;
        IF NOT l_any THEN
            p_only_own_synonyms := FALSE;
            RETURN CHR(10) || '  - the dictionary does not say which: look in DBA_DEPENDENCIES for the objects that'
                    || ' depend on the objects of ' || l_schema;
        END IF;
        IF l_more > 0 THEN
            l_lines := l_lines || CHR(10) || '  - and ' || l_more || ' more';
        END IF;
        RETURN l_lines;
    END noneditioned_dependents;

    PROCEDURE refuse(p_type VARCHAR2, p_dependents VARCHAR2, p_for VARCHAR2 DEFAULT NULL) IS
    BEGIN
        RAISE_APPLICATION_ERROR(-20998, 'penitent-mock-admin.sql: cannot enable editions for ' || p_type || ' in ' || l_schema || p_for
                || ': Oracle refuses an object that editions do not cover depending on one they do (ORA-38819),'
                || ' and these do:' || p_dependents || CHR(10) || 'FORCE is not used: it would leave them INVALID'
                || ' for good, as a recompilation cannot resolve an editioned object from one that is not.');
    END refuse;

    -- The types ENABLE EDITIONS FOR p_type makes editioned: a package's body with the package.
    FUNCTION types_of(p_type VARCHAR2) RETURN VARCHAR2 IS
    BEGIN
        RETURN ',' || p_type || ',' || CASE p_type WHEN 'PACKAGE' THEN 'PACKAGE BODY,' END;
    END types_of;

    PROCEDURE enable_editions(p_type VARCHAR2) IS
        l_only_own_synonyms BOOLEAN;
        l_dependents        VARCHAR2(1500);
    BEGIN
        DBMS_APPLICATION_INFO.SET_ACTION('enable editions for ' || p_type);
        EXECUTE IMMEDIATE 'ALTER USER ${schema} ENABLE EDITIONS FOR ' || p_type;
    EXCEPTION
        WHEN e_noneditioned_dependents THEN
            l_dependents := noneditioned_dependents(types_of(p_type), l_only_own_synonyms);
            IF NOT l_only_own_synonyms OR editions_enabled_for('SYNONYM') THEN
                refuse(p_type, l_dependents);
            END IF;
            -- Only the schema's own private synonyms stand in the way: they can be editioned too, together with every
            -- type, in one statement, as a synonym may point to a package whose body, or another's, uses the synonym.
            BEGIN
                DBMS_APPLICATION_INFO.SET_ACTION('enable editions for SYNONYM, ' || c_types);
                EXECUTE IMMEDIATE 'ALTER USER ${schema} ENABLE EDITIONS FOR SYNONYM, ' || c_types;
            EXCEPTION
                WHEN e_noneditioned_dependents THEN
                    refuse('SYNONYM', noneditioned_dependents(',SYNONYM,' || REPLACE(c_types, ', ', ',') || ',PACKAGE BODY,',
                            l_only_own_synonyms), ', which its synonyms for its packages, routines or views need');
            END;
    END enable_editions;
BEGIN
    -- who is at work, for a DBA looking at V$SESSION, the ASH or the audit trail: this script, nothing left behind
    DBMS_APPLICATION_INFO.SET_MODULE('penitent-mock-admin.sql', NULL);
    enable_editions('PACKAGE');
    enable_editions('VIEW');
    enable_editions('FUNCTION');
    enable_editions('PROCEDURE');
    -- in the block, so that a refusal above changes nothing
    EXECUTE IMMEDIATE 'GRANT CREATE ANY EDITION, DROP ANY EDITION TO ${schema}';
    DBMS_APPLICATION_INFO.SET_MODULE(NULL, NULL);
EXCEPTION
    WHEN OTHERS THEN
        DBMS_APPLICATION_INFO.SET_MODULE(NULL, NULL);
        RAISE;
END;
/
