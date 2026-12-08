#!/bin/bash
# Runs as oracle in a container of the first image: creates the user PENITENT_IT, with the grants gvenzl's APP_USER has,
# and shuts the database and the listener down. SYS and SYSTEM already have the same password since create-db.sh.
# Users the image already has cost nothing on start; any DDL then costs seconds.
set -euo pipefail
sqlplus -s / as sysdba <<SQL
whenever sqlerror exit failure
alter session set container = ORCLPDB1;
create user PENITENT_IT identified by "Penitent_Test_2026" quota unlimited on users;
grant connect, resource, create view, create materialized view, create synonym to PENITENT_IT;
alter session set container = CDB\$ROOT;
alter system checkpoint;
shutdown immediate
exit
SQL
lsnrctl stop >/dev/null
