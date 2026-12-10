#!/bin/bash
# Starts the prebuilt 12.2 database. The listener starts alongside the instance and the database registers with it
# as soon as both are up, so the line "DATABASE IS READY TO USE!" means the pluggable database takes logins.
# On a container's first start it also sets ORACLE_PASSWORD (SYS and SYSTEM) and creates APP_USER, like gvenzl's images.
# The image comes with SYS and SYSTEM already identified by BAKED_PASSWORD and with the user PENITENT_IT, identified by
# it too, with the grants gvenzl's APP_USER has: asking for those is free, while any DDL costs seconds on a cold start.
set -uo pipefail
BAKED_PASSWORD=Penitent_Test_2026
BAKED_APP_USER=PENITENT_IT
SECONDS=0
MARKER=$ORACLE_BASE/.container-initialized
ALERT=$ORACLE_BASE/diag/rdbms/orclcdb/ORCLCDB/trace/alert_ORCLCDB.log

stop() { echo "Stopping the database"; sqlplus -s / as sysdba <<<"shutdown immediate" >/dev/null; lsnrctl stop >/dev/null; exit 0; }
trap stop SIGTERM SIGINT

rm -f /tmp/listener.up
( lsnrctl start >/tmp/listener.log 2>&1; touch /tmp/listener.up ) &

FIRST=""
if [ ! -f "$MARKER" ]; then
  if [ -n "${ORACLE_PASSWORD:-}" ] && [ "$ORACLE_PASSWORD" != "$BAKED_PASSWORD" ]; then
    FIRST+="alter user sys identified by \"$ORACLE_PASSWORD\";"$'\n'"alter user system identified by \"$ORACLE_PASSWORD\";"$'\n'
  fi
  if [ -n "${APP_USER:-}" ]; then
    APP_USER_PASSWORD=${APP_USER_PASSWORD:?APP_USER_PASSWORD is required with APP_USER}
    if [ "${APP_USER^^}" = "$BAKED_APP_USER" ]; then
      if [ "$APP_USER_PASSWORD" != "$BAKED_PASSWORD" ]; then
        FIRST+="alter session set container = ORCLPDB1;"$'\n'
        FIRST+="alter user \"$BAKED_APP_USER\" identified by \"$APP_USER_PASSWORD\";"$'\n'
        FIRST+="alter session set container = CDB\$ROOT;"$'\n'
      fi
    else
      FIRST+="alter session set container = ORCLPDB1;"$'\n'
      FIRST+="create user \"${APP_USER^^}\" identified by \"$APP_USER_PASSWORD\" quota unlimited on users;"$'\n'
      FIRST+="grant connect, resource, create view, create materialized view, create synonym to \"${APP_USER^^}\";"$'\n'
      FIRST+="alter session set container = CDB\$ROOT;"$'\n'
    fi
  fi
fi

sqlplus -s / as sysdba <<SQL
whenever sqlerror exit failure
set feedback off
startup
$FIRST
host while [ ! -e /tmp/listener.up ]; do sleep 0.05; done
alter system register;
exit
SQL
[ $? -eq 0 ] || { echo "ERROR: the database did not start"; tail -50 "$ALERT"; exit 1; }
touch "$MARKER"

until lsnrctl status 2>/dev/null | grep -qi 'Service "orclpdb1"'; do sleep 0.1; done
echo "Started in ${SECONDS}s (Oracle Database 12.2.0.1 EE, ${PENITENT_ORACLE_CHARSET:-AL32UTF8}; service ORCLPDB1)"
echo "#########################"
echo "DATABASE IS READY TO USE!"
echo "#########################"

tail -F -n 0 "$ALERT" &
wait $!
