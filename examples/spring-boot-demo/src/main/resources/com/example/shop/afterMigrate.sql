-- A Flyway callback, run after every migrate: compiles what the migrations left INVALID, which Penitent refuses to
-- call. A versioned migration that alters a type invalidates the packages that use it, whose repeatable migrations
-- Flyway does not apply again, as their files did not change; and repeatable migrations run in the order of their
-- names, so a package created before one it uses is left invalid. Only what is invalid is compiled.

BEGIN
    DBMS_UTILITY.COMPILE_SCHEMA(schema => USER, compile_all => FALSE);
END;
/
