#!/bin/bash
# Builds the image penitent-oracle:12.2.0.1-ee-al32utf8-slim from the 12.2.0.1 binaries of the image in BASE.
# Takes about an hour on x86-64 and several on Apple Silicon, where it runs emulated. See README.md.
set -euo pipefail
cd "$(dirname "$0")"
BASE=${BASE:-fabjordan/oracle12c:12.2.0.1-slim}
TAG=${TAG:-penitent-oracle:12.2.0.1-ee-al32utf8-slim}
ROOTFS=penitent-oracle-rootfs:12.2.0.1
B=penitent-oracle-build
H=/u01/app/oracle/product/12.2.0/dbhome_1
as_oracle() { docker exec -u oracle "$B" bash "/tmp/$1"; }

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
docker build --platform linux/amd64 --build-arg ROOTFS="$ROOTFS" -t "$TAG" image
docker run -d --name "$B" --platform linux/amd64 "$TAG" >/dev/null
until docker logs "$B" 2>&1 | grep -q "DATABASE IS READY TO USE!"; do sleep 1; done
docker cp db/bake-users.sh "$B:/tmp/bake-users.sh"
docker exec -u oracle "$B" bash /tmp/bake-users.sh
docker exec -u root "$B" bash -c 'D=$ORACLE_BASE/diag/rdbms/orclcdb/ORCLCDB
  rm -rf $D/{trace,incident,cdump,hm,alert,stage,sweep,metadata_pv}/* $ORACLE_BASE/diag/tnslsnr \
    $ORACLE_BASE/admin/ORCLCDB/adump/* $ORACLE_HOME/rdbms/audit/* $ORACLE_HOME/rdbms/log/* \
    $ORACLE_BASE/.container-initialized /tmp/listener.* /tmp/bake-users.sh /opt/penitent'
docker export "$B" | docker import - "$ROOTFS" >/dev/null
docker rm -f "$B" >/dev/null
docker build --platform linux/amd64 --build-arg ROOTFS="$ROOTFS" -t "$TAG" image
echo "Built $TAG"
