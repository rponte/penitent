#!/bin/bash
# After create-db.sh: the default accounts locked, as DBCA locks them; passwords that do not expire, since the image is
# used long after it is built; the automatic maintenance tasks and AWR snapshots off, so that nothing runs in the
# background of the tests; the dictionary's statistics gathered once (the plans of the dictionary queries depend on
# them); the memory the image runs with; and the user PENITENT_IT, with the grants gvenzl's APP_USER has, since users
# the image already has cost nothing on start. Runs as oracle.
set -euo pipefail
export ORACLE_BASE=/u01/app/oracle ORACLE_HOME=/u01/app/oracle/product/11.2.0/EE ORACLE_SID=ORCL
export PATH=$ORACLE_HOME/bin:$PATH
SECONDS=0
sqlplus -s / as sysdba <<SQL
whenever sqlerror exit failure
set serveroutput on feedback on
create spfile from pfile;
startup force
begin
  -- XS\$NULL, the user of Real Application Security, cannot be altered (ORA-01031)
  for u in (select username from dba_users where username not in ('SYS', 'SYSTEM', 'XS\$NULL')) loop
    execute immediate 'alter user ' || sys.dbms_assert.enquote_name(u.username, false) || ' password expire account lock';
  end loop;
end;
/
-- 180 days by default on 11.2: SYS, SYSTEM and PENITENT_IT would expire some months after the build
alter profile default limit password_life_time unlimited password_grace_time unlimited;

create user PENITENT_IT identified by "Penitent_Test_2026" quota unlimited on users;
grant connect, resource, create view, create materialized view, create synonym to PENITENT_IT;

-- disable() turns them off in every window (DBA_AUTOTASK_WINDOW_CLIENTS); each client too, so that
-- DBA_AUTOTASK_CLIENT says so as well
exec dbms_auto_task_admin.disable
exec dbms_auto_task_admin.disable('auto optimizer stats collection', null, null)
exec dbms_auto_task_admin.disable('auto space advisor', null, null)
exec dbms_auto_task_admin.disable('sql tuning advisor', null, null)
exec dbms_workload_repository.modify_snapshot_settings(interval => 0)
-- the maintenance windows would switch to their resource plan, which throttles sessions, even with no task to run
alter system set resource_manager_plan = 'FORCE:' scope = spfile;
exec dbms_stats.gather_dictionary_stats
exec dbms_stats.gather_fixed_objects_stats

alter system set local_listener = '(ADDRESS=(PROTOCOL=IPC)(KEY=EXTPROC1521))' scope = spfile;
alter system set sga_target = 1G scope = spfile;
-- a minimum under sga_target, as on 12.2, so that the dictionary's cursors stay in the shared pool (#420)
alter system set shared_pool_size = 600M scope = spfile;
alter system set pga_aggregate_target = 384M scope = spfile;
exit
SQL
echo "post-db done at ${SECONDS}s"
