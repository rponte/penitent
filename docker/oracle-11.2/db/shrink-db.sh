#!/bin/bash
# Shrinks every datafile to what it uses (plus 8 MB), the temporary files to 16 MB, then shuts the database down
# cleanly, for the image. Runs as oracle.
set -uo pipefail
export ORACLE_BASE=/u01/app/oracle ORACLE_HOME=/u01/app/oracle/product/11.2.0/EE ORACLE_SID=ORCL
export PATH=$ORACLE_HOME/bin:$PATH
sqlplus -s / as sysdba <<'SQL'
startup
set serveroutput on feedback off
declare
begin
  for f in (select f.file_name, f.bytes,
                   greatest(nvl(max(e.block_id + e.blocks), 1) * 8192 + 8 * 1048576, 16 * 1048576) target
              from dba_data_files f left join dba_extents e on e.file_id = f.file_id
             group by f.file_name, f.bytes) loop
    begin
      if f.target < f.bytes then
        execute immediate 'alter database datafile ''' || f.file_name || ''' resize ' || ceil(f.target / 1048576) || 'M';
        dbms_output.put_line(f.file_name || ': ' || round(f.bytes / 1048576) || 'M -> ' || ceil(f.target / 1048576) || 'M');
      end if;
    exception when others then
      dbms_output.put_line(f.file_name || ': kept, ' || sqlerrm);
    end;
  end loop;
  for t in (select tablespace_name from dba_tablespaces where contents = 'TEMPORARY') loop
    execute immediate 'alter tablespace ' || t.tablespace_name || ' shrink space keep 16M';
  end loop;
end;
/
alter system checkpoint;
shutdown immediate
exit
SQL
