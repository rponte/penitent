# Oracle Database 12.2 images for Penitent's tests

`ghcr.io/rponte/penitent-oracle` holds Oracle Database 12.2.0.1 Enterprise Edition with the database already
created, in two character sets, one tag each:

| Tag | Character set | Why |
|---|---|---|
| `12.2.0.1-ee-al32utf8-slim` | AL32UTF8 | the character set Oracle creates by default since 12.2 |
| `12.2.0.1-ee-we8dec-slim` | WE8DEC | the narrowest single-byte set, which loses the most of what Java sends (#396) |

Each also has a tag with the date of its build, `-slim-<yyyymmdd>`, which the CI uses. They exist for Penitent's tests
only: they are not general-purpose Oracle images, and they are not supported by Oracle.

| | |
|---|---|
| Database | container database `ORCLCDB`, pluggable database and service `ORCLPDB1`, no `DB_DOMAIN` |
| Character sets | the tag's, national AL16UTF16 |
| Components | CATALOG, CATPROC, XDB and OWM. No Java, Spatial, OLAP, Text, Multimedia, APEX or EM Express ("slim") |
| Platform | linux/amd64 only; on Apple Silicon it runs under Rosetta |
| Size | about 715 MB compressed, 2.9 GB unpacked, in either character set |
| First login | about 15 s on an Apple Silicon Mac, emulated, in either character set |
| Memory | `sga_target` 1 GB, of which at least 600 MB for the shared pool (`shared_pool_size`), so that the dictionary's cursors stay in it (#420); `pga_aggregate_target` 384 MB |

## Using it

It follows the contract of [gvenzl's images](https://github.com/gvenzl/oci-oracle-xe), so Testcontainers'
`OracleContainer` takes it as a compatible substitute for `gvenzl/oracle-xe`:

- `ORACLE_PASSWORD` sets the password of SYS and SYSTEM;
- `APP_USER` and `APP_USER_PASSWORD` create a user in `ORCLPDB1`, with the grants gvenzl's images give it;
- the log says `DATABASE IS READY TO USE!` once `ORCLPDB1` takes logins.

The image already has SYS, SYSTEM and the user `PENITENT_IT` identified by `Penitent_Test_2026`. Asking for those costs
nothing on start; any other password or user costs a few seconds of DDL on the container's first start.

The password is public: never expose the container outside a test. Passwords do not expire (`PASSWORD_LIFE_TIME
UNLIMITED` in the default profile of the root and of `ORCLPDB1`), since the image is used long after it is built
(#466).

Automatic maintenance tasks and AWR snapshots are off, so nothing runs in the background of a test, and the
dictionary's statistics are gathered at build time.

## Building it

```sh
docker/oracle-12.2/build.sh                  # AL32UTF8
CHARSET=WE8DEC docker/oracle-12.2/build.sh   # WE8DEC
```

It took about 20 minutes on an Apple Silicon Mac, emulated, in either character set (#420). `BASE` names the image
whose 12.2.0.1 binaries it uses (`fabjordan/oracle12c:12.2.0.1-slim` by default, Oracle's own slim image of 2017
republished), `CHARSET` the database's character set (AL32UTF8 by default), and `TAG` the image it builds
(`penitent-oracle:12.2.0.1-ee-<charset>-slim` by default). The character set is also in the label
`io.github.rponte.penitent.oracle.charset`, and in the variable `PENITENT_ORACLE_CHARSET` of the image.

What it does:

1. In a container of `BASE`, unpacks the Oracle home and skips `execemx.sql`, because the slim home has no EM Express
   files and `catproc.sql` would fail with ORA-00600 registering them.
2. [`db/create-db.sh`](db/create-db.sh) creates the database with `CREATE DATABASE` and runs the catalog scripts with
   `catcon.pl`, as `catcdb.pl` would, without DBCA. A catalog script whose log has an `ORA-00600` or a lost session
   fails the build. A script that hangs does not, so watch the logs in `/tmp/catlogs` of the build container.
3. [`db/post-db.sh`](db/post-db.sh) locks the default accounts, creates and opens `ORCLPDB1`, turns off automatic
   maintenance tasks and AWR snapshots, gathers the dictionary's statistics, and sets the memory.
4. [`db/shrink-db.sh`](db/shrink-db.sh) and [`db/swap-undo.sh`](db/swap-undo.sh) shrink the datafiles to what they use.
5. [`db/cleanup.sh`](db/cleanup.sh) removes logs, traces and the parts of the home of components the database does not
   have.
6. Exports the container's filesystem as one layer, builds [`image/Dockerfile`](image/Dockerfile) on it, starts it
   once and creates `PENITENT_IT` with [`db/bake-users.sh`](db/bake-users.sh), checks that the database is in `CHARSET`, then exports and builds again.

The container runs with `--init`: without a process that reaps them, the database leaves zombie processes and
`shutdown immediate` hangs. The image uses [tini](https://github.com/krallin/tini) for the same reason, since
Testcontainers does not pass `--init`.

[`image/run.sh`](image/run.sh) starts the listener alongside the instance and registers the database with it as soon
as both are up, instead of waiting for the listener to find it.

## License

The Oracle binaries in this image are under the
[Oracle Technology Network License](https://www.oracle.com/downloads/licenses/standard-license.html), which allows
their use for developing and testing applications. They are not covered by Penitent's license. If you are not entitled
to use them, do not pull this image.
