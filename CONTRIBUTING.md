# Contributing

Thank you for considering a contribution. This page explains how to build Penitent, the rules the code follows, and
how to propose a change.

## Building

You need Java 17 or later and Docker. The tests start their own Oracle through Testcontainers, so there is nothing to install
or configure:

```
./mvnw verify
```

The first run downloads the Oracle image (`gvenzl/oracle-free`, about 1 GB compressed); after that the build takes
under a minute. The CI runs the same command. On a pull request, it runs each database once, on Java 21 with its own
driver, plus Java 17 and the driver 23 on 21c; the whole matrix, every database with every driver, runs on a push
to `main`. To run the whole matrix on a branch before its pull request is merged, as a change to a dictionary query
should: `gh workflow run CI --ref <branch>`. Each of these also runs Oracle 12.2 in `AL32UTF8` with `ojdbc8` of driver
19, which Oracle lists as having supported 12.2; 12.2 in `AL32UTF8` with driver 23, which Oracle never supported
there, as an application on 19c or later that calls a 12.2 too runs one driver for both; and 12.2 in `WE8DEC`. Each
fails the run as any other; not 12.2 with every driver. To cross 12.2 with every driver and Java, in both character
sets, as before a release or after a change to a dictionary query: `gh workflow run CI-legacy --ref <branch>`, about
16 jobs. Both run the same build, `build.yml`, each of whose jobs is named by its database and edition, its Java and
its driver's version, as `build / Oracle 26ai Free, Java 21, ojdbc17 23.26.4.0.0`.

The build always runs in the `en-US` locale and the `UTC` time zone, whatever your machine uses, so its result does
not depend on where it runs. The hostile cases are covered on purpose, by tests, as described below.

### Another JDBC driver

The Oracle JDBC driver is `provided`: the application chooses it, so the build runs against more than one. Two
properties pick it, and they are about different things:

| Property | What it chooses | Default |
|---|---|---|
| `oracle.jdbc.artifact` | the driver's artifact: `ojdbc17`, `ojdbc11`, `ojdbc10` or `ojdbc8`. The number is the Java version the jar is built for | `ojdbc17` |
| `oracle.jdbc.version` | the version of that jar, such as `21.24.0.0` or `19.33.0.0` | the Spring Boot BOM's, through its `oracle-database.version` property, which is the driver's version despite its name |

```
./mvnw verify -Doracle.jdbc.artifact=ojdbc11                                  # another artifact, same version
./mvnw verify -Doracle.jdbc.artifact=ojdbc11 -Doracle.jdbc.version=21.24.0.0  # an older driver
./mvnw verify -Doracle.jdbc.artifact=ojdbc10 -Doracle.jdbc.version=19.33.0.0  # the oldest one the build tests
```

Neither changes the database the tests connect to: see the next section. Each driver version comes in its own
artifacts: 23 in `ojdbc17`, `ojdbc11` and `ojdbc8`, 21 in `ojdbc11` and `ojdbc8`, and 19 in `ojdbc10` and `ojdbc8`.
They are the same code built for different Java versions, and no difference between them has ever shown up, so the CI
runs each version with its newest artifact only, the first of each list
([#304](https://github.com/rponte/penitent/issues/304)).

Where an older driver behaves differently, the library takes one code path for every version, usually by reading or
building the bytes of Oracle's types itself, as the `*Codec` classes in `internal.convert` do. Their Javadoc says
which driver needs it and why. A test named `same_as_driver_23` compares each codec with driver 23, the reference,
through `Driver23` in the tests, which calls driver 23 by reflection so that the tests still compile on older drivers,
where they skip themselves.

### Another database

The tests start Oracle AI Database 26ai by default. The `oracle.database.image` property starts another image instead, with any
driver:

```
./mvnw verify -Doracle.database.image=gvenzl/oracle-xe:21-slim-faststart                             # Oracle 21c
./mvnw verify -Doracle.database.image=gvenzl/oracle-xe:21-slim-faststart -Doracle.jdbc.artifact=ojdbc11 -Doracle.jdbc.version=21.24.0.0
./mvnw verify -Doracle.database.image=ghcr.io/oracle/adb-free:26.11.3.1                              # Oracle 19c
./mvnw verify -Doracle.database.image=ghcr.io/oracle/adb-free:26.11.3.1-26ai                         # Oracle 26ai, Autonomous
./mvnw verify -Doracle.database.image=gvenzl/oracle-free:23.9-slim-faststart                         # Oracle 23ai, 23.9
./mvnw verify -Doracle.database.image=ghcr.io/rponte/penitent-oracle:12.2.0.1-ee-al32utf8-slim-20261213 # Oracle 12.2, AL32UTF8
./mvnw verify -Doracle.database.image=ghcr.io/rponte/penitent-oracle:12.2.0.1-ee-we8dec-slim-20261213   # Oracle 12.2, WE8DEC
```

Oracle 12.2 has two images, as each proves what the other cannot, both Penitent's own, built from the binaries of
Oracle's image of 2017 (`docker/oracle-12.2`). The one in `AL32UTF8` holds any text, as `U+2028`, CJK or an emoji in
a `VARCHAR2` or a `CLOB`; it is the one to run day to day. The one in `WE8DEC`, a character set that is not Unicode,
as many 12.2 databases have one, such as `WE8ISO8859P1` or `WE8MSWIN1252`, proves what the library does with text it
must convert, as the JSON of the mocks; of the single-byte sets, it is the one that loses the most (#396). Both start
in about 15 seconds, and a pull request's CI runs the whole build on both. Both are only for `amd64`.

The 21c and 19c images are only for `amd64`: on an Apple Silicon machine they run emulated, slower but fine. The 19c
image is Oracle's Autonomous Database Free: it asks for 4 CPUs and 8 GB of memory, so give Docker at least that, and
it takes about a minute and a half to start, each time a module's tests begin. Its 26ai image, which the CI runs
in one job, with the default driver, runs natively on `arm64` too. `OracleUnderTest`, in the tests, starts either kind
of image and creates on the Autonomous Database the user that the other images create themselves; it reaches the
Autonomous Database over TLS, on port 1522, as the cloud only accepts it, trusting the wallet the container
generates. A fixture or a test
that needs what only 23ai has, such as SQL `BOOLEAN`, checks the database's version: the fixture with
`DBMS_DB_VERSION.VERSION`, as `V3__additional_types.sql` does, and the test with `assumeSqlBoolean()`, so that it
skips itself on an older database.

With `TESTCONTAINERS_REUSE_ENABLE=true`, as the CI runs, the build starts one container and every module's tests
reuse it. Each module's `OracleUnderTest` drops only what its own tests left, the users of its prefix
(`PENITENT_IT_CORE`, `PENITENT_IT_SPRING`, `PENITENT_IT_MOCKS`), their public synonyms and, in `penitent-test`, the
editions, and creates its test user again. The container then outlives the build, and the next build reuses it too;
remove it with `docker rm -f` when you are done.

So two modules can run their tests on one database at once, as two Maven builds
([#713](https://github.com/rponte/penitent/issues/713)): the core's, and the others'. The classes tagged
`instance-wide` change the database for every session, as `ALTER SYSTEM` does, or measure what another session's work
would change: leave them out of such a run, with `-DexcludedGroups=instance-wide`, and run them alone before, with
`-Dgroups=instance-wide`.

### Measuring how routines are described

Three reports in `penitent-core`'s integration tests measure what describing routines costs. They are reports, not
checks: time varies with the machine, so they run only when asked, never in the build nor in the CI, and each writes
its table to `target/`, ready for a pull request. `DictionaryQueriesTest`, which the build runs, pins the number of
queries.

```
./mvnw -pl penitent-core test -Dtest=DescribeTimingReport -Dpenitent.describe.report=true      # the test database
./mvnw -pl penitent-core test -Dtest=DictionaryReport -Dpenitent.dictionary.report=true        # an ERP's dictionary
./mvnw -pl penitent-core test -Dtest=ValidationAtScaleReport -Dpenitent.scale.report=true      # hundreds of interfaces
```

`DescribeTimingReport` times the first call of a method and `validate` against the test database, whose dictionary
is small: a few hundred routines. `DictionaryReport` builds a dictionary of an ERP's size first, and the optimizer
may choose another plan there: 2,000 packages of 20 to 30 routines each and 500 stand-alone functions in one schema,
500 packages in another, and a user who calls them through grants and private synonyms and sees about 575,000
arguments, with the dictionary's statistics gathered. It times the first call of a scalar, of a routine with
overloads and of an OBJECT, and `validate` of 30 methods of a package and of 30 stand-alone functions through
synonyms, in a session that compares in binary and in one that compares linguistically; and reads each dictionary
query's plan hash, time and buffer gets per execution from `V$SQL`, as the administrator, since `EXPLAIN PLAN` on the
dictionary's views needs privileges a regular user lacks. The table goes to `target/dictionary-report.md`, and each query's plan, from
`DBMS_XPLAN.DISPLAY_CURSOR`, to `target/dictionary-plans.txt`.

Run it, on every database of the matrix through `-Doracle.database.image`, for a change to a dictionary query, such
as a hint or a new join, and for a report of a slow first call: a plan hash that changes between `main` and the
branch is what to look at. To find it, save `main`'s `target/dictionary-report.md` outside `target/`, and run the
branch with `-Dpenitent.dictionary.baseline=` and that file's absolute path: the report then also compares the two,
before and after, with a plan hash or a number of queries or round trips that changed in bold. It matches a query by
what it reads, not by its SQL_ID, which changes with its text, and says when the dictionaries' sizes differ. Compare
the times only between runs on the same machine; the buffer gets depend on it much less. The properties `penitent.dictionary.packages`, `penitent.dictionary.functions` and
`penitent.dictionary.others` change the sizes, `penitent.dictionary.threads` the connections that compile at once, and
`penitent.dictionary.runs` the runs of each scenario.

Building takes about 35 s on 26ai, 2 and a half minutes on 19c and 5 on 21c, emulated on an Apple Silicon machine.
A smaller dictionary is quicker, but it is not the same: on 21c, with 500 packages in place of 2,000, the optimizer
chose another plan for `ALL_PLSQL_TYPE_ATTRS` in the session that compares linguistically, every time, so the sizes
default to the ERP's. On the 19c image, the Autonomous Database keeps the dictionary's statistics itself and refuses
to gather them, which the report says.

`ValidationAtScaleReport` builds the same dictionary and validates hundreds of interfaces at once, as validation at
startup does: one interface per generated package, reached through a private synonym, with 20 to 30 methods, overloads,
an `OUT`, an OBJECT every package shares and a RECORD of its own. For 100, 300 and 500 interfaces, on new proxies each
run, it times validating them one after another, as `PlsqlPackagesValidator` does, with each interface's time, the
dictionary queries by the view they read and the round trips; and validating them on threads, each interface on a task
of its own over a pool of as many connections, to tell whether validating in parallel would pay. A time that grows
faster than the number of interfaces is what to look at: the buffer gets and disk reads of each query, from `V$SQL`,
say which one. The table goes to `target/validation-at-scale-report.md`, and the plans of the largest run's queries to
`target/validation-at-scale-plans.txt`. The properties `penitent.scale.interfaces`, `penitent.scale.threads` and
`penitent.scale.runs` change the numbers of interfaces, of threads and of runs; the dictionary's are
`DictionaryReport`'s. Run it for a change to how a describe reads the dictionary, as #378 was found
([#377](https://github.com/rponte/penitent/issues/377)).

### The documentation site

The pages in `docs/` are plain Markdown, and [Zensical](https://zensical.org) builds them into the site, with the
navigation in `zensical.toml`. To see the site while you edit, you need Python 3:

```
scripts/docs.sh          # http://localhost:8000/penitent/, rebuilt on each change
scripts/docs.sh build    # into site/, failing on a broken link or anchor, as the CI does
scripts/docs.sh api      # regenerates the Javadoc at /api, after a change to the code
```

The first run creates a virtual environment in `.venv/`, ignored by git, with the version pinned in
`requirements-docs.txt`. Nothing is installed outside the repository. The site includes the aggregated Javadoc of the
modules at `/api`, generated into `docs/api/`, also ignored by git: `serve` generates it when it is missing, and
`build` always does. Run a single server at a time: a second `serve`, or a `build` while one serves, clears `site/`
under the first one.

The examples on the pages are checked by `./mvnw verify`, not by the site's build: see the rule on the
documentation's examples below.

The `Documentation` workflow builds the site on every push and pull request, and publishes it to
[rponte.github.io/penitent](https://rponte.github.io/penitent/) only after the `Release` workflow of a version tag
succeeds, so the site always describes the latest released version. Run it by hand from a tag to publish that tag's
site again.

### The demo

[`examples/spring-boot-demo`](examples/spring-boot-demo) is a Spring Boot application that shows the library at
work, each feature in an example with its tests. It is a project of its own, outside the library's build, with its own
Maven wrapper, and it needs Java 21. Its POM uses the last release of Penitent, from Maven Central; to run it against
your changes, install the snapshot and pass its version:

```
./mvnw install -DskipTests
cd examples/spring-boot-demo
./mvnw verify -Dpenitent.version=$(../../mvnw -q -f ../../pom.xml help:evaluate -Dexpression=project.version -DforceStdout)
```

The CI's `demo` job does the same on every pull request. A change of the library that breaks an example updates the
example in the same pull request. The `Release X.Y.Z` commit sets the demo's `penitent.version` to the new version,
and the `Release` workflow fails before publishing when it does not.

## Rules

- **Everything in English:** code, identifiers, messages, logs, Javadoc, comments, tests and documentation.
- **Strict:** when the Java side and the database disagree, the library fails with a message that says what it looked
  up and what exists. It never guesses, and never converts a value in a way that could lose information without an
  error.
- **Every behavior has a test against a real Oracle.** The integration tests live in
  `penitent-core/src/test/java/io/github/rponte/penitent/integration`, outside the library's package, so they only see
  the public API, as any user does. The PL/SQL they call is in `penitent-core/src/test/resources/db/fixtures`, as
  Flyway migrations: add a new file for a new feature.
- **The compatibility table changes in the same commit as the behavior.** Each row of
  [`docs/compatibility.md`](docs/compatibility.md) is backed by a test; add or update the row with the change.
- **The documentation's examples are checked by the build.** Each block in `docs/` is preceded by a hidden
  `<!-- snippet: name -->` that says where it comes from:
  - a `java` block is the region `// snippet: name` … `// end-snippet` of a `Docs*Test` class, and must match it;
  - a `text` block, such as an error message or a log, is read by a test with `Docs.assertPagesShow("page.md#name")`,
    which compares it with what the library printed;
  - an `sql` block is named `fixture`, and its lines must exist in the fixtures from `V15__documentation_examples.sql` on;
  - anything else is named `untested`.

  `DocsPagesTest` fails on a block without a name, a page that differs from its region, and a region no page shows.
  To change an example, change the region and the page together; to add one, write the region first.
- **Locale and time zone:** the driver derives the session's language, territory and time zone from the JVM. A new path
  where a value may cross the driver as text, or where a date or time crosses it, gets a case in `LocaleTest` or in
  `JvmTimeZoneTest`, which run the hostile settings explicitly. The build also runs
  [forbiddenapis](https://github.com/policeman-tools/forbidden-apis), which fails on any API that depends on the
  default locale, charset or time zone: pass `Locale.ROOT`, a charset or a zone explicitly.
- **Assertions on dates with a time zone:** AssertJ compares `ZonedDateTime` and `OffsetDateTime` by instant, so a lost
  region or offset would pass. Compare them with `equals`, as the `assertExactly` helpers do.
- **Spring is optional in `penitent-test`.** Its build runs the tests a second time with Spring off the classpath, the
  Surefire execution `without-spring`, as a project without Spring would. A test that needs Spring is annotated
  `@UsesSpring`, on its class or its method, and left out there: also when a run names its tests, as
  `-Dtest='io/github/rponte/penitent/mock/**/*Test'`, which then runs them all without Spring. A class must load
  without Spring to be filtered by its tag, so Spring's types stay out of the signatures of a class that has tests
  which do not need it, a lambda's included: keep them in a nested class of their own, as `MockFromInstanceTest` does.
- **Public API and internals:** what is under `io.github.rponte.penitent.internal` may change in any version, and is
  left out of the Javadoc. Everything else is API: it needs Javadoc, and the build fails on any Javadoc problem except
  missing `@param` and `@return` tags.
- **First make it work, then make it fast.** An optimization comes with a test that measures it, as
  `DictionaryQueriesTest` does for the queries to the dictionary.

## Proposing a change

- **Open an issue first** for a new feature, a bug, a change of behavior or of the API, or a design decision, so the
  design can be agreed before the code. The issue forms ask for what helps: the problem, the proposal, the
  alternatives and when it is done. A small fix goes straight to a pull request: a typo or a link in the
  documentation, the CI, the dependencies, or a refactoring that changes no behavior.
- Labels say the kind of issue (`bug`, `enhancement`, `documentation`, `design`) and the module (`core`, `spring`,
  `starter`, `mocks`).
- A pull request that settles an issue closes it, with `Closes #N` in its description.
- Keep a pull request to one topic. The CI must pass.
- Write the commit message as a short subject in the imperative, then a body that explains why.
- Add a line to the `Unreleased` section of [`CHANGELOG.md`](CHANGELOG.md) when the change is visible to users.

## Reporting a bug

Open an issue with the bug report form: it asks for the Oracle, driver and Java versions, the PL/SQL signature, the
Java interface, and the full message of the exception. If the bug is a security vulnerability, follow [`SECURITY.md`](SECURITY.md) instead.

## License

By contributing, you agree that your contributions are licensed under the [Apache License 2.0](LICENSE).
