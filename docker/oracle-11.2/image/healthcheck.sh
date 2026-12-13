#!/bin/bash
# Healthy when the database is open read write.
status=$(sqlplus -s / as sysdba <<<"set heading off feedback off
select open_mode from v\$database;" | tr -d '[:space:]')
[ "$status" = "READWRITE" ]
