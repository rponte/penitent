#!/bin/bash
# Creates the database ORCL in the character set CHARSET (AL32UTF8 by default) from Oracle's 11.2.0.4 home, without
# DBCA: CATALOG, CATPROC and XDB, which XMLType needs on 11.2. 11g has no container database. A catalog script whose
# log has an ORA-00600 or a lost session fails the build, instead of letting it go on.
# Runs as oracle inside the build container.
set -euo pipefail
CHARSET=${CHARSET:-AL32UTF8}
export ORACLE_BASE=/u01/app/oracle ORACLE_HOME=/u01/app/oracle/product/11.2.0/EE ORACLE_SID=ORCL
export PATH=$ORACLE_HOME/bin:$PATH
D=/u01/app/oracle/oradata/ORCL
L=/tmp/catlogs
mkdir -p $ORACLE_HOME/dbs $D $ORACLE_BASE/admin/ORCL/adump $L
cat > $ORACLE_HOME/dbs/initORCL.ora <<INIT
db_name=ORCL
compatible=11.2.0.4
db_block_size=8192
control_files='$D/control01.ctl'
diagnostic_dest=$ORACLE_BASE
audit_file_dest=$ORACLE_BASE/admin/ORCL/adump
audit_trail=none
undo_management=AUTO
undo_tablespace=UNDOTBS1
processes=300
open_cursors=300
remote_login_passwordfile=EXCLUSIVE
sga_target=1536M
pga_aggregate_target=512M
nls_language=AMERICAN
nls_territory=AMERICA
INIT
orapwd file=$ORACLE_HOME/dbs/orapwORCL password=Penitent_Test_2026 entries=10
SECONDS=0
sqlplus -s / as sysdba <<SQL
whenever sqlerror exit failure
startup nomount
CREATE DATABASE ORCL
  USER SYS IDENTIFIED BY Penitent_Test_2026
  USER SYSTEM IDENTIFIED BY Penitent_Test_2026
  LOGFILE GROUP 1 ('$D/redo01.log') SIZE 64M, GROUP 2 ('$D/redo02.log') SIZE 64M, GROUP 3 ('$D/redo03.log') SIZE 64M
  MAXDATAFILES 200
  CHARACTER SET $CHARSET
  NATIONAL CHARACTER SET AL16UTF16
  EXTENT MANAGEMENT LOCAL
  DATAFILE '$D/system01.dbf' SIZE 400M AUTOEXTEND ON NEXT 32M MAXSIZE UNLIMITED
  SYSAUX DATAFILE '$D/sysaux01.dbf' SIZE 300M AUTOEXTEND ON NEXT 32M MAXSIZE UNLIMITED
  DEFAULT TABLESPACE users DATAFILE '$D/users01.dbf' SIZE 8M AUTOEXTEND ON NEXT 8M MAXSIZE UNLIMITED
  DEFAULT TEMPORARY TABLESPACE temp TEMPFILE '$D/temp01.dbf' SIZE 64M AUTOEXTEND ON NEXT 32M MAXSIZE UNLIMITED
  UNDO TABLESPACE undotbs1 DATAFILE '$D/undotbs01.dbf' SIZE 64M AUTOEXTEND ON NEXT 32M MAXSIZE UNLIMITED;
exit
SQL
echo "CREATE DATABASE done at ${SECONDS}s"

# run <log> <script and its arguments>: one script in its own SQL*Plus session, as SYS
run() {
  local log=$1; shift
  sqlplus -s / as sysdba > "$L/$log.log" 2>&1 <<SQL
set echo off
@$*
exit
SQL
  if grep -E "^ORA-(00600|03113|03114|07445)" "$L/$log.log"; then echo "$log failed: see $L/$log.log"; exit 1; fi
  echo "$log done at ${SECONDS}s, $(grep -c '^ORA-' "$L/$log.log") lines with ORA- in its log"
}
run catalog $ORACLE_HOME/rdbms/admin/catalog.sql
run catproc $ORACLE_HOME/rdbms/admin/catproc.sql
# XDB: XMLType is part of it on 11.2; its repository in SYSAUX, without SecureFiles
run catqm   $ORACLE_HOME/rdbms/admin/catqm.sql Penitent_Test_2026 SYSAUX TEMP NO
sqlplus -s system/Penitent_Test_2026 > $L/pupbld.log 2>&1 <<SQL
@$ORACLE_HOME/sqlplus/admin/pupbld.sql
exit
SQL
echo "pupbld done at ${SECONDS}s"
run utlrp   $ORACLE_HOME/rdbms/admin/utlrp.sql
invalid=$(sqlplus -s / as sysdba <<<"set heading off feedback off
select count(*) from dba_objects where status <> 'VALID';" | tr -d '[:space:]')
echo "invalid objects after utlrp: $invalid"
sqlplus -s / as sysdba <<<"set lines 200 pages 100
select comp_id, version, status from dba_registry order by 1;"
echo "ALL DONE at ${SECONDS}s"
