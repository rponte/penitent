#!/bin/bash
# Creates a container database ORCLCDB in the character set CHARSET (AL32UTF8 by default), with the pluggable
# database ORCLPDB1, from Oracle's 12.2.0.1 home. A catalog script whose log has an ORA-00600 or a lost session fails
# the build, instead of letting it go on.
# Runs as oracle inside the build container.
set -euo pipefail
CHARSET=${CHARSET:-AL32UTF8}
export ORACLE_BASE=/u01/app/oracle ORACLE_HOME=/u01/app/oracle/product/12.2.0/dbhome_1 ORACLE_SID=ORCLCDB
export PATH=$ORACLE_HOME/bin:$ORACLE_HOME/perl/bin:$PATH
D=/u02/app/oracle/oradata/ORCLCDB
mkdir -p $ORACLE_HOME/dbs $D/pdbseed $ORACLE_BASE/admin/ORCLCDB/adump /tmp/catlogs
cat > $ORACLE_HOME/dbs/initORCLCDB.ora <<INIT
db_name=ORCLCDB
enable_pluggable_database=true
compatible=12.2.0
db_block_size=8192
control_files='$D/control01.ctl'
diagnostic_dest=$ORACLE_BASE
audit_file_dest=$ORACLE_BASE/admin/ORCLCDB/adump
audit_trail=none
undo_tablespace=UNDOTBS1
processes=300
open_cursors=300
remote_login_passwordfile=EXCLUSIVE
sga_target=1536M
pga_aggregate_target=512M
nls_language=AMERICAN
nls_territory=AMERICA
INIT
[ -n "${FROM:-}" ] || orapwd file=$ORACLE_HOME/dbs/orapwORCLCDB password=Penitent_Test_2026 entries=10 format=12.2
SECONDS=0
[ -n "${FROM:-}" ] || sqlplus -s / as sysdba <<SQL
whenever sqlerror exit failure
startup nomount
CREATE DATABASE ORCLCDB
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
  UNDO TABLESPACE undotbs1 DATAFILE '$D/undotbs01.dbf' SIZE 64M AUTOEXTEND ON NEXT 32M MAXSIZE UNLIMITED
  ENABLE PLUGGABLE DATABASE
    SEED FILE_NAME_CONVERT = ('$D/', '$D/pdbseed/')
    SYSTEM DATAFILES SIZE 250M AUTOEXTEND ON NEXT 32M MAXSIZE UNLIMITED
    SYSAUX DATAFILES SIZE 150M AUTOEXTEND ON NEXT 32M MAXSIZE UNLIMITED;
exit
SQL
echo "CREATE DATABASE done at ${SECONDS}s"
cc() { log=$1; shift; if [ -n "${FROM:-}" ]; then [ "$log" = "$FROM" ] && FROM="" || { echo "$log skipped"; return; }; fi; perl $ORACLE_HOME/rdbms/admin/catcon.pl -n 4 -l /tmp/catlogs -b "$log" "$@"; if grep -l -E "^ORA-(00600|03113|03114)" /tmp/catlogs/"$log"*.log 2>/dev/null; then echo "$log failed: see the logs above"; exit 1; fi; echo "$log done at ${SECONDS}s"; }
cc catalog  -d $ORACLE_HOME/rdbms/admin catalog.sql
cc catproc  -d $ORACLE_HOME/rdbms/admin catproc.sql
cc catoctk  -d $ORACLE_HOME/rdbms/admin catoctk.sql
cc owminst  -d $ORACLE_HOME/rdbms/admin owminst.plb
export CATCDB_SYSTEM_PASSWD=Penitent_Test_2026 CATCDB_SYS_PASSWD=Penitent_Test_2026
cc pupbld   -u SYSTEM -w CATCDB_SYSTEM_PASSWD -U SYS -W CATCDB_SYS_PASSWD -d $ORACLE_HOME/sqlplus/admin pupbld.sql
cc catclust -d $ORACLE_HOME/rdbms/admin catclust.sql
cc catfinal -d $ORACLE_HOME/rdbms/admin catfinal.sql
cc utlrp    -d $ORACLE_HOME/rdbms/admin utlrp.sql
echo "ALL DONE at ${SECONDS}s"
