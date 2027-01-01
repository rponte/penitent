-- Penitent mocks, for a DBA: run on a TEST database only, once per other schema whose packages the tests stub named
-- with their owner, as LEDGER.RATES_PKG. Replace ${schema} with the schema that owns the mocked packages, which
-- penitent-mock-admin.sql and penitent-mock-schema.sql prepared, and ${other_schema} with the other schema; Flyway
-- replaces them by itself, from placeholders of those names.
--
-- A call that names the package with its owner reaches it past any copy in ${schema}, so the mocks replace its body
-- in the test's edition, under its owner, where it records its calls through ${schema}.PENITENT_MOCK, and the body
-- goes with the edition. So this script:
--
--   - enables editions in ${other_schema} for the same types penitent-mock-admin.sql enables in ${schema}, the same
--     way, stopping with ORA-20998 before changing a type when an object that editions do not cover depends on it,
--     such as a public synonym for one of its packages, naming each and what to do. ENABLE EDITIONS cannot be undone;
--   - compiles again the objects of other schemas that depend on the objects it editions there: compiled before, the
--     first call of each would fail once, with ORA-04068 and ORA-04065;
--   - grants EXECUTE on ${schema}.PENITENT_MOCK to ${other_schema};
--   - grants CREATE ANY PROCEDURE to ${schema}, which lets it create or replace code in ANY schema of the database.
--
-- With Flyway, a placeholder takes one value per configuration: for more than one other schema, copy this script once
-- per schema, with its name written in, or apply it outside Flyway.

DECLARE
    -- the schema, as the dictionary names it
    l_schema CONSTANT VARCHAR2(128) := UPPER('${other_schema}');
    -- what the mocks need editioned, besides synonyms
    c_types  CONSTANT VARCHAR2(100) := 'PACKAGE, VIEW, FUNCTION, PROCEDURE';
    -- the types it editioned before this script, as editioned_types lists them
    l_before VARCHAR2(400);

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
        RAISE_APPLICATION_ERROR(-20998, 'penitent-mock-admin-other-schema.sql: cannot enable editions for ' || p_type || ' in ' || l_schema || p_for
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
        EXECUTE IMMEDIATE 'ALTER USER ${other_schema} ENABLE EDITIONS FOR ' || p_type;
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
                EXECUTE IMMEDIATE 'ALTER USER ${other_schema} ENABLE EDITIONS FOR SYNONYM, ' || c_types;
            EXCEPTION
                WHEN e_noneditioned_dependents THEN
                    refuse('SYNONYM', noneditioned_dependents(',SYNONYM,' || REPLACE(c_types, ', ', ',') || ',PACKAGE BODY,',
                            l_only_own_synonyms), ', which its synonyms for its packages, routines or views need');
            END;
    END enable_editions;
    -- The types the schema editions, as a list such as ',PACKAGE,PACKAGE BODY,'.
    FUNCTION editioned_types RETURN VARCHAR2 IS
        l_types VARCHAR2(400) := ',';
    BEGIN
        FOR t IN (SELECT object_type FROM dba_editioned_types WHERE schema = l_schema) LOOP
            l_types := l_types || t.object_type || ',';
        END LOOP;
        RETURN l_types;
    END editioned_types;

    -- Compiles again, in this session's edition and with the compiler settings it was compiled with (REUSE SETTINGS:
    -- otherwise the session's own, as PLSQL_CCFLAGS or NLS_LENGTH_SEMANTICS, replace them), each object of another schema that depends on an object of the
    -- schema of a type that p_before did not edition and that is editioned now: compiled before, its first call after
    -- fails once with ORA-04068 and ORA-04065, naming the object it depends on, even in a new session, as measured on
    -- 26ai. An object of the schema itself, editioned with it, does not. A dependent without editions cannot be here:
    -- Oracle refuses to enable editions while one exists (ORA-38819).
    PROCEDURE compile_dependents(p_before VARCHAR2) IS
        l_now VARCHAR2(400) := editioned_types;
        l_ddl VARCHAR2(600);
        e_compiled_with_errors EXCEPTION;
        PRAGMA EXCEPTION_INIT(e_compiled_with_errors, -24344);
    BEGIN
        FOR d IN (
            SELECT DISTINCT d.owner, d.name, d.type
              FROM dba_dependencies d
             WHERE d.referenced_owner = l_schema
               AND d.owner NOT IN (l_schema, 'PUBLIC')
               AND INSTR(l_now, ',' || d.referenced_type || ',') > 0
               AND INSTR(p_before, ',' || d.referenced_type || ',') = 0
             ORDER BY d.owner, d.name, d.type)
        LOOP
            l_ddl := CASE d.type
                WHEN 'PACKAGE' THEN 'ALTER PACKAGE "' || d.owner || '"."' || d.name || '" COMPILE SPECIFICATION REUSE SETTINGS'
                WHEN 'PACKAGE BODY' THEN 'ALTER PACKAGE "' || d.owner || '"."' || d.name || '" COMPILE BODY REUSE SETTINGS'
                WHEN 'FUNCTION' THEN 'ALTER FUNCTION "' || d.owner || '"."' || d.name || '" COMPILE REUSE SETTINGS'
                WHEN 'PROCEDURE' THEN 'ALTER PROCEDURE "' || d.owner || '"."' || d.name || '" COMPILE REUSE SETTINGS'
                WHEN 'VIEW' THEN 'ALTER VIEW "' || d.owner || '"."' || d.name || '" COMPILE'
                WHEN 'TRIGGER' THEN 'ALTER TRIGGER "' || d.owner || '"."' || d.name || '" COMPILE REUSE SETTINGS'
                WHEN 'TYPE BODY' THEN 'ALTER TYPE "' || d.owner || '"."' || d.name || '" COMPILE BODY REUSE SETTINGS'
                WHEN 'SYNONYM' THEN 'ALTER SYNONYM "' || d.owner || '"."' || d.name || '" COMPILE'
                END;
            IF l_ddl IS NOT NULL THEN
                BEGIN
                    DBMS_APPLICATION_INFO.SET_ACTION('compile ' || d.owner || '.' || d.name);
                    EXECUTE IMMEDIATE l_ddl;
                EXCEPTION
                    -- left as it compiles, INVALID as it would be at its next call: the object's own errors
                    WHEN e_compiled_with_errors THEN
                        NULL;
                END;
            END IF;
        END LOOP;
    END compile_dependents;
BEGIN
    -- who is at work, for a DBA looking at V$SESSION, the ASH or the audit trail: this script, nothing left behind
    DBMS_APPLICATION_INFO.SET_MODULE('penitent-mock-admin-other-schema.sql', NULL);
    l_before := editioned_types;
    enable_editions('PACKAGE');
    enable_editions('VIEW');
    enable_editions('FUNCTION');
    enable_editions('PROCEDURE');
    compile_dependents(l_before);
    DBMS_APPLICATION_INFO.SET_MODULE(NULL, NULL);
EXCEPTION
    WHEN OTHERS THEN
        DBMS_APPLICATION_INFO.SET_MODULE(NULL, NULL);
        RAISE;
END;
/

GRANT EXECUTE ON ${schema}.PENITENT_MOCK TO ${other_schema};

GRANT CREATE ANY PROCEDURE TO ${schema};
