#!/bin/bash
# Builds the image penitent-oracle:11.2.0.4-ee-<charset>-slim from the 11.2.0.4 home of the image in BASE, with the
# database in the character set CHARSET (AL32UTF8 by default). See README.md.
set -euo pipefail
cd "$(dirname "$0")"
BASE=${BASE:-babim/oracledatabase:11.2.0.4}
RUNTIME=${RUNTIME:-oraclelinux:7-slim}
CHARSET=${CHARSET:-AL32UTF8}
# tr, not ${CHARSET,,}: macOS ships bash 3.2
charset=$(printf %s "$CHARSET" | tr "[:upper:]" "[:lower:]")
TAG=${TAG:-penitent-oracle:11.2.0.4-ee-$charset-slim}
# named after the character set, so that two builds do not take each other's containers or root filesystem
ROOTFS=penitent-oracle-rootfs:11.2.0.4-$charset
B=penitent-oracle-11g-build-$charset
R=penitent-oracle-11g-runtime-$charset
H=/u01/app/oracle/product/11.2.0/EE
as_oracle() { docker exec -u oracle -e CHARSET="$CHARSET" "$B" bash "/tmp/$1"; }
SECONDS=0

docker rm -f -v "$B" "$R" >/dev/null 2>&1 || true
# --init: without a process that reaps them, the database leaves zombies behind and shutdown hangs.
docker run -d --init --name "$B" --user root --platform linux/amd64 --shm-size=1g --entrypoint /bin/bash "$BASE" \
  -c 'sleep infinity' >/dev/null
# The base image's home is installed as /u01/app/oracle/product/11.2.0/EE, through a symbolic link into
# /u01/app/oracle-product. It stays at that path, which its binaries have as their RPATH: the oracle binary is setuid,
# so the loader ignores LD_LIBRARY_PATH for it, and a home anywhere else would need relinking. chown clears the setuid
# and setgid bits the installer gives the oracle binary, so they are set again.
docker exec "$B" bash -c "rm -f /u01/app/oracle/product && mkdir -p /u01/app/oracle/product/11.2.0 \
  && mv /u01/app/oracle-product/11.2.0/EE $H && rm -rf /u01/app/oracle-product \
  && chown -R oracle:dba /u01/app/oracle && chmod 6751 $H/bin/oracle"
for f in db/*.sh; do docker cp "$f" "$B:/tmp/"; done
docker exec "$B" chmod 755 /tmp/create-db.sh /tmp/post-db.sh /tmp/shrink-db.sh /tmp/swap-undo.sh

as_oracle create-db.sh
as_oracle post-db.sh
docker exec -u oracle "$B" bash -c "ORACLE_HOME=$H ORACLE_SID=ORCL $H/bin/sqlplus -s / as sysdba <<<'shutdown immediate'"
as_oracle shrink-db.sh
as_oracle swap-undo.sh
docker exec "$B" bash /tmp/cleanup.sh
echo "database built and slimmed at ${SECONDS}s"

# The runtime: Oracle Linux 7 slim with what the database needs to run, the user oracle with the base image's ids, so
# that tar keeps the owners and the oracle binary's setuid bits, and /u01 copied over.
docker run -d --name "$R" --user root --platform linux/amd64 "$RUNTIME" sleep infinity >/dev/null
docker exec "$R" bash -c "yum install -y -q libaio tar >/dev/null && yum clean all >/dev/null && rm -rf /var/cache/yum \
  && groupadd -g 1000 dba && groupadd -g 1001 oinstall && useradd -u 1000 -g oinstall -G dba -m oracle"
docker exec "$B" tar -C / -cf - u01 | docker exec -i "$R" tar -C / --numeric-owner -xpf -
docker exec "$R" bash -c "mkdir -p /opt/penitent && rm -rf /tmp/* /var/log/*.log"
docker rm -f -v "$B" >/dev/null
docker stop "$R" >/dev/null
docker export "$R" | docker import --platform linux/amd64 - "$ROOTFS" >/dev/null
docker rm -f "$R" >/dev/null
docker build --platform linux/amd64 --build-arg ROOTFS="$ROOTFS" --build-arg CHARSET="$CHARSET" -t "$TAG" image

# A first start of the image, to check that it starts and that the database is in CHARSET; the container is thrown
# away, so the image keeps the state the build left.
docker run -d --name "$R" --platform linux/amd64 "$TAG" >/dev/null
for _ in $(seq 600); do
  docker logs "$R" 2>&1 | grep -q "DATABASE IS READY TO USE!" && break
  docker logs "$R" 2>&1 | grep -q "ERROR: the database did not start" && { docker logs "$R" | tail -50; exit 1; }
  sleep 1
done
docker logs "$R" 2>&1 | grep -q "DATABASE IS READY TO USE!" || { echo "the image did not start in 10 minutes"; exit 1; }
docker logs "$R" 2>&1 | grep "Started in"
docker exec "$R" bash -c 'sqlplus -s / as sysdba <<<"set heading off feedback off
select value from nls_database_parameters where parameter = '"'"'NLS_CHARACTERSET'"'"';"' | grep -qw "$CHARSET" \
  || { echo "the database is not in $CHARSET"; exit 1; }
# no password of the image may expire (#466)
docker exec "$R" bash -c 'sqlplus -s / as sysdba <<<"set heading off feedback off
select count(*) from (select 1 from dba_profiles where profile = '"'DEFAULT'"'
  and resource_name = '"'PASSWORD_LIFE_TIME'"' and limit <> '"'UNLIMITED'"'
  union all select 1 from dba_users where username in ('"'SYS', 'SYSTEM', 'PENITENT_IT'"') and expiry_date is not null);"' \
  | grep -qx "[[:space:]]*0" || { echo "a password of the image expires"; exit 1; }
docker rm -f "$R" >/dev/null
echo "Built $TAG in ${SECONDS}s"
