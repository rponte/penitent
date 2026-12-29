#!/bin/bash
# Builds the image penitent-oracle:19.19.0.0-ee-al32utf8-slim from BASE, a third party's image of Oracle 19c EE on
# premises, 19.19, built on gvenzl's scripts, for linux/arm64 alone: run it on an arm64 machine (#677). See README.md.
set -euo pipefail
cd "$(dirname "$0")"
BASE=${BASE:-dvtoever/oracle:19.3.0-ee-slim-faststart}
TAG=${TAG:-penitent-oracle:19.19.0.0-ee-al32utf8-slim}
B=penitent-oracle-build-19c
PASSWORD=Penitent_Test_2026

ready() {
  for _ in $(seq 600); do
    docker logs "$1" 2>&1 | grep -q "DATABASE IS READY TO USE" && return 0
    docker ps -q -f "name=^$1\$" | grep -q . || { docker logs "$1" | tail -50; return 1; }
    sleep 1
  done
  echo "$1 did not start in 10 minutes"
  return 1
}

docker rm -f "$B" >/dev/null 2>&1 || true
docker run -d --name "$B" -e ORACLE_PASSWORD="$PASSWORD" "$BASE" >/dev/null
ready "$B"
docker cp db/prepare.sql "$B:/tmp/prepare.sql"
docker exec "$B" bash -c 'sqlplus -s / as sysdba @/tmp/prepare.sql'
docker exec -u root "$B" rm -f /tmp/prepare.sql
docker stop -t 120 "$B" >/dev/null
# The container's filesystem as one layer, as the 12.2 image is built: a commit on top of BASE would add 2.3 GB of
# datafiles to its 7.5 GB, which every pull would download twice. An export keeps no configuration, so BASE's own is
# written back, its environment, user, entrypoint and health check, as a Dockerfile on that layer
ROOTFS=penitent-oracle-rootfs:19c
docker export "$B" | docker import - "$ROOTFS" >/dev/null
docker rm -f "$B" >/dev/null
CONTEXT=$(mktemp -d)
{
  echo "FROM $ROOTFS"
  docker image inspect "$BASE" --format '{{range .Config.Env}}{{println .}}{{end}}' | sed '/^$/d' \
    | while IFS= read -r variable; do printf 'ENV %s="%s"\n' "${variable%%=*}" "${variable#*=}"; done
  docker image inspect "$BASE" --format '{{json .Config.Healthcheck.Test}}' \
    | jq -r 'if .[0] == "CMD-SHELL" then "HEALTHCHECK CMD " + .[1] else "HEALTHCHECK CMD " + (.[1:] | @json) end'
  echo "LABEL io.github.rponte.penitent.oracle.base=\"$BASE\""
  echo "USER $(docker image inspect "$BASE" --format '{{.Config.User}}')"
  echo "WORKDIR $(docker image inspect "$BASE" --format '{{.Config.WorkingDir}}' | sed 's|^$|/|')"
  echo "ENTRYPOINT $(docker image inspect "$BASE" --format '{{json .Config.Entrypoint}}')"
} > "$CONTEXT/Dockerfile"
cat "$CONTEXT/Dockerfile"
docker build -q -t "$TAG" "$CONTEXT" >/dev/null
rm -rf "$CONTEXT"

# the image's own first start, as Testcontainers starts it. BASE's entrypoint initializes a database once, when
# oradata/dbconfig/FREE does not exist yet, which the build's start created: from then on it ignores ORACLE_PASSWORD
# and APP_USER, with a warning, so the image has SYS, SYSTEM and PENITENT_IT with the tests' password, at no cost
docker run -d --name "$B" -e ORACLE_PASSWORD="$PASSWORD" -e APP_USER=penitent_it -e APP_USER_PASSWORD="$PASSWORD" \
  "$TAG" >/dev/null
started=$(date +%s)
ready "$B"
echo "first start of $TAG: $(($(date +%s) - started)) s"
docker exec "$B" bash -c 'sqlplus -s / as sysdba <<SQL
set heading off feedback off
alter session set container = FREEPDB1;
select '"'"'invalid SYS objects: '"'"' || count(*) from dba_objects where owner = '"'"'SYS'"'"' and status <> '"'"'VALID'"'"';
create user penitent_drop_check identified by drop_check;
drop user penitent_drop_check cascade;
select '"'"'PENITENT_IT: '"'"' || account_status from dba_users where username = '"'"'PENITENT_IT'"'"';
alter session set container = CDB\$ROOT;
select '"'"'enabled maintenance tasks: '"'"' || count(*) from cdb_autotask_client where status = '"'"'ENABLED'"'"';
select '"'"'AWR snapshots: '"'"' || con_id || '"'"' '"'"' || snap_interval from cdb_hist_wr_control order by con_id;
SQL' | tee /dev/stderr > check.out
grep -q "invalid SYS objects: 0" check.out || { echo "SYS has invalid objects"; exit 1; }
grep -q "enabled maintenance tasks: 0" check.out || { echo "a maintenance task is enabled"; exit 1; }
rm -f check.out
docker logs "$B" 2>&1 | grep -E "ORA-|ERROR" && { echo "the first start logged an error"; exit 1; }
docker rm -f "$B" >/dev/null
echo "Built $TAG"
