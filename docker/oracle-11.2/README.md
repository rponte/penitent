# Oracle Database 11.2 image for Penitent's tests

`ghcr.io/rponte/penitent-oracle:11.2.0.4-ee-al32utf8-slim` holds Oracle Database 11.2.0.4 Enterprise Edition, the last
11g release, with the database already created, in AL32UTF8 (#464). It also has a tag with the date of its build,
`-slim-<yyyymmdd>`, which the tests pin: `11.2.0.4-ee-al32utf8-slim-20261213` is the first. It exists for Penitent's tests only: it is not a general-purpose Oracle image,
and it is not supported by Oracle.

| | |
|---|---|
| Database | `ORCL`, service `ORCL`, no `DB_DOMAIN`; 11g has no container database |
| Release | 11.2.0.4.0, without a patch set update: no public image has one |
| Character sets | the tag's, national AL16UTF16 |
| Components | CATALOG, CATPROC and XDB, which XMLType needs on 11.2. No Java, Spatial, OLAP, Text, Multimedia, APEX, Workspace Manager or Enterprise Manager ("slim") |
| Platform | linux/amd64 only; on Apple Silicon it runs under Rosetta. Oracle Linux 7 slim |
| Size | about 330 MB compressed, 1.4 GB unpacked |
| First login | about 9 s on an Apple Silicon Mac, emulated, against 11 s for `gvenzl/oracle-xe:11-slim` (#464) |
| Memory | `sga_target` 1 GB, of which at least 600 MB for the shared pool (`shared_pool_size`), so that the dictionary's cursors stay in it (#420); `pga_aggregate_target` 384 MB |

## Using it

It follows the contract of [gvenzl's images](https://github.com/gvenzl/oci-oracle-xe), so Testcontainers'
`OracleContainer` takes it as a compatible substitute for `gvenzl/oracle-xe`:

- `ORACLE_PASSWORD` sets the password of SYS and SYSTEM;
- `APP_USER` and `APP_USER_PASSWORD` create a user, with the grants gvenzl's images give it;
- the log says `DATABASE IS READY TO USE!` once the database takes logins.

The image already has SYS, SYSTEM and the user `PENITENT_IT` identified by `Penitent_Test_2026`. Asking for those costs
nothing on start; any other password or user costs a few seconds of DDL on the container's first start.

The password is public: never expose the container outside a test. Passwords do not expire (`PASSWORD_LIFE_TIME
UNLIMITED` in the default profile), since the image is used long after it is built.

Automatic maintenance tasks, AWR snapshots and the maintenance windows' resource plan are off, so nothing runs in the
background of a test, and the dictionary's statistics are gathered at build time.

## Building it

```sh
docker/oracle-11.2/build.sh
```

It took about 6 minutes on an Apple Silicon Mac, emulated (#464). `BASE` names the image whose 11.2.0.4 home it uses (`babim/oracledatabase:11.2.0.4` by default, a
home installed from Oracle's 11.2.0.4.0 patch set on Oracle Linux 7.9), `RUNTIME` the image the database runs on
(`oraclelinux:7-slim`), `CHARSET` the database's character set (AL32UTF8 by default), and `TAG` the image it builds
(`penitent-oracle:11.2.0.4-ee-<charset>-slim` by default). The character set is also in the label
`io.github.rponte.penitent.oracle.charset`, and in the variable `PENITENT_ORACLE_CHARSET` of the image.

What it does:

1. In a container of `BASE`, turns the Oracle home's symbolic link into a plain directory at the same path,
   `/u01/app/oracle/product/11.2.0/EE`, which the binaries have as their `RPATH`: the `oracle` binary is setuid, so
   the loader ignores `LD_LIBRARY_PATH` for it, and the home anywhere else would need relinking. The setuid and setgid
   bits that `chown` clears are set again.
2. [`db/create-db.sh`](db/create-db.sh) creates the database with `CREATE DATABASE` and runs `catalog.sql`,
   `catproc.sql`, `catqm.sql` (XDB), `pupbld.sql` and `utlrp.sql`, without DBCA. A catalog script whose log has an
   `ORA-00600`, an `ORA-07445` or a lost session fails the build.
3. [`db/post-db.sh`](db/post-db.sh) locks the default accounts, makes passwords not expire, creates `PENITENT_IT`,
   turns off automatic maintenance tasks, AWR snapshots and the maintenance windows' resource plan, gathers the
   dictionary's statistics, and sets the memory.
4. [`db/shrink-db.sh`](db/shrink-db.sh) and [`db/swap-undo.sh`](db/swap-undo.sh) shrink the datafiles to what they use.
5. [`db/cleanup.sh`](db/cleanup.sh) removes logs and traces, and from the home what a running database does not use:
   the static libraries and objects only relinking needs, the installer, DBCA, tools and the parts of components the
   database does not have.
6. Copies `/u01` into a container of `RUNTIME` that has only `libaio` added and the user `oracle` with the base
   image's ids, so that the owners and the `oracle` binary's setuid bits are kept; exports it as one layer, builds
   [`image/Dockerfile`](image/Dockerfile) on it, starts it once and checks that the database is in `CHARSET`.

The build container runs with `--init`: without a process that reaps them, the database leaves zombie processes and
`shutdown immediate` hangs. The image uses [tini](https://github.com/krallin/tini) for the same reason, since
Testcontainers does not pass `--init`.

[`image/run.sh`](image/run.sh) starts the listener alongside the instance and registers the database with it as soon
as both are up, instead of waiting for the listener to find it.

## License

The Oracle binaries in this image are under the
[Oracle Technology Network License](https://www.oracle.com/downloads/licenses/standard-license.html), which allows
their use for developing and testing applications. They are not covered by Penitent's license. If you are not entitled
to use them, do not pull this image.
