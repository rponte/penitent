# Oracle Database 19c image for Penitent's tests

`ghcr.io/rponte/penitent-oracle:19.19.0.0-ee-al32utf8-slim` holds Oracle Database 19c Enterprise Edition on premises,
19.19, with the database already created, in AL32UTF8 (#677). It also has a tag with the date of its build,
`-slim-<yyyymmdd>`, which the CI pins: `19.19.0.0-ee-al32utf8-slim-20261229b` is the second build of that day, with the
automatic maintenance tasks and AWR snapshots off; `-20261229` had them on, as its base. It exists for Penitent's tests
only: it is not a general-purpose Oracle image, and it is not supported by Oracle.

The CI's other 19c is the Autonomous Database, which runs a later release update and its own restrictions: two bugs
showed only on premises, an `ORA-00600 [kope2_readstr232]` after `ALTER TYPE` (#416) and dictionary queries read
through PX servers (#674).

| | |
|---|---|
| Database | container database `FREE`, pluggable database and service `FREEPDB1` |
| Release | 19.19.0.0.0, the base's: Oracle's release updates come through My Oracle Support only |
| Character sets | AL32UTF8, national AL16UTF16 |
| Components | the base's: no Java (`JAVAVM`, `CATJAVA` and `XML` removed), `XDB` invalid |
| Time zone file | version 32, from 2018, the only one in the base, which still has Brazil's daylight saving time |
| Platform | linux/arm64 only, as its base: on an arm64 runner or an Apple Silicon Mac |
| Size | about 1.3 GB compressed, 5.2 GB unpacked, one layer |
| First start | about 20 s on GitHub's arm64 runner |

## Using it

Its base, [`dvtoever/oracle:19.3.0-ee-slim-faststart`](https://hub.docker.com/r/dvtoever/oracle), is a third party's
image built on gvenzl's scripts, so it follows [their contract](https://github.com/gvenzl/oci-oracle-free) and
Testcontainers' `OracleContainer` takes it as a compatible substitute for `gvenzl/oracle-free`. Unlike the 12.2 and
11.2 images, its database is initialized once, when the image is built: a container ignores `ORACLE_PASSWORD` and
`APP_USER`, and says so in its log. It has SYS, SYSTEM and the user `PENITENT_IT` identified by `Penitent_Test_2026`,
in `FREEPDB1`, at no cost on start; another password or user needs `resetPassword` or DDL of its own.

The password is public: never expose the container outside a test. Passwords do not expire (`PASSWORD_LIFE_TIME
UNLIMITED` in the default profile of the root and of `FREEPDB1`), since the image is used long after it is built.

Automatic maintenance tasks and AWR snapshots are off, in the root and in `FREEPDB1`, so nothing runs in the
background of a test, as on the 12.2 and 11.2 images. The memory is the base's: `sga_target` 2,384 MB, of which Oracle
gives the shared pool about 500 MB, and `pga_aggregate_target` 793 MB. Unlike 12.2's (#420), that shared pool keeps
the dictionary's cursors: `DictionaryQueriesTest` on a new container reloaded at most 306 library cache objects, counted
from the database's start, with 73 MB of the shared pool still free.

## Building it

```sh
docker/oracle-19c/build.sh
```

On an arm64 machine only. It took about 2 minutes on GitHub's `ubuntu-24.04-arm` runner. `BASE` names the base image
and `TAG` the image it builds (`penitent-oracle:19.19.0.0-ee-al32utf8-slim` by default).

What it does:

1. Starts the base, whose first start initializes the database with the tests' password.
2. [`db/prepare.sql`](db/prepare.sql), as SYS:
   - drops the objects Java's removal left in `FREEPDB1`, the trigger `SYS.OJDS$ROLE_TRIGGER$`, the public synonym
     `OJDS_NAMESPACE` and the packages `SYS.OJDS_NAMESPACE` and `SYS.OJDS_CONTEXT`. Without that, every `DROP USER`
     failed, of a new and empty user too, with `ORA-65047: Object SYS.OJDS_CONTEXT is invalid or compiled with errors
     in root`, the root having none of them; disabling the trigger was not enough (#677);
   - keeps passwords from expiring;
   - turns off the automatic maintenance tasks and AWR snapshots, in the root and in `FREEPDB1`;
   - creates `PENITENT_IT`, with the grants gvenzl's `APP_USER` has;
   - checks that a user with a type of its own is dropped.
3. Shuts the database down, exports the container's filesystem as one layer, and writes the base's configuration back
   on it: its environment, user, working directory, entrypoint and health check. A commit on top of the base would
   have added 2.3 GB of datafiles to its 7.5 GB.
4. Starts the image as Testcontainers does, and checks that no `SYS` object is invalid, that a user is dropped, that
   `PENITENT_IT` is open, that no maintenance task is enabled, and that the start logged no error.

## License

The Oracle binaries in this image are under the
[Oracle Technology Network License](https://www.oracle.com/downloads/licenses/standard-license.html), which allows
their use for developing and testing applications. They are not covered by Penitent's license. If you are not entitled
to use them, do not pull this image.
