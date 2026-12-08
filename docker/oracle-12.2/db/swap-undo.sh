#!/bin/bash
# Replaces the undo tablespace, grown to hundreds of megabytes by the build, with a new one of 32 MB, then shuts the
# database down cleanly. A datafile of undo does not shrink below what the build used; a new tablespace does. Runs as
# oracle, with the database down.
set -euo pipefail
export ORACLE_BASE=/u01/app/oracle ORACLE_HOME=/u01/app/oracle/product/12.2.0/dbhome_1 ORACLE_SID=ORCLCDB
export PATH=$ORACLE_HOME/bin:$PATH
D=/u02/app/oracle/oradata/ORCLCDB
sqlplus -s / as sysdba <<SQL
whenever sqlerror exit failure
startup
create undo tablespace undotbs2 datafile '$D/undotbs02.dbf' size 32M autoextend on next 32M maxsize unlimited;
alter system set undo_tablespace = undotbs2 scope = both;
shutdown immediate
startup
drop tablespace undotbs1 including contents and datafiles;
alter system checkpoint;
shutdown immediate
exit
SQL
