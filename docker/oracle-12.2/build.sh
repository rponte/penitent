#!/bin/bash
# Builds the image penitent-oracle:12.2.0.1-ee-<charset>-slim from the 12.2.0.1 binaries of the image in BASE, with
# the database in the character set CHARSET (AL32UTF8 by default; WE8DEC for the single-byte image, #396).
# Took about 20 minutes on Apple Silicon, emulated (#420). See README.md.
set -euo pipefail
cd "$(dirname "$0")"
BASE=${BASE:-fabjordan/oracle12c:12.2.0.1-slim}
CHARSET=${CHARSET:-AL32UTF8}
# tr, not ${CHARSET,,}: macOS ships bash 3.2
charset=$(printf %s "$CHARSET" | tr "[:upper:]" "[:lower:]")
TAG=${TAG:-penitent-oracle:12.2.0.1-ee-$charset-slim}
# named after the character set, so that two builds do not take each other's container or root filesystem
ROOTFS=penitent-oracle-rootfs:12.2.0.1-$charset
B=penitent-oracle-build-$charset
H=/u01/app/oracle/product/12.2.0/dbhome_1
as_oracle() { docker exec -u oracle -e CHARSET="$CHARSET" "$B" bash "/tmp/$1"; }

docker rm -f "$B" >/dev/null 2>&1 || true
# --init: without a process that reaps them, the database leaves zombies behind and shutdown hangs on SMCO.
docker run -d --init --name "$B" --user root --platform linux/amd64 --shm-size=1g --entrypoint /bin/bash "$BASE" \
  -c 'sleep infinity' >/dev/null
# The binaries come as a tarball in the base image. Its home has no EM Express files (rdbms/xml/em), and catproc.sql
# would fail with ORA-00600 [kerutlReadFileToLobExt] registering them: execemx.sql is skipped.
docker exec "$B" bash -c "tar -zxf /tmp/dbsetup/dbtar/db12.2.0.1.0.tar.gz -C / \
  && printf 'Rem EM Express files are not in the slim home: skipped by the Penitent build\n' > $H/rdbms/admin/execemx.sql \
  && mkdir -p /u02/app/oracle $H/dbs && chown -R oracle:oinstall /u02 /u01/app/oracle"
for f in db/*.sh; do docker cp "$f" "$B:/tmp/"; done
docker exec "$B" chown oracle /tmp/create-db.sh /tmp/post-db.sh /tmp/swap-undo.sh /tmp/shrink-db.sh

as_oracle create-db.sh
as_oracle post-db.sh
docker exec -u oracle "$B" bash -c 'ORACLE_HOME='$H' ORACLE_SID=ORCLCDB '$H'/bin/sqlplus -s / as sysdba <<<"shutdown immediate"'
as_oracle shrink-db.sh
as_oracle swap-undo.sh
docker exec "$B" bash /tmp/cleanup.sh
docker export "$B" | docker import - "$ROOTFS" >/dev/null
docker rm -f "$B" >/dev/null

# Second pass: the image's own first start, then the user PENITENT_IT created in it, exported again.
docker build --platform linux/amd64 --build-arg ROOTFS="$ROOTFS" --build-arg CHARSET="$CHARSET" -t "$TAG" image
docker run -d --name "$B" --platform linux/amd64 "$TAG" >/dev/null
for _ in $(seq 600); do
  docker logs "$B" 2>&1 | grep -q "DATABASE IS READY TO USE!" && break
  docker logs "$B" 2>&1 | grep -q "ERROR: the database did not start" && { docker logs "$B" | tail -50; exit 1; }
  sleep 1
done
docker logs "$B" 2>&1 | grep -q "DATABASE IS READY TO USE!" || { echo "the image did not start in 10 minutes"; exit 1; }
docker exec -u oracle "$B" bash -c 'sqlplus -s / as sysdba <<<"set heading off feedback off
select value from nls_database_parameters where parameter = '"'"'NLS_CHARACTERSET'"'"';"' | grep -qw "$CHARSET" \
  || { echo "the database is not in $CHARSET"; exit 1; }
# no password of the image may expire, in the root or in ORCLPDB1 (#466): the default profile, which PENITENT_IT gets
# from bake-users.sh below, and SYS and SYSTEM, whose passwords are already set
for c in 'CDB\$ROOT' ORCLPDB1; do
  docker exec -u oracle "$B" bash -c 'sqlplus -s / as sysdba <<<"set heading off feedback off
alter session set container = '"$c"';
select count(*) from (select 1 from dba_profiles where profile = '"'DEFAULT'"'
  and resource_name = '"'PASSWORD_LIFE_TIME'"' and limit <> '"'UNLIMITED'"'
  union all select 1 from dba_users where username in ('"'SYS', 'SYSTEM'"') and expiry_date is not null);"' \
    | grep -qx "[[:space:]]*0" || { echo "a password of the image expires in ${c/\\/}"; exit 1; }
done
docker cp db/bake-users.sh "$B:/tmp/bake-users.sh"
docker exec -u oracle "$B" bash /tmp/bake-users.sh
docker exec -u root "$B" bash -c 'D=$ORACLE_BASE/diag/rdbms/orclcdb/ORCLCDB
  rm -rf $D/{trace,incident,cdump,hm,alert,stage,sweep,metadata_pv}/* $ORACLE_BASE/diag/tnslsnr \
    $ORACLE_BASE/admin/ORCLCDB/adump/* $ORACLE_HOME/rdbms/audit/* $ORACLE_HOME/rdbms/log/* \
    $ORACLE_BASE/.container-initialized /tmp/listener.* /tmp/bake-users.sh /opt/penitent'
docker export "$B" | docker import - "$ROOTFS" >/dev/null
docker rm -f "$B" >/dev/null
docker build --platform linux/amd64 --build-arg ROOTFS="$ROOTFS" --build-arg CHARSET="$CHARSET" -t "$TAG" image
echo "Built $TAG"
