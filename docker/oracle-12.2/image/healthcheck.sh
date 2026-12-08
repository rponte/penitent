#!/bin/bash
# Healthy when the pluggable database is open read write.
status=$(sqlplus -s / as sysdba <<<"set heading off feedback off
select open_mode from v\$pdbs where name = 'ORCLPDB1';" | tr -d '[:space:]')
[ "$status" = "READWRITE" ]
