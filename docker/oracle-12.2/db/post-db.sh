#!/bin/bash
# After create-db.sh: the pluggable database ORCLPDB1, accounts locked as catcdb.pl locks them, dictionary statistics
# gathered once (the plans of the dictionary queries depend on them) and the automatic maintenance tasks disabled,
# so that nothing runs in the background of the tests. Runs as oracle.
set -euo pipefail
export ORACLE_BASE=/u01/app/oracle ORACLE_HOME=/u01/app/oracle/product/12.2.0/dbhome_1 ORACLE_SID=ORCLCDB
export PATH=$ORACLE_HOME/bin:$PATH
D=/u02/app/oracle/oradata/ORCLCDB
SECONDS=0
sqlplus -s / as sysdba <<SQL
whenever sqlerror exit failure
set serveroutput on feedback on
create spfile from pfile;
startup force
alter session set "_oracle_script" = true;
alter pluggable database pdb\$seed close;
alter pluggable database pdb\$seed open read write;
begin
  for u in (select username from dba_users where account_status in ('OPEN', 'LOCKED', 'EXPIRED') and username not in ('SYS', 'SYSTEM')) loop
    execute immediate 'alter user ' || sys.dbms_assert.enquote_name(u.username, false) || ' password expire account lock';
  end loop;
end;
/
alter session set container = pdb\$seed;
begin
  for u in (select username from dba_users where account_status in ('OPEN', 'LOCKED', 'EXPIRED') and username not in ('SYS', 'SYSTEM')) loop
    execute immediate 'alter user ' || sys.dbms_assert.enquote_name(u.username, false) || ' password expire account lock';
  end loop;
end;
/
alter session set container = cdb\$root;
alter pluggable database pdb\$seed close;
alter pluggable database pdb\$seed open read only;
alter session set "_oracle_script" = false;

create pluggable database ORCLPDB1 admin user pdbadmin identified by "Penitent_Test_2026"
  default tablespace users datafile '$D/orclpdb1/users01.dbf' size 8M autoextend on next 8M maxsize unlimited
  file_name_convert = ('$D/pdbseed/', '$D/orclpdb1/');
alter pluggable database ORCLPDB1 open;
alter pluggable database ORCLPDB1 save state;

-- 180 days by default: SYS, SYSTEM and PENITENT_IT would expire some months after the build (#466); in the root
-- and in ORCLPDB1, which was created from the seed's own default profile
alter profile default limit password_life_time unlimited password_grace_time unlimited;
exec dbms_auto_task_admin.disable
exec dbms_workload_repository.modify_snapshot_settings(interval => 0)
exec dbms_stats.gather_dictionary_stats
exec dbms_stats.gather_fixed_objects_stats
alter session set container = ORCLPDB1;
alter profile default limit password_life_time unlimited password_grace_time unlimited;
exec dbms_auto_task_admin.disable
exec dbms_workload_repository.modify_snapshot_settings(interval => 0)
exec dbms_stats.gather_dictionary_stats
exec dbms_stats.gather_fixed_objects_stats
alter session set container = cdb\$root;

alter system set local_listener = '(ADDRESS=(PROTOCOL=IPC)(KEY=EXTPROC1521))' scope = spfile;
alter system set sga_target = 1G scope = spfile;
-- a minimum under sga_target: left alone, Oracle gave the shared pool 268 MB and the buffer cache 716 MB, too little
-- for the CDB views' cursors, which aged out and were parsed again within one call; 600 MB cut the library cache's
-- reloads about 20 times (#420)
alter system set shared_pool_size = 600M scope = spfile;
alter system set pga_aggregate_target = 384M scope = spfile;
exit
SQL
echo "post-db done at ${SECONDS}s"
