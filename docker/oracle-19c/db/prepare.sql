-- Prepares the database of the 19c image (#677), as SYS, in a container of BASE, before it is shut down and committed.
whenever sqlerror exit failure
set echo on feedback on

-- passwords do not expire, in the root and in FREEPDB1, since the image is used long after it is built (#466)
alter profile default limit password_life_time unlimited;

alter session set container = FREEPDB1;

-- Java was removed from BASE, but FREEPDB1 kept its OJDS objects, which the root no longer has: every DROP USER failed,
-- of a new and empty user too, with ORA-65047 "Object SYS.OJDS_CONTEXT is invalid or compiled with errors in root".
-- Disabling the trigger is not enough; dropping the trigger, the synonym and the packages is (#677)
alter session set "_oracle_script" = true;
drop trigger sys."OJDS$ROLE_TRIGGER$";
drop public synonym ojds_namespace;
drop package sys.ojds_namespace;
drop package sys.ojds_context;
alter session set "_oracle_script" = false;

alter profile default limit password_life_time unlimited;

-- the tests' user, with the grants gvenzl's APP_USER has: a user the image already has costs nothing on start
create user penitent_it identified by "Penitent_Test_2026" quota unlimited on users;
grant connect, resource, create view, create materialized view, create synonym to penitent_it;

-- a user with an object of its own is dropped
create user penitent_drop_check identified by drop_check quota unlimited on users;
grant create type to penitent_drop_check;
create type penitent_drop_check.t as object (a number);
/
drop user penitent_drop_check cascade;

alter session set container = CDB$ROOT;
alter system checkpoint;
exit
