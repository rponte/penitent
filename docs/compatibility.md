# Compatibility

Status of version `0.37.0`, measured on Java 17, 21 and 25, with Oracle AI Database 26ai
(`gvenzl/oracle-free:23.26.4`) and `ojdbc17`, version 23.26.4; the whole suite also runs with drivers 21.24.0.0
and 19.33.0.0, as [Driver versions](#driver-versions) details, and against
Oracle Database 23ai (23.9), Oracle 21c (21.3) and Oracle 19c (19.33) with every one of those drivers, and Oracle 12.2
(12.2.0.1) with drivers 19, 21 and 23, as [Database versions](#database-versions) details; and on Oracle's Autonomous Database Free, 26ai and 19c, over TLS, as
[Cloud](#cloud) details. Versions up to `0.22.0` need Java 21.

| Status | Meaning |
|---|---|
| ✅ **Validated** | Works as the row says, and has an active test in the library's build. A regression breaks the build. |
| ⚠️ **Validated, with a caveat** | Works as the row says, with a condition or a loss it names: by the session, by the driver or the database, as Oracle does, or measured by hand. |
| ❌ **Not supported** | Fails with an exception. "With a clear error" means a deliberate refusal, its message guaranteed by a test; without it, the message does not always explain the cause. |

The rows marked "with a clear error" are deliberate rejections: the rejection is the current behavior, and an active
test guarantees the message. There are no `@Disabled` tests left; the few plain "Not supported" rows are gaps without
a test.

For what each feature does, see the [documentation](README.md).

## Driver versions

The Oracle JDBC driver has a version of its own, apart from the database's: drivers 21 and 19 connect to Oracle 23ai
too. The number in the artifact, `ojdbc17`, `ojdbc11`, `ojdbc10` or `ojdbc8`, is the Java version the jar is built
for, not the driver version, and each driver version comes in its own set: `ojdbc17` only from 23 on, `ojdbc10` only
in 19. The artifacts of a version are the same code, so the build tests each version with its newest artifact, the
first one in the table; no difference between the artifacts of a version has ever shown up
([#304](https://github.com/rponte/penitent/issues/304)).

The build compiles for Java 17 and runs the whole suite on Java 17 and 21 with `ojdbc17` on every database, and on
Java 25 with `ojdbc17` on Oracle AI Database 26ai, as what Java 25 can change is the JVM's side, not the database's;
the other artifacts run on Java 21 ([#448](https://github.com/rponte/penitent/issues/448)). Oracle's JDBC Developer's Guide
lists `ojdbc17` for JDK 17, 19 and 21, `ojdbc11` of driver 21 up to JDK 19, and `ojdbc10` of driver 19 up to JDK 17:
Java 25 is measured, with driver 23, not listed by Oracle. On Java 25, the only warning is from the tests' own
libraries, ByteBuddy calling `sun.misc.Unsafe`; none from the driver, HikariCP or Spring.

| Driver | Artifacts | Status |
|---|---|---|
| 23.26.4 | `ojdbc17`, `ojdbc11`, `ojdbc8` | ✅ Validated: the whole suite, with `ojdbc17` |
| 21.24.0.0 | `ojdbc11`, `ojdbc8` | ✅ Validated: the whole suite, with `ojdbc11` and the differences below |
| 19.33.0.0 | `ojdbc10`, `ojdbc8` | ✅ Validated: the whole suite, with `ojdbc10` and the differences below |
| 18.x and older | `ojdbc8`, and older | ❌ Refused, when a proxy is created and on each connection ([#400](https://github.com/rponte/penitent/issues/400)): measured with `ojdbc8` 12.2.0.1 on Oracle 12.2, the library does not compile against it, and, with the library built as usual, it failed on every cursor (`Invalid column type: 2012`), every JSON value and the mocks' `verify` (`NoClassDefFoundError: oracle/sql/json/OracleJsonException`), and read an `INDEX BY` and a `CHAR` output back as nulls, without an error. Driver 18 was not measured, and is refused as older than 19 |

Before driver 23, the driver does some things differently. The library works around them, so that the same code
gives the same result on every version, except for two cases the driver cannot do at all. These apply to drivers 21
and 19:

| Before driver 23, the driver… | What the library does | Status |
|---|---|---|
| converts `LocalDateTime` and `LocalDate` through the JVM's time zone, in both directions: 02:30 on the day the clocks jump becomes 03:30 | Builds and reads the bytes of `DATE` and `TIMESTAMP` itself, without a time zone | ✅ Validated |
| has no `java.time` methods for intervals | Builds and reads the bytes of `INTERVAL` itself | ✅ Validated |
| fails with `ClassCastException` reading a `TIMESTAMP WITH LOCAL TIME ZONE` behind a pool | Reads the bytes itself (see driver 19 below), and asks the driver's own connection, not the pool's proxy, for the time zones | ✅ Validated |
| refuses the standard `Types.BOOLEAN` ("Invalid column type: 16"), and reads a `null` `BOOLEAN` as `false` | Binds `BOOLEAN` as `OracleTypes.PLSQL_BOOLEAN` on every version, and asks the driver whether the value was `null` | ✅ Validated |
| does not resolve `SCHEMA.TABLE%ROWTYPE`, because it puts the whole name in quotes | Binds `"SCHEMA".TABLE%ROWTYPE`, which every version resolves | ✅ Validated |
| cannot read a `BOOLEAN` column in a cursor opened in PL/SQL: it fails inside, before the library sees the data, and leaves the connection unusable. The database converts the column to `NUMBER` for such a driver only in a plain query, which a cursor is not | Cannot make it work, because the query is yours. It discards the connection, so that the pool replaces it, and fails with a `PlsqlExecutionException` that says so. Convert the column in the query, as in `CASE WHEN flag THEN 'Y' WHEN NOT flag THEN 'N' END`, which keeps `null`, and read it into a `Boolean` | ❌ Not supported, with a clear error; the conversion in the query is Validated |
| sends each element of a package `TABLE OF BOOLEAN` that is not `null` as `TRUE`, whatever the Java value: `0`, `Boolean.FALSE`, `-1` and `0.0` were measured | Cannot make it work, because no Java value reaches the database as `FALSE`. It refuses the send on the first call and with `validate`, with a `PlsqlMappingException` that names the ways around it ([#197](https://github.com/rponte/penitent/issues/197), [#224](https://github.com/rponte/penitent/issues/224)); reading such a collection is right. Send it with driver 23, or as numbers: see [A collection of BOOLEAN](types.md#a-collection-of-boolean) | ❌ Not supported, with a clear error |
| writes its error messages without the `ORA-` number and without the link to the error's page | Nothing: the messages reach you as the driver writes them. `getErrorCode()` is the same on every version | ✅ Validated |

Driver 19 also differs in the two types with a time zone. The library reads their bytes itself on every driver, as
driver 23 does, and builds them where driver 19 gets them wrong:

| Driver 19… | What the library does | Status |
|---|---|---|
| has no `toZonedDateTime()` for a `TIMESTAMP WITH TIME ZONE`, only methods that give an `OffsetDateTime` and lose the region | Reads the instant and the time zone from the bytes, and the region's name from the driver's `ZONEIDMAP`, the same table on every version | ✅ Validated |
| has no `zonedDateTimeValue` for a `TIMESTAMP WITH LOCAL TIME ZONE`, and converts it through `java.util.Calendar`, with a fixed offset of the session | Reads the database's local time from the bytes, and moves it to the session's time zone | ✅ Validated |
| stores a `TIMESTAMP WITH LOCAL TIME ZONE` attribute of an OBJECT, or element of a collection, at the value's local time without its offset: 10:30-03:00 became 10:30 UTC, three hours off, without any error | Builds the bytes itself, at the value's local time in the database's time zone. A parameter does not have the problem | ✅ Validated |

## Database versions

Penitent reads the same dictionary views and binds the same way on every database version, so nothing changes in your
code from one to another. The whole suite runs against each database below, with every driver above:

| Database | Image | Status |
|---|---|---|
| Oracle AI Database 26ai | `gvenzl/oracle-free:23.26.4-slim-faststart` (23.26.4) | ✅ Validated: the whole suite |
| Oracle Database 23ai | `gvenzl/oracle-free:23.9-slim-faststart` (23.9) | ✅ Validated: the whole suite |
| Oracle 21c | `gvenzl/oracle-xe:21-slim-faststart` (21.3) | ✅ Validated: the whole suite, with the differences below |
| Oracle 19c | `ghcr.io/oracle/adb-free:26.11.3.1` (19.33) | ✅ Validated: the whole suite, over TLS, with the differences below, and a RECORD's `NOT NULL` field sent `null`, which 19c reads wrong by default and Penitent refuses: see [below](#a-null-in-a-records-not-null-field-refused) |
| Oracle AI Database 26ai on the Autonomous Database | `ghcr.io/oracle/adb-free:26.11.3.1-26ai` (23.26.4.1) | ⚠️ Validated: the whole suite, over TLS, with `ojdbc17` in every build, and with every driver above measured once. See [Cloud](#cloud) |
| Oracle 12.2 | `ghcr.io/rponte/penitent-oracle:12.2.0.1-ee-al32utf8-slim-20261213` (12.2.0.1, AL32UTF8) and `ghcr.io/rponte/penitent-oracle:12.2.0.1-ee-we8dec-slim-20261213` (12.2.0.1, WE8DEC), built from Oracle's own binaries (`docker/oracle-12.2`) | ⚠️ Validated: the whole suite, in AL32UTF8 with drivers 19 and 23, and in WE8DEC with driver 23, on every build; with every artifact of drivers 19, 21 and 23, in both, on demand ([#445](https://github.com/rponte/penitent/issues/445)); with the differences below ([#256](https://github.com/rponte/penitent/issues/256)), and a RECORD's `NOT NULL` field sent `null`, which 12.2 reads wrong by default and Penitent refuses: see [below](#a-null-in-a-records-not-null-field-refused); on every pull request and push to `main`, not with every driver |
| Oracle 12.1 | none | ❔ Not measured: it has the views a package's types are read from, new in 12.1, and is not refused |
| Oracle 11.2 and older | none | ❌ Refused, on a connection's first use, by `validate` and as the mocks begin, with a message that names the version found ([#450](https://github.com/rponte/penitent/issues/450)): Oracle 11.2 has neither `ALL_PLSQL_TYPES`, `ALL_PLSQL_TYPE_ATTRS` nor `ALL_PLSQL_COLL_TYPES`, which a package's types are read from, as Oracle documents. Its editions, which the mocks are built on, are there, of types too, but enabled for every editionable type at once, without the `FOR` of 12.1 that the mocks write ([#454](https://github.com/rponte/penitent/issues/454)). Its support is [#257](https://github.com/rponte/penitent/issues/257) |

Oracle AI Database 26ai is the successor of Oracle Database 23ai: the same release, 23, under a new name from its
release update 23.26 on, reached with no database upgrade. Both report version 23, to the driver and to
`DBMS_DB_VERSION`, and Penitent treats them alike. Where this page says 23ai, as in "before 23ai", it means release
23, 23ai and 26ai. What is new in 23.26, such as `RESETTABLE`, is not in 23ai. 23.9, the last release update of 23ai,
runs the whole suite with every driver too ([#258](https://github.com/rponte/penitent/issues/258)).

Which driver works with which database, as every build tests them:

| Oracle JDBC driver | Oracle AI Database 26ai (23.26.4) | 26ai on the Autonomous Database (23.26.4.1) | Oracle Database 23ai (23.9) | Oracle 21c (21.3) | Oracle 19c (19.33) | Oracle 12.2 (12.2.0.1) |
|---|:---:|:---:|:---:|:---:|:---:|:---:|
| **23.x**: `ojdbc17`, `ojdbc11`, `ojdbc8` | ✅ | ✅ | ✅ | ✅ ² | ✅ ² | ✅ ² ³ |
| **21.x**: `ojdbc11`, `ojdbc8` | ✅ ¹ | ⚠️ ¹ | ✅ ¹ | ✅ | ✅ | ✅ ¹ ³ |
| **19.x**: `ojdbc10`, `ojdbc8` | ✅ ¹ | ⚠️ ¹ | ✅ ¹ | ✅ | ✅ | ✅ ¹ ³ |
| **18.x** and older | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ ⁴ |

✅ the build runs the whole suite with the version's first artifact, and the others are the same code built for an older Java · ⚠️ the whole suite ran once, by hand, with each artifact of the version, over TLS, as [Cloud](#cloud) details · ❔ not measured yet, on the [roadmap](roadmap.md) · ❌ refused, with a message that says why and what to use<br>
¹ except a `BOOLEAN` column in a cursor, which drivers before 23 cannot read, and a `TABLE OF BOOLEAN` sent, whose
`false` they send as `TRUE`, refused: see [Driver versions](#driver-versions).<br>
² except a `null` `BOOLEAN` that a `@PlsqlBlock` hands back as its `:result`, which driver 23 reads as `true` or `false`
before 23ai: Penitent warns, and [below](#a-null-boolean-from-driver-23-before-23ai) are the ways around it; a
routine's is read right.<br>
³ Oracle's [interoperability matrix](https://www.oracle.com/database/technologies/faq-jdbc.html) lists drivers 21
and 19 as having supported 12.2, and driver 23 as never supporting it. The build runs the whole suite on 12.2 with
`ojdbc8` of driver 19, and with `ojdbc17` of driver 23, which passes it too, without Oracle's support, as an
application on 19c or later that calls a 12.2 too runs one driver for both. On demand, as before a release, CI-legacy
runs it with every artifact of drivers 19, 21 and 23, `ojdbc17` on Java 17 and 21 too, in `AL32UTF8` and `WE8DEC`:
all 16 passed, driver 21 included ([#445](https://github.com/rponte/penitent/issues/445)).<br>
⁴ refused, with a message that names the drivers to use ([#400](https://github.com/rponte/penitent/issues/400)): driver 12.2, which Oracle lists for Database 12.2, failed on cursors, JSON and the mocks' `verify`, and read an `INDEX BY` back as nulls. See [Driver versions](#driver-versions).

Oracle 19c is measured on Oracle's Autonomous Database Free, the 19c image Oracle publishes for anyone to pull. It is
Enterprise Edition with a recent release update and the same PL/SQL as any other 19c. The tests run as a regular
user with the usual grants, and none of them depends on a feature of the Autonomous Database. Oracle 19c and 21c
behave the same in every test of the library.

Before 23ai, `BOOLEAN` exists only in PL/SQL. In PL/SQL it works as on 23ai: a parameter, a return value, an `OUT`,
the field of a RECORD and a block's `:result`, with `true`, `false` and `null`.

| Before Oracle 23ai… | What the library does | Status |
|---|---|---|
| the database has no SQL `BOOLEAN`: no `BOOLEAN` attribute of an OBJECT, no `BOOLEAN` column, no `select true` | Nothing to do: the database refuses the DDL or the query. Map the attribute or the column as `VARCHAR2` or `NUMBER`, which the library reads into a `Boolean`, by `Y`/`N` or `1`/`0` | ❌ Not supported by the database |
| with driver 23 or later, a `null` `BOOLEAN` that comes back, as a return value, an `OUT` or an `IN OUT`, reads as `true` or `false` | Calls the routine inside an anonymous block that hands the `BOOLEAN` back as a number, and reads it right, `null` included ([#138](https://github.com/rponte/penitent/issues/138)): see [below](#a-null-boolean-from-driver-23-before-23ai) | ✅ Validated |
| with driver 23 or later, a `null` `BOOLEAN` that a `@PlsqlBlock` hands back as its `:result` reads as `true` or `false` | Warns, once per method, in the `io.github.rponte.penitent.call` log, at `WARN`: the block's PL/SQL is yours, and is not rewritten. See [below](#a-null-boolean-from-driver-23-before-23ai) for the ways around it | ⚠️ Validated with a caveat |

### Two databases of different versions

An application may call an Oracle AI Database 26ai and an Oracle 12.2 from the same JVM, with one driver
([#440](https://github.com/rponte/penitent/issues/440)). Each call reads the versions of its own connection, so each
database takes its own path: on 12.2, a table's `%ROWTYPE` is found by its shape and a `BOOLEAN` that comes back goes
through a block with driver 23; on 26ai, neither.

| Two databases… | What the library does | Status |
|---|---|---|
| a proxy, or a set of `@EnablePlsqlPackages` interfaces, per database, each with its own `DataSource` | Each call takes its database's path: an OBJECT, a table's `%ROWTYPE`, a cursor and a `BOOLEAN`, `null` included, called on both alternately; in Spring, two `@EnablePlsqlPackages` naming their `DataSource`, validated on startup, each set joining the transaction of its own `DataSource`'s manager. Measured on 12.2 with 26ai, with drivers 19 and 23 | ✅ Validated |
| one proxy whose `DataSource` routes each call to either database, as Spring's `AbstractRoutingDataSource` does, with the same schema on both | The proxy describes each routine once, on whichever database comes first, and the description serves the other: the same calls pass in either order, a `%ROWTYPE` described by its shape on 12.2 sent by its name on 26ai and the other way around. The schemas must be the same: a routine that differs between the two is called as the first database has it | ⚠️ Validated, with the same schema |
| a `@PlsqlBlock` whose `BOOLEAN` `:result` comes back `null`, through one interface called on both | Warns, once per method, for the database before 23ai with driver 23, whichever database called the method first. Before, the first call decided, and a method called first on 26ai never warned for 12.2 | ✅ Validated |
| mocks of `penitent-test` on both, in one test | Not measured: each `PlsqlMocks` works on its own `DataSource`, with an edition of its own in each database, and the mocks on 12.2 are best-effort | ❔ Not measured |

The driver serves both databases. Oracle's matrix lists drivers 19 and 21 for 12.2, and its JDBC Developer's Guide for
26ai, 21c and 19c, so they are the ones Oracle supports for both; driver 23 passes the whole suite on 12.2 too, without
Oracle's support, as [Database versions](#database-versions) says. The two tests above run in the build's 12.2 jobs,
which start a 26ai beside it.

### A null BOOLEAN from driver 23 before 23ai

Driver 23 talks to a database before 23ai in a format of its own for a `null` `BOOLEAN`, and then reads the answer
by its length alone, without the null indicator the database sends: the `null` arrives as `true` or `false`, with
nothing to tell it apart, and `wasNull()` says it was not null. Drivers 21 and 19 read the same answer right. It
happens in versions 23.26.3 and 23.26.4, whatever the connection properties, and nothing on the JDBC side avoids it.
A test in the build pins the driver's behavior, so a fixed driver will show up there.

Only a `BOOLEAN` that is itself the return value, an `OUT` or an `IN OUT` is affected: one inside a RECORD's field or
a collection's element is read right, `null` included, as measured in
[#138](https://github.com/rponte/penitent/issues/138).

The block sets an `IN OUT`'s value before the call with a comparison, `(? = 1)`, and not with a `CASE`: Oracle 21c
(21.3) fails with `ORA-00600 [kollAdjustDuration - compile time VBL, run time RBL]` on a block that branches on a
run-time value, a `CASE` or an `IF`, before a call with a `JSON` `OUT` bind, with drivers 21 and 23. The same applies
to a `@PlsqlBlock` of yours that calls a routine with a `JSON` `OUT` on 21c
([#315](https://github.com/rponte/penitent/issues/315)).

**A routine's call reads it right.** With that driver and database, and only then, Penitent calls a routine that
hands a `BOOLEAN` back inside an anonymous block: a local `BOOLEAN` takes the value, and the block hands it back as
`1`, `0` or `NULL`, a number the driver reads right; an `IN OUT`'s value goes in the same way. It is documented
PL/SQL only, the routine runs once, with the same arguments in named notation, and an error it raises is reported
as the direct call's. The call log shows the block.

**A `@PlsqlBlock`'s `:result` is yours,** so Penitent does not rewrite it: it warns, once per method. Any of these
keeps the `null`:

1. **Use the driver of your database's version**, such as 21 against Oracle 21c or 19 against Oracle 19c: the whole
   suite passes with them, `null` included, and nothing else changes.
2. **Hand the value back as `VARCHAR2` or `NUMBER`.** Penitent reads both into a `Boolean`, `Y`/`N` and `1`/`0`
   by default, or the literals of `@PlsqlBoolean`, and keeps the `null`, so the Java method stays the same. A
   function of its own leaves the original one as it is for the PL/SQL that calls it:

   <!-- snippet: fixture -->
   ```sql
   FUNCTION is_active_yn(p_id NUMBER) RETURN VARCHAR2 IS
     l_active BOOLEAN := is_active(p_id);
   BEGIN
     RETURN CASE WHEN l_active THEN 'Y' WHEN NOT l_active THEN 'N' END;
   END;
   ```

   <!-- snippet: compatibility/boolean-as-text -->
   ```java
   @PlsqlRoutine("IS_ACTIVE_YN")
   Boolean isActive(long id); // null stays null
   ```

   Keep both `WHEN`s: with `ELSE 'N'`, a `null` would become `false`. Declare `Boolean`, not `boolean`, where the
   value can be `null`.

3. **Move to Oracle 23ai**, where driver 23 reads the native `BOOLEAN` right.

The second is the block's own: hand the value back as `CASE WHEN flag THEN 'Y' WHEN NOT flag THEN 'N' END`. Where
the PL/SQL guarantees the value is never `null`, driver 23 works as it is.

### A null in a RECORD's NOT NULL field: refused

Penitent refuses a `null` in a package RECORD's `NOT NULL` field, before the call, because a routine may read that
NULL as if it were not NULL, with no error ([#436](https://github.com/rponte/penitent/issues/436)). You can turn the
check off, at that risk, with [`CHECK_NOT_NULL_RECORD_FIELDS`](settings.md#features).

**The risk.** Whether a routine reads such a NULL right depends on the Oracle version and on the
`PLSQL_OPTIMIZE_LEVEL` the routine was compiled at:

| Oracle | Level 0 | Level 1 | Level 2, the default | Level 3 |
|---|---|---|---|---|
| 12.2 and 19c | ✅ | ❌ | ❌ | ❌ |
| 21c, 23ai and 26ai | ✅ | ❌ | ✅ | ✅ |

✅ reads it as NULL. ❌ reads it as not NULL: `p.a IS NULL` gives false, and `NVL(p.a, x)` gives NULL.

So on 12.2 and 19c, a routine compiled as usual decides wrong. In a real case, `DBMS_AQ.ENQUEUE` got a NULL
`EXPIRATION` past an `NVL` and failed with `ORA-25209`. A routine that writes into the field an expression of it, such
as `p.a := p.a + 1`, fails with `ORA-06502` instead.

**What is refused**, naming the field and the Java property:

- a `null` field, in an `IN` or an `IN OUT`, a nested RECORD, a collection's element and a `@PlsqlBlock`'s value;
- a RECORD sent `null` as a whole, which goes as a record of NULL fields
  ([#368](https://github.com/rponte/penitent/issues/368));
- a field left out with `@PlsqlIgnoreAttributes(writesNull = true)`, refused by `validate` and by the first call;
- in `penitent-test`, a stub's value, returned, set as an `OUT` or matched.

**To send such a record:**

1. **Fill the field.** Map it with a primitive, such as `int`, or give it the value the record starts with in PL/SQL,
   such as `DBMS_AQ`'s `NO_DELAY` (0), `NEVER` (-1) and `PERSISTENT` (1).
2. **Build the record in PL/SQL**, with a `@PlsqlBlock`: a record declared in the block, as `l pkg.r;`, starts with
   every field at its initial value. Assign only the fields Java sends, as `l.id := :id;`, and hand `l` on.
3. **Turn [`CHECK_NOT_NULL_RECORD_FIELDS`](settings.md#features) off**, to send the NULL as PL/SQL itself would. It is
   safe on 21c and later, for routines compiled at `PLSQL_OPTIMIZE_LEVEL` 2 or 3; on 12.2 and 19c, only at 0. Penitent
   then asks nothing and refuses nothing. In `penitent-test`, a stub may then return a whole record `null`; a NULL in
   one such field still fails, with `PLS-00567`, since PL/SQL cannot write that record in an expression.

**What PL/SQL itself lets in** ([#483](https://github.com/rponte/penitent/issues/483)). It refuses a NULL written
into one field, but accepts a NULL record, and then every field is NULL, the `NOT NULL` ones included:

<!-- snippet: untested -->
```sql
r.a := NULL;        -- PLS-00382, at compile time
r.a := p_value;     -- ORA-06502 at run time, when p_value is NULL
r := NULL;          -- accepted: r.a is NULL
RETURN NULL;        -- accepted, in a function that returns the record
take(NULL);         -- accepted, for a parameter of the record's type
```

The same holds for a field that is a record, a collection's element, and an element added by `EXTEND`. Drivers 19, 21
and 23 send a Java `null` the same way, and read a NULL record back as a record of NULL fields, never as `null`.

**How Penitent knows which fields are `NOT NULL`.** No view of the dictionary tells it, so Penitent asks the compiler,
with a block that never runs. It asks once per type, for every RECORD a method sends, in one round trip: in `validate`,
or on the method's first call ([#479](https://github.com/rponte/penitent/issues/479)). Validating 500 interfaces of a
dictionary of an ERP's size cost about 0.8 ms per interface on 26ai, and nothing measurable on 12.2. An `INDEX BY`
field and a `%ROWTYPE`'s fields are never `NOT NULL`, and are not asked about.

A RECORD with a field of `NATURAL`, `NATURALN`, `POSITIVE`, `POSITIVEN` or `SIGNTYPE` cannot be sent nor read: the
database does not describe it to the driver, `ORA-17060`, and Penitent refuses it before the call
([#478](https://github.com/rponte/penitent/issues/478)), as the table below says.

### Time zone files

Each database works out a region's offset, as `America/Sao_Paulo`'s, with its own time zone file, which only Oracle's
time zone patches and `DBMS_DST` update; Java does it with the JVM's. The images the build runs have these files,
measured with `V$TIMEZONE_FILE` ([#500](https://github.com/rponte/penitent/issues/500)):

| Database | Image | Time zone file | Brazil after 2019 |
|---|---|---|---|
| Oracle AI Database 26ai | `gvenzl/oracle-free:23.26.4-slim-faststart` | version 46 | without daylight saving time, as the JVM |
| Oracle Database 23ai | `gvenzl/oracle-free:23.9-slim-faststart` | version 43 | without daylight saving time, as the JVM |
| Oracle 21c | `gvenzl/oracle-xe:21-slim-faststart` | version 35 | without daylight saving time, as the JVM |
| Oracle 12.2 | `ghcr.io/rponte/penitent-oracle:12.2.0.1-ee-*-slim-20261213` | version 26 | with daylight saving time: an hour off in the months it covered, as December |

The 12.2 images keep the file that 12.2.0.1 shipped with, as a 12.2 database without the time zone patches has it.
The instant is kept on every version, so a value that only goes through PL/SQL and comes back is read right. What
differs is what PL/SQL sees of the wall time, as `TO_CHAR`, `EXTRACT` or a conversion to a `DATE` give it. Keep the
database's file current, with `DBMS_DST`, as Oracle's Globalization Support Guide describes; Penitent cannot tell
which of the two files is right.

## Cloud

Oracle's cloud runs Oracle two ways that matter here: the **Autonomous Database**, serverless or dedicated, and the
**Base Database Service**. Penitent does not open connections: it uses the application's `DataSource`, so how the
application connects, TLS, a wallet or a pool, is the application's, and nothing in the library depends on it
([#265](https://github.com/rponte/penitent/issues/265)).

**Measured: the Autonomous Database Free.** Oracle publishes the Autonomous Database as a container,
`ghcr.io/oracle/adb-free`, in 19c and in 26ai. It is the cloud service's database, Enterprise Edition with the
service's lockdown profile, `OLTP`, and `ADMIN` in place of `SYS`, but it is not the cloud: its lockdown may be milder
than the cloud's. On both, the build:

- connects over TLS on port 1522, as the cloud only accepts it, one-way, trusting the certificate of the wallet the
  container generates;
- runs the whole suite as a regular user that `ADMIN` creates, and the mocks with what `penitent-mock-admin.sql` asks
  of `ADMIN`: `ENABLE EDITIONS`, `CREATE ANY EDITION` and `DROP ANY EDITION`, then creating an edition, compiling into
  it, `ALTER SESSION SET EDITION` and dropping it.

On 26ai, the release update is 23.26.4.1, one revision after the 23.26.4.0 of the rest of this page. The 26ai job
of the build uses `ojdbc17`; drivers 21 and 19, and `ojdbc11` and `ojdbc8` of driver 23, ran the whole suite on it
once, over TLS, with the same result.

| Over TLS, with each driver… | What works | Status |
|---|---|---|
| one-way TLS, trusting the wallet's `truststore.jks` | drivers 23, 21 and 19, with no other jar | ✅ Validated: the build connects so |
| mutual TLS, with the wallet's `keystore.jks` too, the cloud's default | drivers 23, 21 and 19, with no other jar | ⚠️ Measured by hand |
| the wallet itself, `cwallet.sso`, with `TNS_ADMIN` or `wallet_location` | driver 23 with `oraclepki`; drivers 21 and 19 with `oraclepki`, `osdt_core` and `osdt_cert`, the same version as the driver. Without them, `ORA-17957: Unable to initialize the key store`, or no connection at all | ⚠️ Measured by hand |

The container's certificate names the container's host, not `localhost`, so the tests give it to the driver with
`ssl_server_cert_dn`; drivers 21 and 19 check the host name even with `ssl_server_dn_match` off. In the cloud, the
certificate names the host the application connects to, and this does not come up.

**Describing routines costs the same order.** `DictionaryReport`, on a dictionary of an ERP's size (see
`CONTRIBUTING.md`), on the 26ai Autonomous Database against the 26ai of the rest of this page, on the same machine:
the same queries and round trips in every scenario, and `NAME_RESOLVE` as fast, at the same buffer gets. The
Autonomous Database refuses to gather the dictionary's statistics, as on 19c, and the plans of the dictionary's views
change, all of them; none of them blows up, at 290 buffer gets an execution at most. The one that grew most,
`ALL_PLSQL_TYPE_ATTRS`, takes about half a millisecond more, once per method, as the library keeps what it
described; a `validate` of 30 methods of a package, the scenario that grew most, takes 4.2 ms at the median, from
3.4, and 6.4 ms at the 99th percentile, from 4.6. On the Autonomous Database, the optimizer, not the library, chooses
these plans, and changed one of them between its first execution and the next.

**Expected: the Base Database Service.** It is a regular Enterprise Edition database, 19c or 26ai, on a machine
Oracle manages, with `SYS` and the usual network access. Nothing in it is specific to Penitent beyond what the 19c and
26ai rows above measure, and the edition does not matter: the 19c above is Enterprise Edition already.

**Not measured: the cloud itself,** on [Not measured](#not-measured).

## Scalar types as parameters and return values

| Oracle type | Java type | Status |
|---|---|---|
| `NUMBER` | `BigDecimal`, `Integer`, `Long`, `Double`, `int` | ✅ Validated |
| Any scalar, as a parameter, an `OUT`, an `IN OUT` or a return value, in `Object` ([#441](https://github.com/rponte/penitent/issues/441)): refused by `validate` and before the call, naming the Oracle type and the Java types to declare, as `LocalDateTime` or `LocalDate` for a `DATE`. Before, it received the driver's value, which depended on the path, the version and the driver: a `java.sql.Date` for a `DATE`, its time hidden by its `toString()`, where an attribute gave a `LocalDateTime`; a `BigDecimal` for a `BOOLEAN` on 21c and on 12.2 with driver 23; a driver's proxy for a LOB. Sent, a value with a time zone went into a `DATE` or a `TIMESTAMP` without it, and one without into a `TIMESTAMP WITH TIME ZONE`, which the declared types refuse | `Object` | ❌ Not supported, with a clear error |
| `NUMBER` | `Float`, `float` | ✅ Validated |
| `NUMBER` | `Short`, `short`, `Byte`, `byte`, `BigInteger`: a value that does not fit, or a fraction in `BigInteger`, is `PlsqlMappingException` instead of being rounded | ✅ Validated |
| `BINARY_INTEGER`, `PLS_INTEGER` | `Integer` | ✅ Validated |
| `BINARY_INTEGER`, `PLS_INTEGER` and their subtypes, such as `NATURALN` or `SIMPLE_INTEGER`, as an `IN OUT` ([#488](https://github.com/rponte/penitent/issues/488)): any value but `null` failed with `ORA-17012` before | `Integer`, `Long`, `BigDecimal` | ✅ Validated |
| A RECORD with a field of an integer subtype with a `RANGE`: `NATURAL`, `NATURALN`, `POSITIVE`, `POSITIVEN` and `SIGNTYPE`, a package's subtype of one, and a `SUBTYPE ... IS PLS_INTEGER RANGE`, even one of `PLS_INTEGER`'s whole range ([#478](https://github.com/rponte/penitent/issues/478)). The database does not describe such a record to the driver, which asks for its shape with `SYS.DBMS_PICKLER`, and the driver fails with `ORA-17060` whether it sends the record or reads it back: an `IN`, an `OUT`, an `IN OUT`, a return value, a collection's element, a nested record and a `@PlsqlBlock`'s value, on 12.2, 23ai and 26ai, with drivers 19 and 23. The dictionary names every integer subtype alike, so Penitent asks the driver to describe a RECORD with such a field, once per type, and refuses it if it cannot, by `validate` and before the call, so that a routine that returns one never runs: the message names its integer fields, one of which is the cause. A field of `PLS_INTEGER`, `BINARY_INTEGER`, `SIMPLE_INTEGER`, `PLS_INTEGER NOT NULL` or a subtype without a `RANGE` is described, and goes | Declare the field `PLS_INTEGER`, or build the record in a `@PlsqlBlock` from scalars, where PL/SQL checks each `RANGE` | ❌ Not supported, with a clear error |
| `FLOAT`, `BINARY_DOUBLE`, `BINARY_FLOAT` as return value | `BigDecimal`, `Double`, `Float` | ✅ Validated, with `NLS_TERRITORY` `AMERICA` and `BRAZIL` |
| `BINARY_DOUBLE_NAN` as return value | `Double` | ✅ Validated |
| `NaN` and the infinities sent to a `BINARY_DOUBLE` or a `BINARY_FLOAT`: as `IN`, `IN OUT`, an attribute of an object type, an element of a collection and a parameter of a block, bound through the driver's `setBinaryDouble` and `setBinaryFloat` | `Double`, `Float` | ✅ Validated, on drivers 23, 21 and 19 |
| A number sent to a `BINARY_DOUBLE` or a `BINARY_FLOAT` that the type holds, exactly or as its shortest decimal, as `0.1`, `2⁵³` or `42`: as `IN`, `IN OUT`, a return value of a stub, an attribute of an object type, a field of a RECORD, an element of a collection and a block's composite ([#508](https://github.com/rponte/penitent/issues/508)). Before, an attribute or an element took only the type's own `Double` or `Float`, and failed in the driver with any other number, `42` included, with `ORA-17059` or `ORA-17068` | `Long`, `Integer`, `Short`, `Byte`, `BigInteger`, `BigDecimal`, a numeric `String`, `Double`, `Float`, a `Boolean` of numeric literals | ✅ Validated, sent as the type's `Double` or `Float` |
| A number sent to a `BINARY_DOUBLE` or a `BINARY_FLOAT` that the type does not hold, as `9007199254740993` to a `BINARY_DOUBLE`, `16777217` or `1.23456789` to a `BINARY_FLOAT`, a `Double` `1e300` to a `BINARY_FLOAT`, on every path above ([#508](https://github.com/rponte/penitent/issues/508)). Before, it arrived as the nearest value the type holds, `9007199254740992`, `1.2345679` or an infinity, without an error | `Long`, `Integer`, `BigInteger`, `BigDecimal`, a numeric `String`, `Double` to a `BINARY_FLOAT` | ❌ Refused with `PlsqlMappingException`, before the call, naming the value and what it would arrive as |
| A whole `BINARY_DOUBLE` beyond 2⁵³, or `BINARY_FLOAT` beyond 2²⁴, read into an integer type, as a return value, an `OUT`, an `IN OUT`, an OBJECT's attribute, a RECORD's field, a collection's element and a cursor's column ([#520](https://github.com/rponte/penitent/issues/520)): the value the type holds, 2⁶⁰ as `1152921504606846976` and 2⁴⁰ as `1099511627776`, on 23ai, 26ai, 21c and 12.2, with drivers 19, 21 and 23. Before, it was read through its shortest decimal, `1152921504606847000` and `1099511600000`, without an error | `Long`, `Integer`, `Short`, `Byte`, `BigInteger` | ✅ Validated |
| `NaN` or an infinity sent to a `NUMBER`: as a parameter, an attribute of an object type and an element of a collection. Before [#570](https://github.com/rponte/penitent/issues/570), an attribute's and an element's reached the driver, which failed with `Invalid Input Number` | `Double`, `Float` | ❌ Rejected with `PlsqlMappingException`, before the call, naming where the value is: `NUMBER` holds neither |
| `NaN` or an infinity sent to a `VARCHAR2` or another text type. Before [#570](https://github.com/rponte/penitent/issues/570), the refusal said it had a fraction | `Double`, `Float` | ❌ Rejected with `PlsqlMappingException`, before the call: its text would be Java's, `NaN` or `Infinity`, which no routine reads as a number |
| A number at `NUMBER`'s edges, a magnitude of `1E-130` and of `9.` followed by 40 nines `E+125`, positive and negative, and 0 | `BigDecimal`, `BigInteger`, `Double` | ✅ Validated: arrives exactly |
| A number beyond `NUMBER`'s range, too large or too small, as a parameter, `IN OUT`, an attribute, an element or a block's parameter. Before #141's fix, the driver refused it while binding with a message of its own: `ORA-17001`, SQLState `72000`, with driver 23, "Internal Error", SQLState `99999`, with drivers 21 and 19, `ORA-17059` for an attribute, and a bare `IllegalArgumentException` for a `Double` | `BigDecimal`, `BigInteger`, `Double`, `Float` | ❌ Refused with `PlsqlMappingException`, before the call, naming the value and where it is, the same on every driver; a `BINARY_DOUBLE` or `BINARY_FLOAT` takes it |
| A number with more digits than `NUMBER` holds | `BigDecimal` | ⚠️ Validated: digits beyond 40 dropped, with no error, as Oracle does |
| `VARCHAR2` | `String`, enum by `name()`, `Boolean` by `Y`/`N` | ✅ Validated |
| `VARCHAR2` up to 32 KB | `String` | ✅ Validated |
| A routine's `VARCHAR2`, `CHAR`, `LONG`, `RAW` and `LONG RAW` parameter up to the 32,767 bytes PL/SQL holds ([#215](https://github.com/rponte/penitent/issues/215)), a text counted in the database's character set, one-byte and two-byte characters: `IN`, and `IN OUT` past the 32,766 bytes where the driver sends a LOB, which failed with `ORA-17012`; two `IN OUT` texts in one call, one at the limit and one short; `null` and empty | `String`, `byte[]` | ✅ Validated |
| A routine's `NVARCHAR2` and `NCHAR` parameter, sent and read in the national character set, as Oracle recommends, up to 16,383 characters in `AL16UTF16` of any width, an emoji counting two, `IN`, `IN OUT`, `OUT` and return value ([#215](https://github.com/rponte/penitent/issues/215)): sent in the database's character set, a text of more than 10,922 characters of three bytes failed, a return value of 16,383 failed with `ORA-06502`, an `NCHAR` `IN OUT` failed from 10,922, and a database of a character set other than Unicode lost what it cannot hold | `String` | ✅ Validated |
| An `NCLOB` parameter and attribute, sent in a temporary `NCLOB` ([#215](https://github.com/rponte/penitent/issues/215)), above 32 KB, with CJK, accents and an emoji, both ways: a temporary `CLOB`, in the database's character set, lost in a database other than Unicode what it cannot hold | `String` | ✅ Validated |
| A routine's text or bytes parameter above what PL/SQL holds, `IN` and `IN OUT` ([#215](https://github.com/rponte/penitent/issues/215)): refused before the call, naming the parameter, the size, and a `CLOB`, a `BLOB` or an `NCLOB`, where it failed with `ORA-06502` as if the routine had raised it, or `ORA-17012`; a block's bind is not checked, and goes into a `CLOB` variable whole | `String`, `byte[]` | ❌ Not supported, with a clear error |
| A text or bytes longer than an attribute of an OBJECT, a field of a RECORD or a column of a `%ROWTYPE` declares, `IN` and `IN OUT` ([#431](https://github.com/rponte/penitent/issues/431)): refused before the call, naming it, its declaration and the value's length, the same in `AL32UTF8` and `WE8DEC`; counted as Oracle counts, characters for `CHAR` semantics, an emoji one, bytes in the database's character set for `BYTE`, characters of UTF-16 for `NVARCHAR2` and `NCHAR`, an emoji two, bytes for a `RAW`, blanks at the end included. The driver counted bytes only: a `VARCHAR2(10 CHAR)` took 18 characters in `AL32UTF8` and refused them with `ORA-17072` in `WE8DEC`. A collection's element: see [#458](https://github.com/rponte/penitent/issues/458) | `String`, `byte[]` | ❌ Not supported, with a clear error |
| A collection's element longer than its type declares, a parameter's or an attribute's, schema-level or a package's, `TABLE OF` and `VARRAY`, at any depth, `IN` and `IN OUT` ([#458](https://github.com/rponte/penitent/issues/458)): refused before the call, naming its position, its collection, its declaration and the value's length, counted as an attribute is. Measured on 26ai and 12.2: in `AL32UTF8` the driver let a `VARCHAR2(3 CHAR)`'s element of 4 characters in, up to 12 bytes; in `WE8DEC`, and for `BYTE`, `CHAR`, `NVARCHAR2` and `RAW` everywhere, it refused with `ORA-17072`, naming neither the collection nor the length | `String`, `byte[]` | ❌ Not supported, with a clear error |
| A text with a character the database's character set cannot hold, as an emoji, a `€` or a Chinese character in `WE8DEC` ([#460](https://github.com/rponte/penitent/issues/460)): refused before the call, naming the point, the character, the set and what Oracle would put instead. Measured on 12.2 in `WE8DEC`: a parameter `IN` and `IN OUT`, a `CHAR`, a `CLOB`, an attribute, a field, a `%ROWTYPE`'s column, a collection's element and a block's bind each got `¿` in its place, silently; an `NVARCHAR2`, an `NCHAR` and an `NCLOB` held it. Nothing is checked in `AL32UTF8`, which holds every character | `String` | ❌ Not supported, with a clear error |
| `VARCHAR2` with a value other than `Y` and `N` | `Boolean` | ❌ Validated: `PlsqlMappingException` citing the value |
| `VARCHAR2` | `char`, `Character`: a text with more than one character is `PlsqlMappingException` | ✅ Validated |
| `VARCHAR2` | `UUID`, as the 36-character text | ✅ Validated |
| Return value | `Optional<T>` of any supported type: empty on `NULL`, a collection's included ([#213](https://github.com/rponte/penitent/issues/213)) | ✅ Validated |
| Parameter | `Optional<T>`: rejected, a parameter that may be absent is `null` | ❌ Not supported, with a clear error |
| `CHAR`, `NVARCHAR2` | `String` | ✅ Validated |
| A routine's `OUT` and `IN OUT` `CHAR` and `NCHAR` ([#216](https://github.com/rponte/penitent/issues/216)), which PL/SQL pads to the bind's 32,767 characters, 16,383 for an `NCHAR`: the trailing blanks, U+0020 only, taken off, the routine's own with them; a tab, a line break, a no-break space, a NUL and leading blanks kept; blanks only as `""`, `NULL` and `''` as `null`; a value longer than a `%TYPE`'s declared length, and of 32,767 bytes, whole; read as a `Character`, an enum and with `@PlsqlBoolean`; a stub of `penitent-test` setting one. A return value, an attribute, a field, an element of a collection and a cursor's column of `CHAR(5)` keep what Oracle gives, padded to 5 | `String` | ✅ Validated |
| A bind of an anonymous block passed straight to a routine's `OUT CHAR` ([#216](https://github.com/rponte/penitent/issues/216)): padded to 32,767, the block declaring no type; `RTRIM(v, ' ')` in the block | `String` | ⚠️ Validated: padded |
| `ROWID`, `UROWID` | `String`. PL/SQL takes a `ROWID`'s text without checking it, a text that is not one included, as it does in a block; SQL's `CHARTOROWID` refuses it with `ORA-01410`, and a `UROWID` parameter too, measured on 26ai | ✅ Validated |
| Short `CLOB` | `String` | ✅ Validated |
| `CLOB` above 32 KB, as parameter, return value and `OUT`: the value goes in a temporary LOB, freed when the call ends | `String` | ✅ Validated |
| `CLOB` | `java.sql.Clob`, read as a copy in memory that does not depend on the connection | ✅ Validated |
| `BLOB`, including above 32 KB | `byte[]`, `java.sql.Blob` (a copy in memory) | ✅ Validated |
| `RAW` | `byte[]` | ✅ Validated |
| `RAW` and `LONG RAW`, as a parameter, an `IN OUT`, an `OUT`, a return value, an attribute or a collection's element ([#496](https://github.com/rponte/penitent/issues/496)): refused by `validate` and before the call, saying to declare a `byte[]`, as a `String` is. Before, the driver sent a `Character` as a text of one character, which Oracle read as hexadecimal: `'b'` reached the routine as the byte `0x0B`, without an error; read, the call failed after the routine had run, with `cannot convert [B to String` | `char`, `Character` | ❌ Not supported, with a clear error |
| `RAW` and `LONG RAW` declared as any type but `byte[]`, each type Penitent carries on every path ([#503](https://github.com/rponte/penitent/issues/503)): a parameter, a return value, an `OUT` and an `IN OUT` of either, an attribute and a collection's element sent and read, a cursor's column of either, alone and in a record; refused by `validate` and before the call, saying to declare a `byte[]` or a converter whose database type is `byte[]`, which works on every one of these paths whatever its Java type, as a `UUID` in 16 bytes; a converter to a `String` is refused. Measured before on 23ai, 26ai, 21c and 12.2 with drivers 19, 21 and 23: an enum and a `Boolean` went as their text, which Oracle read as hexadecimal, an enum's `CAFE` as the bytes `0xCAFE` and `@PlsqlBoolean("1", "0")`'s `true` as `0x01`, without an error; a read failed after the routine had run, with `cannot convert [B to ...`; the others failed with `PLS-00306`, `ORA-17012`, `ORA-17059` or `ORA-22922`. A `java.sql.Blob`, read from a `RAW` before, is refused too: a `RAW` takes one type. A `@PlsqlBlock` does not name its binds' Oracle types, and sends what it is given | any type but `byte[]`: an enum, `Boolean`, `UUID`, a number, a date or a time, `Duration`, `Period`, `java.sql.Blob`, `java.sql.Clob` | ❌ Not supported, with a clear error |
| `LONG` ([#124](https://github.com/rponte/penitent/issues/124)), Oracle's legacy text type: a cursor's column of 2 MB with a column after it, and `null`; `ALL_VIEWS.TEXT` of a view above 32 KB; `IN`, return value, `OUT` and `IN OUT` up to 32,767 bytes, and `null`; a RECORD's field and a collection's element up to 32,760 bytes; `validate`; a stub of `penitent-test` returning it, setting it as an `OUT` and matching it as an argument, above 8,000 characters | `String` | ✅ Validated |
| `LONG RAW` ([#124](https://github.com/rponte/penitent/issues/124)): a cursor's column of 2 MB with a column after it, and `null`; `IN`, return value, `OUT` and `IN OUT` up to 32,767 bytes, and `null`; `validate`; a stub returning it and setting it as an `OUT` | `byte[]` | ✅ Validated |
| `RAW` and `LONG RAW` declared as a `String`, sent or read ([#124](https://github.com/rponte/penitent/issues/124)): a return value, an `OUT`, an `IN OUT`, an `IN`, a cursor's column in a record and alone, a collection's element, an OBJECT's attribute, a RECORD's field; refused before the call and by `validate`, where every read was refused after the routine ran, and a `LONG RAW` return value came back as hexadecimal text | `String` | ❌ Not supported, with a clear error |
| `LONG RAW` as a RECORD's field, read or sent, and as a collection's element sent, as `IN` and `IN OUT` ([#124](https://github.com/rponte/penitent/issues/124)): Oracle fails with `ORA-00600` reading the field, the driver with `ORA-17072` sending either, whatever the value; refused before the call and by `validate`, naming `RAW(32767)` or `BLOB` | `byte[]` | ❌ Not supported, with a clear error |
| A collection of `LONG RAW` read, as a return value and an `OUT`, with a `NULL` element | `List<byte[]>` | ✅ Validated |
| A collection of `CLOB`, `NCLOB` or `BLOB` sent ([#509](https://github.com/rponte/penitent/issues/509)): a schema-level `TABLE OF` and `VARRAY`, a package's `TABLE OF`, as an `IN`, an `IN OUT`, an OBJECT's attribute, a RECORD's field and a block's bind with `@PlsqlType`; an empty text, apart from `NULL`, and above 32 KB, with characters beyond the BMP and 40,000 bytes. Before, each element failed in the driver with `ORA-17059`, whatever its value; on 23ai, 26ai, 21c and 12.2, with drivers 19, 21 and 23 | `List<String>`, `List<byte[]>` | ✅ Validated |
| On Oracle 12.2, a RECORD's `LONG` field, read or sent ([#341](https://github.com/rponte/penitent/issues/341)): it carried 100 bytes, and from 255 on, read, Oracle failed with `ORA-00600 [kopp2pic661]` and `ORA-07445`, which closed the connection, and sent, the driver with `ORA-17072`; refused before 18c, before the call and by `validate`, naming `VARCHAR2(32767)` or `CLOB`. A collection of `LONG` works there | `String` | ❌ Not supported, with a clear error |
| `XMLTYPE` as an `IN`, an `OUT`, an `IN OUT` and a return value ([#386](https://github.com/rponte/penitent/issues/386)): refused by `validate` and before the first call, naming the parameter, and a `CLOB`, a `VARCHAR2` or a `@PlsqlBlock` that converts with `XMLTYPE(:doc)` and `getClobVal()`. Before, `validate` passed, and the database failed with `PLS-00306` or `PLS-00382`, with Oracle's XML jars or without | `String` | ❌ Not supported, with a clear error |
| `BFILE`, a `REF` and `VECTOR` as an `IN`, an `OUT`, an `IN OUT` and a return value ([#490](https://github.com/rponte/penitent/issues/490)): refused by `validate` and before the call, naming the parameter and a `@PlsqlBlock` that converts the value, with `BFILENAME`, `REF` and `DEREF`, or `TO_VECTOR` and `FROM_VECTOR`, which work. Before, sent and asked for as text, the call failed at the database with `PLS-00306` or `PLS-00382`. A parameter of such a type left out of the call, with `DEFAULT`, is not bound, and the call runs | `String`, `byte[]` | ❌ Not supported, with a clear error |
| A RECORD's `LONG` field, which the dictionary names `PL/SQL LONG`, checked as a text: read into a date, refused as for a `VARCHAR2` ([#199](https://github.com/rponte/penitent/issues/199)) | `String` | ✅ Validated |
| `NULL` in `CLOB` and `BLOB` | `null` | ✅ Validated |
| `DATE` | `LocalDate` | ✅ Validated |
| `DATE` | `LocalDateTime` | ✅ Validated |
| `DATE` | `java.sql.Date`, by its date, in every path: a parameter, an `OUT`, an `IN OUT`, a return value, an attribute, a field, an element, a cursor's column, a single-column cursor, a block's bind and `:result`; sent at midnight without the JVM's time zone, on a day without a midnight too; from a `TIMESTAMP` as a `LocalDate` reads it. Before #204, it was sent in the JVM's zone, `2018-11-04` as `01:00` in São Paulo, and refused after the call as an element, a cursor's column or from a `TIMESTAMP` ([#204](https://github.com/rponte/penitent/issues/204)) | ✅ Validated |
| `DATE` or `TIMESTAMP` as an `IN OUT` | `LocalDateTime`, `Timestamp` or `java.util.Date` for a `DATE`, its fraction dropped as in an `IN`; `LocalDate` or `java.sql.Date` for a `TIMESTAMP`, at midnight. Before #204, the driver refused them with `ORA-17012` | ✅ Validated |
| None: no Oracle type holds a time of day alone | `LocalTime`, `OffsetTime` and `java.sql.Time` are refused before the call, on every path and by `validate`. Before #204, a block sent one with a date the driver made up, `1970-01-01 13:45:07` | ❌ Not supported, with a clear error |
| `DATE` | `java.util.Date`, `java.sql.Timestamp`, keeping the time. Like `LocalDateTime`, they are rejected in a type with a time zone | ✅ Validated |
| `TIMESTAMP` | `LocalDateTime` | ✅ Validated |
| `TIMESTAMP WITH TIME ZONE` | `OffsetDateTime`, `ZonedDateTime` (keeps the region), `Instant` (stored in UTC, at the offset `+00:00`) | ✅ Validated |
| `TIMESTAMP WITH TIME ZONE` of offset zero, an `Instant` or an `OffsetDateTime` at `Z` ([#501](https://github.com/rponte/penitent/issues/501)): stored at the offset `+00:00`, its region `UNKNOWN`, with drivers 19, 21 and 23, as a parameter, an `IN OUT`, an OBJECT's attribute, a RECORD's field, a collection's element and a block's bind, on 23ai, 26ai, 21c and 12.2; an `IN OUT` reads back the instant sent, and a `WITH LOCAL TIME ZONE` gets the same instant. Driver 19 stored both in the region `UTC`, and drivers 21 and 23 at `+00:00`: the same instant, but `TO_CHAR(p, 'TZR')`, `EXTRACT(TIMEZONE_REGION FROM p)` and the text of an implicit conversion told another. Another offset and a region go as they are | `Instant`, `OffsetDateTime` | ✅ Validated |
| `TIMESTAMP WITH LOCAL TIME ZONE` | `OffsetDateTime`, `ZonedDateTime`, `Instant`, in the session time zone | ✅ Validated |
| `TIMESTAMP WITH TIME ZONE` in a region whose rules changed after the database's time zone file, as `America/Sao_Paulo` after 2019, when Brazil abolished daylight saving time ([#500](https://github.com/rponte/penitent/issues/500)): the instant is kept both ways, and Java reads it back as it was sent, but PL/SQL works out the wall time with the database's file. On Oracle 12.2, whose file still has that daylight saving time, `2026-12-12T10:30:15` in São Paulo is `11:30:15` to the routine; on 21c and later it is `10:30:15`. An offset, as `-03:00`, and a date both files agree on are not affected. Penitent cannot tell which file is right: keep the database's current, as the [time zone files](#time-zone-files) below say | `ZonedDateTime` | ⚠️ Validated, as the database's file has it |
| `TIMESTAMP WITH LOCAL TIME ZONE` as an `IN OUT` ([#510](https://github.com/rponte/penitent/issues/510)): the instant the routine gets and the one read back, on sessions in UTC and in `Asia/Tokyo`, and `NULL`. Before, it was bound as a `TIMESTAMP WITH TIME ZONE` and registered as the local one, and the driver failed with `ORA-17012`, before the call | `OffsetDateTime`, `ZonedDateTime`, `Instant` | ✅ Validated |
| `TIMESTAMP WITH TIME ZONE`, `TIMESTAMP WITH LOCAL TIME ZONE` | `LocalDateTime`, `LocalDate`, `java.util.Date`, `java.sql.Date` and `java.sql.Timestamp`, which have no time zone, are refused with `PlsqlMappingException` before the call, as a parameter, an attribute or an element. Before #204, an element of the last three was let through | ❌ Not supported, with a clear error |
| `DATE` or `TIMESTAMP` in `Instant`, `OffsetDateTime` or `ZonedDateTime` | Rejected with `PlsqlMappingException`, before the call | ✅ Validated |
| Overload between `TIMESTAMP` and `TIMESTAMP WITH TIME ZONE` | The Java type picks the version | ✅ Validated |
| `INTERVAL DAY TO SECOND` | `Duration`, negative included | ✅ Validated |
| `INTERVAL YEAR TO MONTH` | `Period` | ✅ Validated |
| `Period` with days | Rejected with `PlsqlMappingException`, before the call: `INTERVAL YEAR TO MONTH` does not store them | ✅ Validated |
| `DATE` and `TIMESTAMP` with the JVM in a time zone with daylight saving time: a local time that zone skips (02:30 when the clocks jump) or repeats, and a day without midnight | `LocalDateTime`, `LocalDate`, unchanged as parameter, return value, `OUT`, block, cursor column, attribute and collection element | ✅ Validated |
| `DATE`, `TIMESTAMP` and the types with a time zone at the edges of Oracle's range, January 1, 4712 BC (`LocalDate.of(-4711, 1, 1)`) and December 31, 9999, as parameter, `IN OUT`, attribute, element and a block's bind | Arrive exactly, and come back | ✅ Validated |
| A date beyond Oracle's range, as `LocalDate`, `LocalDateTime`, `OffsetDateTime`, `ZonedDateTime`, `Instant`, `java.util.Date` or `java.sql.Timestamp`; a type with a time zone also beyond in UTC only, as `9999-12-31T23:00-03:00`. Before #142's fix, the year 10000 was stored as bytes Oracle cannot format, and the year 25620, whose century wraps around a byte, as the year 20; drivers 21 and later stored a type with a time zone beyond invalid too | Rejected with `PlsqlMappingException`, before the call, naming the value and the parameter, the attribute, the element or the block's parameter. The same on every driver | ✅ Validated |
| A date before October 15, 1582, which Oracle counts in the Julian calendar | `LocalDate` and `LocalDateTime` keep their fields both ways; a `java.util.Date`, Julian before 1582 too, crosses by its instant, so the same day arrives with other fields: `1500-03-01` as `1500-02-20` | ✅ Validated |
| Session `NLS_LANGUAGE` and `NLS_TERRITORY` of `AMERICA` and `BRAZIL`, as the driver derives them from the JVM locale | Dates, timestamps with and without time zone, and intervals cross unchanged, also as attribute, element and cursor column | ✅ Validated |
| Session `NLS_COMP = LINGUISTIC` with a linguistic `NLS_SORT`, as `NLS_LANGUAGE` sets it (`BRAZILIAN PORTUGUESE`), `WEST_EUROPEAN` or `BINARY_CI` | Routines are described and validated as in a session that compares in binary: package and stand-alone routines, overloads, composites, quoted names. On Oracle 21c, before #253's fix, describing a routine failed with `ORA-00600` and closed the connection | ✅ Validated |
| `BOOLEAN` as return value | `boolean`, `Boolean` | ✅ Validated |
| `BOOLEAN` as parameter, including `null` | `boolean`, `Boolean` | ✅ Validated |
| `BOOLEAN` coming back `null`, as return value, `OUT` or `IN OUT` | `Boolean` `null`, not `false` | ✅ Validated |
| `NUMBER` as parameter | `boolean`, `Boolean`, as `1`/`0` or the numeric literals of `@PlsqlBoolean` | ✅ Validated |
| `NUMBER` as return value | `boolean`, `Boolean`, as `1`/`0` or the literals of `@PlsqlBoolean` on the method. Any other value is a `PlsqlMappingException` | ✅ Validated |
| `VARCHAR2` as parameter and return value | `boolean`, `Boolean`, by the literals of `@PlsqlBoolean` on the parameter or on the method | ✅ Validated |
| `BOOLEAN` with `@PlsqlBoolean` | The annotation has no effect | ✅ Validated |
| `JSON`, from Oracle 21c on, with driver 21 or later: as `IN`, `OUT`, `IN OUT` and return value, `null` included, above 32 KB, a scalar at the top, bound by name; the text is the database's, and a number keeps its value, not its written form; a record through a converter of the application's own, with Jackson | `String`, the JSON text | ✅ Validated, on 23ai and 21c |
| `JSON` with driver 19, which does not know the type: an `IN`, as `JSON(?)`, and a return value, through `JSON_SERIALIZE(... RETURNING CLOB)`, converted in the database; `null` included, above 32 KB, by position and by name, on 23ai | `String`, the JSON text | ✅ Validated |
| `JSON` with driver 19: an `OUT` and an `IN OUT`, through an anonymous block with a `JSON` variable that `JSON(?)` sets and `JSON_SERIALIZE(... RETURNING CLOB)` hands back ([#238](https://github.com/rponte/penitent/issues/238)): an object, an array, a scalar at the top, `null` both ways, above 32 KB both ways, an `IN OUT` left alone and changed, next to a `JSON` return value and `IN` and other types in the same call, a parameter left to its `DEFAULT`, a routine that raises, a `Map`, bound by name, and `validate`; on 23ai and 21c. Before #238, refused before the call | `String`, the JSON text; a `Map` | ✅ Validated |
| `JSON` and `BOOLEAN` in the same routine, as return value, `IN`, `OUT` and `IN OUT`, `true`, `false` and `null` in each: with driver 19, the `JSON`'s block, each `BOOLEAN` a bind of the call inside it; with driver 23 before 23ai, the `BOOLEAN`'s block, each `JSON` a bind inside it; the direct call elsewhere. Above 32 KB, a `Map`, bound by name, and `validate`; on 26ai, 23ai and 21c, with drivers 19, 21 and 23 ([#315](https://github.com/rponte/penitent/issues/315)). Before #315, a `BOOLEAN` `IN OUT` next to a `JSON` `OUT` failed with `ORA-00600` on 21c with driver 23 | `String`, a `Map`; `Boolean` | ✅ Validated |
| `JSON` column of a cursor with driver 19: the driver fails while the call runs (`ud.udsoac.oacdty: 0`), before any column is seen; the connection is discarded, and the message, for a driver before 21 and a database of 21c or later, names the likely type and the way around it; on 23ai. On 21c, measured in plain JDBC, the connection hung instead | `JSON_SERIALIZE(doc RETURNING CLOB)` in the query | ❌ Not supported by the driver, with a clear error |
| `JSON` through a `@PlsqlBlock` that converts in the database, with `JSON(...)` and `JSON_SERIALIZE`: `IN`, return value and `OUT`, with drivers 23, 21 and 19, on 23ai and 21c; a document of any size going in; one above 32,767 bytes coming back fails with `ORA-06502`, since a block's `:result` is a `VARCHAR2` | `String` | ✅ Validated |
| A `Map` in a `@PlsqlBlock`, as a parameter or as `:result`, without a converter: it could be JSON text, Oracle's `JSON` type or something else, and a block has no dictionary to say which. Refused in `validate` and before the first call. Before, a parameter failed in the driver with `ORA-17004`, and a `:result` failed to convert after the block had run ([#286](https://github.com/rponte/penitent/issues/286)) | `String`, the JSON text, converted in the block | ❌ Not supported, with a clear error |
| A collection of `JSON`, a RECORD with a `JSON` field, a `%ROWTYPE` of a table with a `JSON` column, which no driver can describe (`ORA-17074`, `ORA-17060`) | Refused, naming the field or the column | ❌ Not supported, with a clear error |
| Two versions of a routine, one taking `JSON` and one `VARCHAR2`, for a `String` | Refused as ambiguous | ❌ Not supported, with a clear error |
| Two versions of a routine, one taking `JSON` and one `VARCHAR2`, for a `PlsqlJson` ([#136](https://github.com/rponte/penitent/issues/136)) | The `JSON` version | ✅ Validated |
| `JSON` as a `PlsqlJson`, a document as a value ([#136](https://github.com/rponte/penitent/issues/136)): `IN`, `OUT`, `IN OUT` and return value, `null` included, `Optional<PlsqlJson>` as the return value only, as for any type, above 32 KB, a scalar at the top, the JSON `null`, `validate`, and a converter whose database type is `PlsqlJson`, on 26ai, 23ai and 21c, with drivers 19, 21 and 23; a cursor's `JSON` column with drivers 21 and 23, as for any Java type | `PlsqlJson`, equal by the document to what was sent, though Oracle rewrites its text | ✅ Validated |
| JSON kept as text, as on 19c, in a `VARCHAR2` or a `CLOB`, as a `PlsqlJson` ([#136](https://github.com/rponte/penitent/issues/136)): `IN`, `OUT`, `IN OUT` and return value, `null` included, a `CLOB` above 32 KB, a cursor's column, an OBJECT's attribute and a collection's element; on every database, with drivers 19, 21 and 23 | `PlsqlJson`, as its text; a text read back that is not JSON is refused, naming the routine | ✅ Validated |
| A JSON text that is not JSON, by the specification, strictly: `{bad`, truncated, trailing text, a leading zero, `NaN`, single quotes, a comment, a trailing comma, `True`, a raw tab in a string, a byte order mark; with drivers 19, 21 and 23, on 23ai and 21c. Before #140, drivers 21 and 23 refused it with errors of their own, and with driver 19 the database took much of it and corrected it | `PlsqlMappingException` before the call: `the text is not JSON: ` and the parser's first sentence, with the line and the column, the same everywhere | ✅ Validated |
| A JSON text that is empty or blank; a key twice in the same object, at the top or nested; a lone UTF-16 surrogate in a value or a key | `PlsqlMappingException` before the call, naming where, as in `$.o has the key "a" twice`; the same everywhere. Before #140, an empty string was `NULL` with driver 19, and drivers 21 and 23 stored a lone surrogate as `?` | ✅ Validated |
| `JSON` as a `Map<String, Object>` for an object, a `List<Object>` for an array, a number or a `Boolean` for a scalar at the top, with drivers 23, 21 and 19: `IN` and return value, `null` included, above 32 KB, nested objects and arrays, the keys' order; `OUT` and `IN OUT`, with driver 19 through an anonymous block | `LinkedHashMap`, `ArrayList`; every number inside a `BigDecimal`, with the value Oracle keeps | ✅ Validated |
| `JSON` as a `Map`: a value JSON has no form for, such as a `LocalDate`, or `NaN`; a document that does not fit the declared type; a `Map` or a `List` with other type arguments than `Object`, or a `HashMap` | Refused with a clear message, naming where the value is, as in `$.items[0].when`, before the call when it can be | ❌ Not supported, with a clear error |
| A date inside a `JSON` document, written by the application as a `String`, on 23ai and 21c, with drivers 19, 21 and 23 ([#153](https://github.com/rponte/penitent/issues/153)) | ISO 8601 with its seconds is read back by `JSON_VALUE ... RETURNING DATE PRESERVE TIME`; a date the database stored in the document comes back in a `Map` as a `String`. Oracle's own, measured: `toString()` at a whole minute leaves the seconds out, which 21c refuses with `ORA-40688`; `RETURNING DATE` drops the time; without `ERROR ON ERROR`, an unreadable text is `NULL`; an offset is kept by `TIMESTAMP WITH TIME ZONE` and converted to UTC by `TIMESTAMP`; a year before 1 is read a year later | ✅ Validated |
| `JSON` with a number beyond the range of `NUMBER`, such as `1e200` or `1e-200`, as a `String` or a `Map` | `PlsqlMappingException` before the call, naming where, as in `$.big is 1E+200`, the same everywhere. Before #140, driver 19 on 23ai took it, on 21c refused `1e200` and stored `1e-200` as 0 | ✅ Validated |
| `JSON` beyond a limit of the binary form, which the driver and the database set by version: a key of 300 bytes, of 70,000 bytes, 10,000 levels of nesting | With drivers 21 and 23, the driver's refusal while binding, even its bare `ArrayIndexOutOfBoundsException`, as a `PlsqlMappingException` with its message: a key above 256 bytes with driver 21, above 65,535 with driver 23. The same for a `@PlsqlBlock`'s parameter, named as a block names it ([#600](https://github.com/rponte/penitent/issues/600)), where the driver's `ORA-26338` or `ORA-17001` went up as the call's failure, and a runtime exception as the generic refusal of a bind. With driver 19, the database's `ORA-40476` or `ORA-40475`, as a `PlsqlRoutineRaisedException`. Driver 23 takes 10,000 levels; driver 19 on 23ai takes a key of 300 bytes | ⚠️ Validated, as each driver and database does |
| A numeric text to a `NUMBER`, a `FLOAT`, a `BINARY_DOUBLE`, as a parameter, an `IN OUT`, an attribute, a field, an element or a stub's value: `1.5`, `-0.25`, ` 42 `, `1e3`, `007`; an empty text as `NULL` ([#199](https://github.com/rponte/penitent/issues/199)) | `String` | ✅ Validated: read in Java, the same with `NLS_TERRITORY` `AMERICA` and `BRAZIL`, and a JVM in `pt-BR` |
| Any other text to a number: `1,5`, `1.234,5`, `1 000`, `abc`, `NaN`, which Oracle read by the session, from the JVM's locale | `String` | ❌ Not supported, with a clear error, before the call |
| A decimal to an integer, `PLS_INTEGER`, `BINARY_INTEGER`, `INTEGER`, `NUMBER(p,0)`, which Oracle rounded silently; an integer, `42`, `42.0`, sent | `String`, `BigDecimal`, `Double` | ❌ Not supported, with a clear error |
| An integer to a `VARCHAR2`, a `CHAR`, an `NVARCHAR2`, a `CLOB`, as its digits, the same on every session (a `CLOB` took none before, `PLS-00306`) | `Long`, `Integer`, `BigDecimal`, `Double` | ✅ Validated |
| A `CLOB` or an `NCLOB` read into a Java type a text takes besides `String`, a number, a `Character`, an enum, a `UUID`, a `Boolean` by its literals, a `PlsqlJson`, as a return value, an `OUT`, an `IN OUT`, an OBJECT's attribute, a collection's element and a cursor's column ([#523](https://github.com/rponte/penitent/issues/523)): read from its text, as a `VARCHAR2` is, on 23ai, 26ai, 21c and 12.2, in AL32UTF8 and WE8DEC, with drivers 19, 21 and 23. Before, the driver's `Clob` went to the type's conversion as an object, and the read failed after the routine had run, with `cannot convert jdk.proxy2.$Proxy... to BigDecimal`. A RECORD's `CLOB` field is [#529](https://github.com/rponte/penitent/issues/529)'s | `Long`, `Integer`, `Short`, `Byte`, `BigInteger`, `BigDecimal`, `Double`, `Float`, `Character`, an enum, `UUID`, `Boolean`, `PlsqlJson` | ✅ Validated |
| A temporary LOB that a routine puts in a RECORD or a `%ROWTYPE`, a `CLOB`, an `NCLOB` or a `BLOB` field, returned or `OUT`, in a nested RECORD and in a collection inside the RECORD ([#529](https://github.com/rponte/penitent/issues/529)): Oracle frees it as it hands the RECORD to the driver, whatever its duration, `ORA-22922`, with plain JDBC as well, on 26ai, 23ai, 21c and 12.2, with drivers 19, 21 and 23. The read fails after the call, naming the field, the cause, and to declare an OBJECT type or hand the LOB back in an `OUT` of its own, where it said only `LOB value does not exist`. A persistent LOB in the RECORD is read. Reading it is [#532](https://github.com/rponte/penitent/issues/532)'s | `String`, `byte[]`, `Clob`, `Blob` and the types a text takes | ❌ Not supported, with a clear error, after the call |
| A decimal to a text, its separator the routine's to know, which read `1,5` on a Brazilian session | `BigDecimal`, `Double` | ❌ Not supported, with a clear error |
| A date or a time to a text; a text to a `DATE`, a `TIMESTAMP`, one `WITH (LOCAL) TIME ZONE`; a text to a `RAW`; a text to a `BOOLEAN` | `LocalDate`, `LocalDateTime`, `OffsetDateTime`, `Date`, `Timestamp`, `String` | ❌ Not supported, with a clear error, by `validate` and on the call |
| A text to an `INTERVAL`, read in Java as Oracle reads it, the same on every session, as a parameter, an attribute, a field, an element or a stub's value, by the target's precision from the dictionary: Oracle's literal, `+01 02:03:04.5`, `01-02`, and ISO 8601, `P1DT2H3M4.5S`, `PT26H`, `P14M`; an empty text as `NULL`. Each accepted text checked against what Oracle reads of it through plain JDBC ([#199](https://github.com/rponte/penitent/issues/199)) | `String` | ✅ Validated |
| A text to an `INTERVAL` in neither form, as `02:03:04`, `1 day`, `04,5`, `P1W`, or with a field beyond the literal's range, as `1 24:00:00`, `01-12`, which Oracle refused as the routine's error, in the session's language; more days or years than the precision holds; more digits of a fraction than it keeps, which Oracle rounded; days or a time to an `INTERVAL YEAR TO MONTH`, which Oracle dropped, `P1Y2M3D` as `+01-02`, `PT1H` as `+00-00`. Before #199, an ISO 8601 text in an attribute, a field or an element failed in the driver, with `Range [0, -1) out of bounds` | `String` | ❌ Not supported, with a clear error, before the call |
| A `Duration` or a `Period` to an `INTERVAL`, as a parameter, an `IN OUT`, an attribute, a field, an element or a stub's value, by the target's precision from the dictionary: within it, at its edges, sent; more digits of a fraction than it keeps, which Oracle rounded, and more days or years than it holds, which Oracle refused as the routine's error, with `ORA-00600` in an attribute, and by closing the connection, `ORA-03113`, in an element, refused before the call; a `Period` of 12 months or more as a year and the months left, which went as `+00-14`, and 1200 months as `+00-55` ([#203](https://github.com/rponte/penitent/issues/203)) | `Duration`, `Period` | ✅ Validated |
| A value read into a `String`, from a return value, an `OUT`, an attribute, a field, an element or a cursor's column, on a session in UTC and on a Brazilian one in Tokyo, with the JVM in `America/New_York`: a `DATE`, its time kept, `2026-11-28T13:45:07`, midnight, a year before Christ as `-0043`; a `TIMESTAMP`, with no fraction, 2 or 9 digits; a `TIMESTAMP WITH TIME ZONE`, `Z` for an offset of zero, `-03:30`, `+05:45`, a region; a local time zone's instant in UTC; an interval as `Duration` and `Period` write it; a `NUMBER` as its digits, `0.0000001`; a time the JVM's zone skips not moved. Before #199, a `TIMESTAMP` returned or `OUT`, and a `DATE` or `TIMESTAMP` in a cursor or an element, went through the JVM's zone, `02:30` read as `03:30` on the day the clocks jump, and lost the era of a year before Christ; a local time zone's instant in an attribute, a field or an element was in the JVM's zone; an element's region was lost; and a `NUMBER` below 10⁻⁶ was `1E-7` | `String` | ✅ Validated |
| A block's `:result` read into a `String`: the text Oracle writes by the session, the same as plain JDBC, as `28-NOV-26` or `28/11/26` for a `DATE`, `-.25` or `-,25` for a number. A block's bind has no type in the dictionary; declare the type, or state the format in the block | `String` | ⚠️ Validated, by the session |
| A text, `VARCHAR2`, `CHAR`, `NVARCHAR2`, `NCHAR`, `CLOB`, `NCLOB`, read into a `LocalDate`, `LocalDateTime`, `LocalTime`, `OffsetDateTime`, `OffsetTime`, `ZonedDateTime`, `Instant`, `Date`, `java.sql.Date`, `java.sql.Time`, `Timestamp`, or an `Optional` of one: refused by the type, whatever the text, `NULL` included; for a return value, an `OUT`, an `IN OUT`, an attribute, a nested attribute, a field, an element of a `TABLE OF`, a `VARRAY`, an `INDEX BY` and of a collection attribute, before the call, the routine not run, and by `validate`; for a cursor's column, in a record, a bean, an `OUT` cursor or a single-column cursor, as it opens, empty or not; a converter whose database type is a date as well. Before #199, a return value or an `OUT` read into a `LocalDate` or a `LocalDateTime` was read by the driver, `2026-11-28T13:45:07` as `2026-11-28` and `2026-11-28T13:45:07-03:00` as `2026-11-28T13:45:07`, without a word, any other form failing with the driver's error; every other path failed by the value, a `NULL` read | `LocalDate` and the other dates | ❌ Not supported, with a clear error |
| A text read into a date through `@PlsqlConvert` with a `PlsqlConverter<LocalDate, String>`, as a return value, an `OUT`, an attribute, an element, a cursor's column and a single-column cursor | `LocalDate` | ✅ Validated |
| A Java type of another family than its Oracle type's ([#507](https://github.com/rponte/penitent/issues/507)), as [Types](types.md#scalars) lists them: refused by `validate` and before the call, naming the Oracle type, the Java type and the types to declare, as a parameter, an `IN OUT`, an `OUT`, a return value, an attribute, a RECORD's field, a collection's element sent and read, a block's composite bind and a stub's value, and as a cursor's column opens; a converter by its database type. Measured on 23ai, 26ai, 21c and 12.2, with drivers 19, 21 and 23, 34 Java types against 19 Oracle types: a `Period` reached an `INTERVAL DAY TO SECOND` attribute or element as another value on each call, a `Duration` of 26 hours an `INTERVAL YEAR TO MONTH` attribute as `+01-02`, a `byte[]` a `BINARY_DOUBLE` attribute as `-1.776E+106` and a `VARCHAR2` element as its `toString()`, an `Integer` 42 a `BOOLEAN` `IN OUT` as `FALSE` on 12.2 and 21c with driver 23, a `Character` `'7'` a `NUMBER` as 7, a `Duration`, a `Period` or a `byte[]` a `VARCHAR2` as Oracle's text of it, and a `BOOLEAN` read into a `String` gave `true` as a parameter and `1` as an attribute or an element, which a converter to `Boolean` now writes as the application chooses; the others failed with the driver's error, as `ORA-17012` for an `IN OUT`, or Oracle's, as `ORA-06502`, naming neither type | Any type outside its Oracle type's family | ❌ Not supported, with a clear error, by `validate` and on the call |

`null` crosses as `null` for scalars, and a primitive rejects `NULL` with `PlsqlMappingException`, instead of making up a `false` or a `0` (validated).

## Composite types

| Form | Status |
|---|---|
| OBJECT, package RECORD and `%ROWTYPE`, as parameter and return value | ✅ Validated |
| `%ROWTYPE` of a table with a virtual column, which it keeps, and an invisible one, which it leaves out as PL/SQL does; and with an OBJECT, a nested table and a `VARRAY` as columns, `null` included, in and back, in a collection and from a block; a cursor over such a table, `SELECT *` leaving the invisible column out and a query naming it having it | ✅ Validated |
| RECORD containing RECORD, OBJECT and collections | ✅ Validated |
| RECORD with a field of a table's `%ROWTYPE` ([#349](https://github.com/rponte/penitent/issues/349)): in and back, returned, as an `OUT` and an `IN OUT`, in a collection and in another RECORD, from a block and with `validate`; of a table with a virtual and an invisible column, of one with an OBJECT and collections as columns, of another schema's table and of a view; a `null` field sent as a row of `NULL` columns ([#368](https://github.com/rponte/penitent/issues/368)); a stub returning one and a value matching one in a stub and in `verify` | ✅ Validated |
| A cursor's `%ROWTYPE` ([#350](https://github.com/rponte/penitent/issues/350)), bound as `"SCHEMA".PACKAGE.CURSOR%ROWTYPE`: as parameter, return value, `OUT` and `IN OUT`, a RECORD's field, in a stub, set as `OUT` by one and matched by value in a stub and in `verify`; of another package's cursor from 18c on. Before, every call failed, naming a RECORD `PACKAGE.CURSOR` that does not exist, and a RECORD's field was refused. The driver takes the name with the owner alone in quotes, or none; with every part in quotes, it reads a value back as "an invalid name pattern", measured on drivers 19, 21 and 23 | ✅ Validated |
| On Oracle 12.2, a table's or a view's `%ROWTYPE` as parameter, return value, `OUT` and `IN OUT` ([#351](https://github.com/rponte/penitent/issues/351)), which the dictionary does not name, only its fields: bound as the `%ROWTYPE` of a table or a view the package depends on, directly or through a synonym, whose columns are those fields, name by name, in their order and of their types, precision, scale and length included ([#429](https://github.com/rponte/penitent/issues/429)), which makes the same call, as Oracle binds a RECORD by its shape. Of two or more such tables, the first by owner and name, which makes the same call too: `penitent-test` then gives them one `%ROWTYPE` package, and logs and messages name that table, not the one declared | ✅ Validated |
| On Oracle 12.2, a cursor's `%ROWTYPE` ([#350](https://github.com/rponte/penitent/issues/350)), which the dictionary does not name, and whose columns it names `ATTR_1`, `ATTR_2`...: found by its shape among the package's own cursors, after the tables (#351), its columns named as `ALL_ARGUMENTS` lists the fields of what is of its shape in the package's routines, an argument or a RECORD's field at any depth; so a RECORD's field of one is taken too when a routine of its package takes or returns the RECORD. A table or a cursor is taken only of the argument's exact types, precision, scale and length included, as the driver passes the RECORD in the precision of the type it is bound as ([#429](https://github.com/rponte/penitent/issues/429)): `NUMBER` scales, timestamps' and intervals' fractions and precisions, with and without a time zone, string lengths and their semantics, `RAW` lengths. A `NUMBER` without a precision, as a cursor's column of an expression or of a table's `INTEGER`, holds any number in the cursor's `%ROWTYPE`, measured, as the dictionary says. A cursor of another package ([#382](https://github.com/rponte/penitent/issues/382)) is found among the cursors of the packages the spec depends on, directly or through a synonym, of another schema too, its columns named as the argument's fields, which `ALL_ARGUMENTS` lists: as parameter, return value, `OUT` and `IN OUT`, in a stub, set as `OUT` by one and matched by value. A cursor of a package the user cannot see, a RECORD that only a block names, and a cursor's `FLOAT`, whose precision the dictionary does not give and which bound as one of another precision would lose digits, are refused with a clear error, by `validate` and before the call | ⚠️ Validated, with those refused |
| A RECORD or `%ROWTYPE` field, or a RECORD element of a collection, `null` in Java ([#368](https://github.com/rponte/penitent/issues/368)): sent as a RECORD of `NULL` fields, at any depth, so that what PL/SQL writes into it field by field comes back, in a routine and a block, as `IN` and `IN OUT`, two levels deep, in a collection, of a type whose field has a default (which `NULL` overrides, as in PL/SQL) or is `NOT NULL`, which is refused since [#436](https://github.com/rponte/penitent/issues/436); read back as a RECORD of null fields; an OBJECT and a collection field staying `null`; a stub matching `null` and a RECORD of nulls as one | ✅ Validated |
| OBJECT containing OBJECT and collections | ✅ Validated |
| Mapping to `record` and to JavaBean, matched by attribute name | ✅ Validated |
| JavaBean with inherited properties, and with extra properties marked `@PlsqlTransient`: a field of its own, a derived getter, a record's component, a primitive's default | ✅ Validated |
| A property of a record or a JavaBean that no attribute of its OBJECT, RECORD or `%ROWTYPE` has, or no column of its cursor, reading and writing, and with `validate`; `@PlsqlTransient` together with `@PlsqlAttr` | ❌ Not supported, with a clear error naming the property |
| `@PlsqlIgnoreAttributes` on a record or a JavaBean: the attributes it names, of an OBJECT, a package RECORD or a `%ROWTYPE`, skipped reading and not described, a `REF` among them; at any depth, a nested type's and a block's `@PlsqlType` too | ✅ Validated |
| A class with `@PlsqlIgnoreAttributes` written, an `IN`, an `IN OUT`, nested in a value sent or in a block: refused, by the call and by `validate`, unless `writesNull = true`, which sends `NULL` in the attributes ignored, as `UPDATE ... SET ROW` then stores | ✅ Validated |
| A name in `@PlsqlIgnoreAttributes` that the type does not have: tolerated, a warning logged once per class and type; an attribute both ignored and mapped by a property: refused | ✅ Validated |
| An object type's attribute added, then one dropped, while a release that does not map it runs, in the steps of [Without downtime](deploying.md#without-downtime): the release ready first with `@PlsqlIgnoreAttributes`, the DDL, the pool's connections renewed; then a release that maps it | ✅ Validated |
| A stub of `penitent-test` that returns a class with `@PlsqlIgnoreAttributes`, sets it in an `OUT`, or holds it nested or in a collection: not refused, `NULL` in the attributes ignored, which a PL/SQL caller of the stub sees; an `IN` of it matched by value but for the attributes ignored, at the top, nested and in a collection, `writesNull` or not, a call from Java and one from PL/SQL that fills them alike ([#259](https://github.com/rponte/penitent/issues/259), [#322](https://github.com/rponte/penitent/issues/322)); and the application's call that sends one without `writesNull` refused all the same | ✅ Validated, on 23ai, 21c and 19c |
| A JavaBean's `@PlsqlAttr` on a field of a superclass | ✅ Validated |
| JavaBean `boolean` and `Boolean` properties read through `isX()`, in a `VARCHAR2(1)` and a `NUMBER(1)`, both ways; `@PlsqlBoolean` on the field, the `isX()` getter or the setter | ✅ Validated |
| Flags in every text and number type ([#197](https://github.com/rponte/penitent/issues/197)): `Y`/`N` in a `VARCHAR2`, `CHAR`, `NCHAR`, `NVARCHAR2`, `CLOB` or `NCLOB`; `1`/`0` in a `NUMBER`, `INTEGER`, `PLS_INTEGER`, `BINARY_INTEGER` or `FLOAT`; or the literals declared with `@PlsqlBoolean`. Read ignoring case and surrounding blanks; an unknown value is refused; `NULL` is kept both ways | ✅ Validated |
| A `Boolean` to a `CLOB` or an `NCLOB` `IN OUT`, by the type's literals and by those of `@PlsqlBoolean`, and `NULL`, read back ([#511](https://github.com/rponte/penitent/issues/511)). Before, the literal was bound as a `VARCHAR2` and the parameter registered as the LOB, and the driver failed with `ORA-17012`, before the call; as an `IN` and an attribute it went | ✅ Validated |
| `@PlsqlBoolean(nullAs = NullAs.FALSE)`, or `TRUE` ([#197](https://github.com/rponte/penitent/issues/197)): a `NULL` flag is read as `false` or `true`, into a `Boolean` or a `boolean`, wherever a flag is read, a native `BOOLEAN` included. Writing is unchanged, and an unknown value is still refused | ✅ Validated |
| Collections of flags, sent and read ([#197](https://github.com/rponte/penitent/issues/197)): a package `TABLE OF BOOLEAN`, a `TABLE OF NUMBER` with `1`/`0`, and a `VARRAY` of `VARCHAR2` with `Y`/`N` or declared literals, `NULL` elements included; as a parameter, a return value, a RECORD's field and an OBJECT's attribute | ✅ Validated |
| Sending a package `TABLE OF BOOLEAN` with drivers 19 and 21 ([#197](https://github.com/rponte/penitent/issues/197), [#224](https://github.com/rponte/penitent/issues/224)): those drivers turn every element that is not `null` into `TRUE`, so Penitent refuses it, on the first call and by `validate`, with a message that names the ways around it. Reading one works with every driver | ⚠️ Validated with a caveat |
| The ways around it, with any driver ([#224](https://github.com/rponte/penitent/issues/224)): a routine that takes `SYS.ODCINUMBERLIST` and builds the `TABLE OF BOOLEAN`, or a `@PlsqlBlock` that does the same; `true`, `false` and `NULL` arrive as sent | ✅ Validated |
| Flags as attributes and fields of every type ([#197](https://github.com/rponte/penitent/issues/197)): an OBJECT's `INTEGER`, `FLOAT`, `NUMBER`, `CHAR`, `NVARCHAR2` and `CLOB`, and a RECORD's `PLS_INTEGER`, `BINARY_INTEGER`, `INTEGER`, `VARCHAR2` and `BOOLEAN`; both ways, `NULL` included | ✅ Validated |
| Numeric literals of `@PlsqlBoolean` ([#197](https://github.com/rponte/penitent/issues/197)): compared as numbers, so `"1.0"` and `"01"` read `1`. A literal that is not a number, as `"S"` on a `NUMBER`, is refused by `validate` and before the call, on a collection of collections too, by its innermost element ([#559](https://github.com/rponte/penitent/issues/559)), which passed `validate` and failed only after the routine ran; on a cursor's `NUMBER` column, as the cursor opens, before any row, naming the column and its type ([#457](https://github.com/rponte/penitent/issues/457)), where each row failed to convert | ✅ Validated |
| A literal of `@PlsqlBoolean` with blanks around it, as `"TRUE "` or `" 1 "`, or of blanks only, as `" "`: refused by `validate` and before the first call, on a parameter, a return value, an attribute, an element, a cursor's column, as the cursor opens, and a block's bind and `:result`, saying to declare it without them, since Oracle pads a `CHAR` and a value read is compared without its blanks, or, for a flag stored as blanks, to declare a converter ([#554](https://github.com/rponte/penitent/issues/554)). Before, `" 1 "` on a `NUMBER` passed `validate` and failed on the call, `"TRUE "` was sent but never read back, and `" "` was taken as no literal, written as `N` | ❌ Not supported, with a clear error |
| A flag stored as `'X'` or `' '` in a `CHAR(1)`, through a converter of `Boolean` to `String`, both ways | ✅ Validated |
| A `NULL` element of a collection attribute of flags, a RECORD's `TABLE OF BOOLEAN` and an OBJECT's `TABLE OF NUMBER`, read through the attribute's `nullAs`, as a returned collection's is ([#623](https://github.com/rponte/penitent/issues/623)). Before, it was read as `null`, whatever `nullAs` said | ✅ Validated |
| A package `TABLE OF BOOLEAN` with `@PlsqlBoolean` literals declared: read and sent as a `BOOLEAN`'s, the literals left aside and `nullAs` applied, as a scalar's and an attribute's ([#556](https://github.com/rponte/penitent/issues/556)). Before, its elements were compared with the literals when read, and the read failed with `cannot convert '1' to boolean` | ✅ Validated |
| A literal of `@PlsqlBoolean` that a routine's `BINARY_FLOAT` or `BINARY_DOUBLE` parameter or return value does not hold, exactly or as its shortest decimal, as `"1.123456789"` for a `BINARY_FLOAT`: refused by `validate` and before the first call, naming it, as an element's and an attribute's are ([#555](https://github.com/rponte/penitent/issues/555)). Before, the value sent was rounded without a word | ❌ Not supported, with a clear error |
| JavaBean with both `isX()` and `getX()` for one property, one of them marked `@PlsqlTransient`, which leaves it out ([#198](https://github.com/rponte/penitent/issues/198)): a `boolean` or a `Boolean` on either side, the mark on `isX()` or on `getX()`, either reader in a superclass, the field's `@PlsqlAttr` and `@PlsqlBoolean` going to the reader that maps; as an OBJECT both ways, a RECORD, a cursor's row, and with `validate`. Both marked, or the mark on the field or on the setter: the whole property is the application's own | ✅ Validated |
| JavaBean with both `isX()` and `getX()` for one property, neither marked; the reader left out with another annotation of Penitent's; the mark on a reader and on the field or the setter; the whole property left out while its attribute is named; a setter of another type than the reader that maps | ❌ Not supported, with a clear error, naming the readers, the places or the setter |
| A JavaBean's `@PlsqlAttr` or other annotation of Penitent's in two places of one property, the field, the getter or the setter, even agreeing; or on a field that no getter reads by its name | ❌ Not supported, with a clear error naming the places, or the field |
| OBJECT inheritance (`UNDER`) | ✅ Validated |
| `null` in place of a whole OBJECT | ✅ Validated |
| `null` in place of a RECORD or `%ROWTYPE` | ✅ Validated: a RECORD is never null in PL/SQL, and comes back with null fields |
| Driver addressing, probed without the library: RECORD as `PACKAGE.TYPE`, `%ROWTYPE` as `TABLE%ROWTYPE`, package collection as `PACKAGE.TYPE`, and the names that fail (`ORA-17060`, `ORA-17074`) | ✅ Validated |
| Names that need quotes, created as `CREATE TABLE "Mixed"` or `CREATE TYPE "Two Words_T"`: a `%ROWTYPE`, an OBJECT, a package RECORD, a RECORD of a package with such a name, a schema collection and a package collection of a `%ROWTYPE`, through an interface and a block's `@PlsqlType`, each next to an unquoted namesake of another shape, which they do not reach | ✅ Validated: such a name is bound with every part in quotes, the one spelling drivers 23, 21 and 19 all resolve |
| Names whose quotes hold a dot, created as `CREATE TYPE "Dot.T"`: a `%ROWTYPE`, an OBJECT and a collection of it, a package RECORD, a package collection of a `%ROWTYPE` and a RECORD of a package with such a name, through an interface and a block's `@PlsqlType`, on drivers 23, 21 and 19 | ✅ Validated |
| Names whose quotes hold a double quote | ❌ Not supported by the database: Oracle refuses a double quote in any name, quoted or not, with `ORA-25716` on 23ai ([Database Object Names and Qualifiers](https://docs.oracle.com/en/database/oracle/oracle-database/19/sqlrf/Database-Object-Names-and-Qualifiers.html)) |
| JavaBean without a default constructor, when reading | ❌ Not supported, with a clear error |
| JavaBean without a setter, when reading | ❌ Not supported, with a clear error |

## Attributes of composite types

| Attribute type | Java type | Status |
|---|---|---|
| `NUMBER`, `VARCHAR2`, `DATE`, enum | Types from the scalar table | ✅ Validated |
| `VARCHAR2` | `Boolean` by `Y`/`N`, or by the literals of `@PlsqlBoolean`, such as `S`/`N` | ✅ Validated |
| `NUMBER` | `Boolean` as `1`/`0`, or by the literals of `@PlsqlBoolean` | ✅ Validated |
| `CHAR(1)` in a `%ROWTYPE` | `boolean` by the literals of `@PlsqlBoolean` on the record component | ✅ Validated |
| `TIMESTAMP` | `LocalDateTime` | ✅ Validated |
| `TIMESTAMP WITH TIME ZONE` | `OffsetDateTime`, `ZonedDateTime` (keeps the region), `Instant` | ✅ Validated |
| `TIMESTAMP WITH LOCAL TIME ZONE` | `OffsetDateTime`, `Instant` | ✅ Validated |
| Type with time zone in `LocalDateTime` | Rejected with `PlsqlMappingException` | ✅ Validated |
| `DATE` or `TIMESTAMP` in `Instant`, `OffsetDateTime` or `ZonedDateTime` | Rejected with `PlsqlMappingException` | ✅ Validated |
| `RAW` | `byte[]` | ✅ Validated |
| `CHAR`, `NVARCHAR2` | `String` | ✅ Validated |
| `BINARY_DOUBLE` | `Double` | ✅ Validated |
| `BOOLEAN` in RECORD or OBJECT | `Boolean`, in both directions, including `null`. `@PlsqlBoolean` has no effect | ✅ Validated |
| `CLOB` when reading | `String` | ✅ Validated |
| `CLOB` when writing | `String`, in a temporary LOB | ✅ Validated |
| `BLOB` | `byte[]`, in a temporary LOB when writing | ✅ Validated |
| `REF` to an object type, a pointer to a row of an object table, as an attribute or as a collection's element ([#125](https://github.com/rponte/penitent/issues/125)) | Refused with `PlsqlMappingException`, naming the attribute or the collection, by `validate` and by the call alike, even when the value is `null`; an attribute the class names in `@PlsqlIgnoreAttributes` is skipped instead | ❌ Not supported, with a clear error |
| `XMLTYPE` as an OBJECT's attribute, a RECORD's field, and a collection's element, `TABLE OF` and `INDEX BY` ([#386](https://github.com/rponte/penitent/issues/386)) | Refused with `PlsqlMappingException`, naming the attribute or the collection, by `validate` and by the call alike. An attribute the class names in `@PlsqlIgnoreAttributes` is sent `NULL`, with `writesNull`; read, it is refused without Oracle's XML jars, whose absence makes the driver fail with `ORA-17001` on every attribute, the ignored ones too, and skipped with them. Before, refused as a type of `SYS` that does not exist | ❌ Not supported, with a clear error |
| A value of a composite that comes back with fewer attributes than the proxy described its type with, or more while of that type itself, as after the type changed, or as the database or the driver hands back its old shape; a subtype returned as its supertype is read by the supertype's attributes | Refused with `PlsqlExecutionException`, naming the type and both counts, after the routine ran; the proxy's types read again on the next call | ✅ Validated |

## Collections

| Form | Status |
|---|---|
| Schema-level `TABLE` and `VARRAY` of scalars | ✅ Validated |
| Schema-level `TABLE` of OBJECT | ✅ Validated |
| Package-level `TABLE` of scalars, RECORD or `%ROWTYPE` | ✅ Validated |
| Empty collection and `null` element | ✅ Validated |
| A `NULL` collection, read ([#213](https://github.com/rponte/penitent/issues/213)): `null`, wherever it comes back: a return value, an `OUT`, an `IN OUT`, a block's `:result`, an attribute, a field, a `%ROWTYPE` column or an element. An empty collection is an empty list | ✅ Validated |
| `null` sent as a collection ([#213](https://github.com/rponte/penitent/issues/213)): `NULL`, so a `NULL` read and sent back stays `NULL` | ✅ Validated |
| An `INDEX BY` table, which Oracle never makes `NULL`: an empty one is an empty list | ✅ Validated |
| `Optional<List<T>>` as a return value or a block's `:result` ([#213](https://github.com/rponte/penitent/issues/213)): `Optional.empty()` for `NULL`, and `Optional.of(List.of())` for an empty collection. Inside a `PlsqlOut` it is refused, as any `Optional` is | ✅ Validated |
| `List<T>`, `T[]` or primitive array parameter | ✅ Validated |
| `List<Boolean>` as parameter and return value, with `@PlsqlBoolean` on the parameter or on the method | ✅ Validated |
| `Set<T>` parameter | ✅ Validated |
| `List<T>` or `T[]` attribute | ✅ Validated |
| `VARRAY` attribute | ✅ Validated |
| `List<T>` return value | ✅ Validated |
| `ArrayList<T>` return value | ✅ Validated |
| `T[]`, `Set<T>` or `Collection<T>` return value | ❌ Not supported, with a clear error |
| `null` in place of the whole collection | ✅ Validated: sent as `NULL`, and a `NULL` return value is `null` ([#213](https://github.com/rponte/penitent/issues/213)) |
| `TABLE` and `VARRAY` of `TIMESTAMP` with time zone, in a `List` or array of `OffsetDateTime`, `ZonedDateTime` (keeps the region) or `Instant`, including in `OUT` and attributes | ✅ Validated |
| `LocalDateTime` element in a collection with time zone, or an element with time zone in a plain `TIMESTAMP` collection: rejected before the call | ✅ Validated |
| Collection of collections (`TABLE OF NAME_LIST_T`) in `List<List<T>>` or `T[][]`, in both directions, in the schema or in a package spec, at any depth, including `null` inner elements | ✅ Validated |
| Java element that does not match the levels of the collection, such as `List<String>` for a collection of collections: rejected before the call | ✅ Validated |
| Collection of collections as an attribute of an OBJECT, a field of a package RECORD or a column of a `%ROWTYPE`, in `List<List<T>>` or `T[][]`, in both directions, as a parameter is ([#612](https://github.com/rponte/penitent/issues/612)): its innermost elements scalars, a `TIMESTAMP WITH TIME ZONE`'s offset kept, `NUMBER`s read as `Boolean` by the flag, `null` and empty inner collections included. An inner element refused by its value is named by its own collection and the attribute; a Java property that does not match the levels is refused before the call | ✅ Validated |
| Collection of collections whose innermost elements are OBJECTs, package RECORDs or `%ROWTYPE`s, as a parameter, a return value and a RECORD's field ([#612](https://github.com/rponte/penitent/issues/612)): a `null` element goes as a composite does one level up, an OBJECT as `NULL`, a RECORD as one of `NULL` fields, refused if a field is `NOT NULL` | ✅ Validated |
| A converter of the innermost elements of a collection of collections, as `List<List<TaxId>>`, declared or registered: refused before the call on every path, a parameter, a return value, a block's value and an attribute, naming the way out, the converter's database type in its place, as `List<List<String>>`, which Java then converts ([#612](https://github.com/rponte/penitent/issues/612)); a parameter's message said only that the converter did not convert a `List` | ❌ Not supported, with a clear error |
| `INDEX BY PLS_INTEGER` as return value, `OUT` and RECORD field, in `List<T>`: the values, in index order, and the indexes are lost | ✅ Validated |
| `INDEX BY PLS_INTEGER` with its keys, in `Map<Integer, V>` ([#227](https://github.com/rponte/penitent/issues/227)): as a return value and an `OUT`, a `LinkedHashMap` in the order of the keys, or a `TreeMap` for a `SortedMap`; sent as an `IN` and an `IN OUT`, any `Map`, its keys in any order; sparse and negative keys, a `NULL` value, empty, and `null` sent as an empty one, which is what `NULL` is for an `INDEX BY`; of numbers, texts, `DATE`s, package RECORDs, a `null` one as `NULL` fields, and OBJECTs; a converter of the values; two in one call. Through an anonymous block, which hands the keys back in a `DBMS_SQL.NUMBER_TABLE`, and puts each value sent at its key; about 7 µs more a call, read, than the direct call a `List` keeps. Measured on 12.2 and 26ai with drivers 19, 21 and 23. Refused before the call: a `Map` for a collection that is not an `INDEX BY`, another `Map` than `Map`, `SortedMap` or `TreeMap` read, keys that are not `Integer`, and a `null` key | ✅ Validated |
| `INDEX BY PLS_INTEGER` as an `IN` or `IN OUT` parameter from a `List<T>` or an array, from index 1, as a `TABLE OF` is numbered ([#227](https://github.com/rponte/penitent/issues/227)), through the block above: the driver numbers from 0, so it was refused | ✅ Validated |
| `INDEX BY` written to a RECORD field, with its keys or from a `List` | ❌ Not supported, with a clear error: the driver numbers from 0, not from 1 |
| `INDEX BY` sent from a `@PlsqlBlock`, named by `@PlsqlType` on a parameter: of numbers and of OBJECTs, `null` and an empty list included, refused by `validate` and before the first call alike, as a routine's is; a RECORD holding one, as before. Before, its values arrived shifted to index 0, without a word: `[1, 10]` as `l(0) = 1, l(1) = 10`. The way out, a `TABLE OF` that the block copies into the `INDEX BY` from index 1, validated ([#359](https://github.com/rponte/penitent/issues/359)) | ❌ Not supported, with a clear error |
| An `INDEX BY VARCHAR2` in a `@PlsqlBlock`, as `:result`, as a `PlsqlOut` or sent, and an `INDEX BY` read into `List<ZonedDateTime>`, as `:result` or as a `PlsqlOut`: refused by `validate` and before the first call alike, as a routine's are. Before, a block read the values without their keys, and the dates as `null`, without a word. An `INDEX BY` read into `List<OffsetDateTime>` works ([#359](https://github.com/rponte/penitent/issues/359)) | ❌ Not supported, with a clear error |
| `INDEX BY VARCHAR2`: rejected, because the driver does not write it and, when reading, loses the keys. No `Map` so far ([#227](https://github.com/rponte/penitent/issues/227)) | ❌ Not supported, with a clear error |
| `INDEX BY` read into `List<ZonedDateTime>`: rejected, because the driver would deliver nulls. Use `OffsetDateTime` or `Instant` | ❌ Not supported, with a clear error |
| `INDEX BY` of `DATE` or `TIMESTAMP` read into a `LocalDateTime`, a `LocalDate`, a `String` or a `java.sql.Date`, as a return value, an `OUT`, a RECORD's field or a block's value: refused by `validate` and before the call, naming `java.sql.Timestamp` ([#639](https://github.com/rponte/penitent/issues/639)). The driver gives an `INDEX BY`'s elements as `null` through its own types, which these are read from: a `LocalDateTime` and a `LocalDate` came back `null`, without an error, and a `String` and a `java.sql.Date` went through the JVM's time zone, which shifted a wall time that zone skipped, `00:30` read `01:30` in `America/Sao_Paulo`. Measured on 12.2 and 26ai with drivers 19, 21 and 23. A `java.sql.Timestamp` reads it, and an `INDEX BY` of `TIMESTAMP WITH LOCAL TIME ZONE` into an `Instant` or an `OffsetDateTime` | ❌ Not supported, with a clear error |

## Cursors

| Form | Status |
|---|---|
| `SYS_REFCURSOR` as return value, in a `List<T>` of `record` or JavaBean | ✅ Validated |
| Columns without a property are ignored; no column matching, or a property no column has, is an error | ✅ Validated |
| Empty cursor becomes an empty list | ✅ Validated |
| Numeric column in `Boolean`, as `1`/`0`. Any other value is a `PlsqlMappingException` | ✅ Validated |
| `BOOLEAN` column in `Boolean`, alone or in a row, including `null`, from driver 23 on | ✅ Validated |
| `BOOLEAN` column before driver 23: see [Driver versions](#driver-versions) | ❌ Not supported, with a clear error |
| Strongly typed `REF CURSOR` | ✅ Validated |
| An `XMLTYPE` column, of a weak or a strong cursor, of a routine or a block's `:result` ([#386](https://github.com/rponte/penitent/issues/386)): refused before any row is read, naming the column and its text as `XMLSERIALIZE(DOCUMENT doc AS CLOB)` or `getClobVal()`. Before, `NoClassDefFoundError`, a JVM `Error`; with Oracle's XML jars, the `toString()` of an `oracle.xdb.XMLType`, without a word | ❌ Not supported, with a clear error |
| A nested cursor column, `CURSOR(...)`, read into a `List` property of a record or a JavaBean, of a routine's return value, an `OUT` or a block's `:result` ([#121](https://github.com/rponte/penitent/issues/121)): each child row mapped as a cursor's rows are, a record, a JavaBean or a scalar of a one-column child; parents with one child, two and none, an empty list; an empty parent cursor; two cursor columns in a row; two levels; a `TIMESTAMP`, a `CLOB` and a `DATE` in a child row, and a `BOOLEAN` on 23ai and later with driver 23; 1200 parents, with `OPEN_CURSORS` at 50 too, each child read while its row is current and closed once read, and the cursor's fetch size bounded as for one no property reads; a child that fails while read, `ORA-01476`, failing the call with the connection back to the pool; a child whose rows do not fit their type, refused naming the parent's column and the child's. Oracle never hands a `NULL` child: a `CASE` or an `NVL` around `CURSOR(...)` fails with `ORA-22902`. Each child costs about a round trip: see [A column that is a cursor](types.md#a-column-that-is-a-cursor) | ✅ Validated |
| A nested cursor column, `CURSOR(...)`, into any other Java type than a `List` of a type, a record's or a JavaBean's property, as an `Object`, a `ResultSet`, a `String`, a `Set` or a raw `List`, or a one-column cursor's element, the cursor empty or not ([#389](https://github.com/rponte/penitent/issues/389)): refused before any row is read, naming the column and saying to declare a `List`. Before, an `Object` or a `ResultSet` got the driver's `ResultSet`, closed by the time the call returned, without a word, and any other type was refused naming a JDK proxy | ❌ Not supported, with a clear error |
| A nested cursor column, `CURSOR(...)`, no property maps, in a cursor of more rows than `OPEN_CURSORS`: a function's, an `OUT`, a block's with two such columns, a record and a JavaBean, 1200 rows, with `OPEN_CURSORS` at 50, Oracle's default, and at the images' 300 and 1000 ([#401](https://github.com/rponte/penitent/issues/401)). The server opens each row's nested cursor, read or not, until it is closed: each is closed as the row is read, which costs no round trip, and driver 23's fetch size tuning, `oracle.jdbc.fetchSizeTuning`, which held them even closed against 21c, 23ai and 26ai, is turned off for that cursor alone, setting the fetch size it has on its statement; other cursors keep it. Measured: at most 13 cursors open with one such column, 23 with two. An `ORA-01000` while reading such a cursor all the same, as with a pool's `defaultRowPrefetch` of 100 against `OPEN_CURSORS` at 50, is refused at the first fetch naming the columns, the fetch size, about how many were open at once, and the ways out, fetching fewer rows among them ([#407](https://github.com/rponte/penitent/issues/407)), and so is one read into a `List` ([#121](https://github.com/rponte/penitent/issues/121)); measured at 50, one such column reads at 47 rows a fetch and fails at 48, two read at 20 and fail at 30. Before, `ORA-01000` after about 30 rows with `OPEN_CURSORS` at 50, and about 280 or 990 at 300 or 1000. What such a cursor costs, in round trips, is in [A column that is a cursor](types.md#a-column-that-is-a-cursor) ([#403](https://github.com/rponte/penitent/issues/403)) | ✅ Validated |
| A cursor as a routine's `IN` or `IN OUT` parameter, weak or strong, of a package or standalone, a function or a procedure, by position or by name, from a `List`, `null`, a `PlsqlOut` empty or not, or a JDBC `ResultSet`: refused by `validate` and before the first call alike, naming the parameter and pointing to a block that opens the cursor. Before, it passed `validate` and failed at the call with the driver's error (`ORA-17004`, `ORA-17012`, `ORA-17018`), or, with `null`, the routine raised `ORA-01001` ([#358](https://github.com/rponte/penitent/issues/358)). Sending rows by value is [#364](https://github.com/rponte/penitent/issues/364) | ❌ Not supported, with a clear error |
| The ways out, through a `@PlsqlBlock`: a cursor opened over a query, with `OPEN ... FOR` or a `CURSOR(...)` expression inside a `SELECT ... INTO`, handed to a function, a procedure with an `OUT`, a strong cursor, and an `IN OUT` read back; or opened over rows sent from Java as a `TABLE OF` OBJECT, package RECORD or `%ROWTYPE`, empty and `null` included. A `CURSOR(...)` expression outside SQL fails to compile, `PLS-00405` ([#358](https://github.com/rponte/penitent/issues/358)) | ✅ Validated |
| A block's parameter named `@PlsqlType("SYS_REFCURSOR")`: refused as a cursor, read and never sent, by `validate` and before the first call. Before, it was refused as a composite type, asking for a collection type ([#358](https://github.com/rponte/penitent/issues/358)) | ❌ Not supported, with a clear error |
| `Set<T>` or `Collection<T>` return value | ❌ Not supported, with a clear error |
| `CLOB` column in `String` | ✅ Validated |
| `JSON` column in `String`, `null` included, from Oracle 21c on, with driver 21 or later | ✅ Validated |
| `JSON` column in a `Map<String, Object>`, a `List<Object>`, a number or a `Boolean` of a record or a JavaBean, `null` included, with driver 21 or later; a `Map` or a `List` with other type arguments is refused | ✅ Validated |
| `TIMESTAMP` column in `LocalDateTime` | ✅ Validated |
| Column with time zone in `OffsetDateTime`, `ZonedDateTime` or `Instant` | ✅ Validated |
| Column with time zone in `LocalDateTime`, or `TIMESTAMP` in `Instant`: rejected when reading, with the column in the message | ✅ Validated |
| OBJECT column in a `record` or JavaBean property; a `NULL` one becomes `null` | ✅ Validated |
| A cursor's column that is a collection, a nested table or a `VARRAY`, `CAST(MULTISET(...))` or a constructor, `NULL` included, into any type, a `List`, an `Object`, a `String` or a `java.sql.Array`, of a record or a JavaBean, of a one-column cursor, of a routine's return value, an `OUT` or a block's cursor, with rows or none ([#409](https://github.com/rponte/penitent/issues/409)): select its elements as rows of their own, with `TABLE()` and their parent's key, or return it inside an OBJECT column. Before, an `Object` got the driver's `oracle.sql.ARRAY`, another type was refused naming a JDK proxy, and a `List` at the first row only, a cursor of no rows passing. A column no property claims is left alone. Reading it into a `List` is [#408](https://github.com/rponte/penitent/issues/408) | ❌ Not supported, refused before any row naming the property, the column and the collection's type |
| `BLOB` or OBJECT column in `String` | ❌ Not supported, with a clear error |
| Column matching a property without a setter | ❌ Not supported, with a clear error |
| Cursor of a scalar (`List<String>`, `List<BigDecimal>`, or any type of the scalar table, or with a converter on the element), read from its only column | ✅ Validated |
| Cursor of a scalar with more than one column: `PlsqlMappingException` naming the columns | ❌ Validated, with a clear error |

## Routines

| Form | Status |
|---|---|
| Package function and procedure | ✅ Validated |
| Name by the camelCase → SNAKE_CASE convention, or by `@PlsqlRoutine` | ✅ Validated |
| Session schema or `@PlsqlPackage(schema=...)` | ✅ Validated |
| Parameter with `DEFAULT` at the end of the list, omitted: one Java method per way of calling, including through overloads with the same name | ✅ Validated |
| `null` in a parameter with `DEFAULT`: goes as `NULL`, and Oracle does not replace it with the default | ✅ Validated |
| Omitting a parameter with `DEFAULT` in the middle of the list | ⚠️ With `BY_NAME`, validated. By position, not supported |
| Binding by name (`bind = BY_NAME`): by Java name or by `@PlsqlParam`, in any order, with `OUT` and `IN OUT` | ✅ Validated |
| `@PlsqlParam` bound by position, checked against the parameter at its position: in a call and in `validate`, `IN` and `OUT`, in any case, in the version of an overload the types chose, on a standalone routine, compiled with `-parameters` and without; one that names another parameter is refused, naming both ([#292](https://github.com/rponte/penitent/issues/292)) | ✅ Validated |
| Every routine call in named notation, by position too: `F(P_A => ?, P_B => ?)`, the names of the routine as the proxy described it, the log naming each value. Measured on 23ai, 21c and 19c, drivers 23 and 19: the same result as a call by position, with overloads by type, `DEFAULT` parameters left out at the end, quoted names, `OUT`, and a package of `SYS`, `DBMS_APPLICATION_INFO`; an overload that differs only by a parameter's name resolves, where a call by position was ambiguous ([#159](https://github.com/rponte/penitent/issues/159)) | ✅ Validated |
| Binding by position, after the routine changed while the application runs: a parameter with `DEFAULT` inserted in the middle, of the same type or another, and two parameters that swap places, get the values meant for them; a renamed parameter fails one call without running, with `PLS-00306`, and the next uses the new name. Before #159, the first three ran with the values in other parameters, with no error, and the rename ran with the value in the renamed one | ✅ Validated |
| A call that fails after the routine changed, while the method still fits it, as a parameter renamed binding by position: a `PlsqlExecutionException` that names the routine, says it was described again, that the call did not run and the next uses the new signature, with the parameters before and now; Oracle's `PLS-00306` follows, as its cause and its code. A `PLS-00306` the routine raises itself, the signature the same: as Oracle says it, and the dictionary read again at most once a second for it, not on every call ([#165](https://github.com/rponte/penitent/issues/165)) | ✅ Validated |
| `BY_NAME`: Java parameter with no match, duplicate name, or required parameter with no match | ❌ Not supported, with a clear error |
| `BY_NAME`: overload that differs only in a parameter name | ✅ Validated |
| `SYS` packages | ✅ Validated |
| `OUT` and `IN OUT` with `PlsqlOut<T>`: scalar, `BOOLEAN`, OBJECT, RECORD, `%ROWTYPE`, collection and, for `OUT`, cursor | ✅ Validated |
| Function with an `OUT` parameter | ✅ Validated |
| `@PlsqlBoolean` on `PlsqlOut<Boolean>`, in both directions | ✅ Validated |
| `PlsqlOut` picks between the `IN` and `OUT` versions of an overload | ✅ Validated |
| `OUT` parameter without `PlsqlOut`, `PlsqlOut` on an `IN` parameter, or untyped `PlsqlOut` | ❌ Not supported, with a clear error |
| If the call fails, the `PlsqlOut` keeps its previous value | ✅ Validated |
| If one `OUT` fails to be read, as `2147483648` into a `PlsqlOut<Integer>`, every `PlsqlOut` keeps its previous value, those read before it included, as in a block. Before, the ones read before it were already set ([#550](https://github.com/rponte/penitent/issues/550)) | ✅ Validated |
| `PlsqlOut`'s `isPresent`, `orElse`, `orElseGet` and `toOptional` ([#221](https://github.com/rponte/penitent/issues/221)): no value for SQL `NULL`, an empty list present, the supplier called only without a value; on an `OUT` and an `IN OUT` of a collection | ✅ Validated |
| Overloaded routine, with the version picked by the Java method's signature | ✅ Validated |
| Overload of `PLS_INTEGER`, `BINARY_INTEGER` or a subtype, such as `NATURAL`, beside `VARCHAR2` or `DATE`, with a `null` `Integer`: the version the Java type picks runs. Before #488's fix, the `VARCHAR2` one ran with no error, and beside a `DATE` one the call failed with `ORA-06550` (`PLS-00307`) ([#488](https://github.com/rponte/penitent/issues/488)) | ✅ Validated |
| Overload with `boolean`: the most restrictive version wins, `BOOLEAN`, then `NUMBER`, then `VARCHAR2` | ✅ Validated |
| Overload with `@PlsqlBoolean` on the parameter: the literals pick text or number, and `BOOLEAN` comes last | ✅ Validated |
| Overload where one version takes a type Penitent does not send (`BFILE`, `XMLTYPE`): the version of a type it sends wins, as for `DBMS_LOB.GETLENGTH`, `DBMS_LOB.SUBSTR` and `DBMS_AQ.ENQUEUE`; with such a type in a different parameter of each version, it is ambiguous ([#281](https://github.com/rponte/penitent/issues/281)) | ✅ Validated |
| A JSON document in Java, a `Map`, a `List` or a `PlsqlJson`, against an `XMLTYPE` version or parameter ([#437](https://github.com/rponte/penitent/issues/437)): no `XMLTYPE` takes it, so a version with a JSON parameter wins, as `DBMS_AQ.ENQUEUE`'s from 21c on; with none, the refusal says that it is a JSON document, which goes to Oracle's JSON type, naming the database's version before 21c, which has none, or as a `PlsqlJson` to a `CLOB` or a `VARCHAR2`. Before, it went to the `XMLTYPE` version, and was refused as XML, on every version, `DBMS_AQ.ENQUEUE` with a `Map` payload on 12.2 among them. A `List` that a version's `TABLE OF` takes, and a text to an `XMLTYPE`, are as before. On 12.2, 21c, 23ai and 26ai, in AL32UTF8 and WE8DEC | ❌ Not supported, with a clear error |
| Overload whose versions differ only in a collection or a composite, chosen by `@PlsqlType` on the parameter or on a `PlsqlOut`: a package's `TABLE` or a SQL `VARRAY` as `IN`, `OUT` and `IN OUT`, two OBJECTs and a RECORD of the same shape, by position and by name, `null`, `DBMS_OUTPUT.GET_LINES`; the name as on a block; on a routine not overloaded, a type that is not the argument's, or a scalar's, refused; a class's `@PlsqlType` that disagrees, refused ([#285](https://github.com/rponte/penitent/issues/285)) | ✅ Validated |
| The ambiguity's message says what tells the versions apart: `@PlsqlType` on the parameter only when they differ in collections or composites, with a type of one of them; binding by name, `PlsqlBind.BY_NAME` with `@PlsqlParam`, when bound by position and the versions name their parameters differently; `@PlsqlBlock`, always ([#285](https://github.com/rponte/penitent/issues/285)) | ✅ Validated |
| Overload with more than one version fitting the method and none more restrictive in every parameter | ❌ Not supported, with a clear error that says what tells the versions apart: `@PlsqlType` on the parameter for a collection or a composite, binding by name, or `@PlsqlBlock` |
| Interface that inherits methods from another | ✅ Validated |
| Package accessed through a private, public or chained synonym | ✅ Validated |
| A routine's type named through a synonym, which the dictionary records as the synonym's: a package's RECORD or collection, an OBJECT, a SQL collection and a table's `%ROWTYPE`, through a public, a private or a chained synonym, as `IN`, `OUT`, `IN OUT` and return value, and inside one, as an attribute, a field or an element; `DBMS_AQ.MESSAGE_PROPERTIES_T` through `DBMS_AQ`'s public synonym; in a call, in `validate` and in a stub. Found as the dictionary says it was named: an argument's by `ALL_ARGUMENTS.TYPE_OBJECT_TYPE`, which a synonym leaves empty, an attribute's or element's by its typecode not being there, so a type recorded as itself costs no query more; and resolved by Oracle itself, `DBMS_UTILITY.NAME_RESOLVE`, a round trip per kind of target, chains included, not `ALL_SYNONYMS`, about 45 ms a query on 21c ([#287](https://github.com/rponte/penitent/issues/287)) | ✅ Validated |
| A routine named through a synonym is called through it, and described at its target: a private or public synonym, of a package or a standalone function, with the schema declared or not, pointed to another package while the proxy exists, goes there on the next call, and on once the old one is dropped; to a package of another signature, or with a RECORD of its own, the call fails once, saying where the synonym points now, and the next one works | ✅ Validated |
| Package and types in another schema | ✅ Validated |
| Package with a quoted name (lower case), with `@PlsqlPackage("\"name\"")`; unquoted, the name is read in upper case | ✅ Validated |
| A name behind a database link: a private, public or chained synonym of a package, a standalone routine's synonym, a block's `@PlsqlType` of a type or of a package's type through such a synonym, and a name with `@link` in `@PlsqlPackage` or `@PlsqlRoutine` ([#75](https://github.com/rponte/penitent/issues/75)): refused before the call, by `validate` and by a stub alike, saying it is a synonym of `OWNER.NAME` in the database of link `LINK`, and pointing to a `@PlsqlBlock` with scalars, which works, measured through a link to the same database on Oracle Free. A link Oracle reaches, to an object the other database has, is told by `NAME_RESOLVE`; one it does not, absent or not answering, or an object the other database does not have, which `NAME_RESOLVE` takes as a name that does not exist, `ORA-06564`, by `ALL_SYNONYMS`, only once the name failed: one query a synonym followed, the private and the public one at once, and a cycle of synonyms stops where it started, so a name that is not there costs one query, about 65 ms on 21c, where the view itself costs 60,000 buffer gets, and under a millisecond on 19c and 26ai. Before, "does not exist or is not visible to this user". Calling through the link is [#391](https://github.com/rponte/penitent/issues/391) | ❌ Not supported, with a clear error |
| A synonym of this database that leads to nothing a call can use, for a package, a standalone routine, a block's `@PlsqlType` or a stub ([#75](https://github.com/rponte/penitent/issues/75)): to a name that is not there, through a chain or a public synonym, to another kind of object, such as a table, or to an object not granted, such as a function this user sees but may not execute, is refused before the call and by `validate`, saying it is a synonym of `OWNER.NAME`, which is not a package this user may use, and why it may not be; a cycle of synonyms, or a synonym that leads into one, names the cycle, `A -> B -> A`, which Oracle refuses as `ORA-01775`. Before, "does not exist or is not visible to this user", naming the synonym. Found by `ALL_SYNONYMS`, once the name failed, as a link Oracle did not reach: one query a synonym followed and one for the name at the end. A package dropped behind its synonym while the application runs fails its call as Oracle does, `PlsqlExecutionException`; a proxy described after that is refused saying where the synonym points; created again, both call it. A link whose database stops answering, and answers again, leaves the refusal of a synonym through it alike, and a `@PlsqlBlock` through it fails as Oracle does while it is down and works once it is back | ❌ Not supported, with a clear error |
| `PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR` off ([#394](https://github.com/rponte/penitent/issues/394)): a package, a standalone routine, a block's `@PlsqlType` or a package's type that is not there, or a synonym of a name that is not there, a cycle of synonyms, or a synonym of another database's object Oracle did not reach, fails with the generic "does not exist or is not visible to this user" and a hint to turn the feature on, with no query of `ALL_SYNONYMS`; by the call, every call again, `validate`, a view and a stub alike. Every routine of an `@PlsqlSchema` interface resolved at once, the others are called. A name with `@link` in it is still refused naming the link; a name that resolves, with a routine not there, lists the routines, with no hint. On, the default, the messages above. `PlsqlSettings.toString()` shows every feature, on or off | ✅ Validated |
| Standalone function and procedure, with `@PlsqlSchema`: by position and `BY_NAME`, with `OUT`, omitted `DEFAULT`, no parameters, through a synonym, with an explicit schema, and next to `@PlsqlBlock` methods | ✅ Validated |
| `@PlsqlPackage` and `@PlsqlSchema` on the same interface, or `@PlsqlPackage("")` | ❌ Not supported, with a clear error when the proxy is created |

## Anonymous blocks (`@PlsqlBlock`)

| Form | Status |
|---|---|
| Scalar parameters matched by name, including repeated ones | ✅ Validated |
| `@PlsqlParam` | ✅ Validated |
| A parameter marked `@PlsqlTransient`, which the block leaves out: not used by any placeholder, of any type, not checked, without a name in the class file, with `validate` and on the call ([#352](https://github.com/rponte/penitent/issues/352)) | ✅ Validated |
| A parameter that no placeholder uses, one placeholder or several, the block having none, or only in a comment, a string literal or `:result`: refused by `validate` and before the first call, with the same message naming the parameters and the placeholders. Before, its value was dropped without a word ([#352](https://github.com/rponte/penitent/issues/352)) | ❌ Not supported, with a clear error |
| `@PlsqlTransient` on a parameter the block uses, or together with `@PlsqlParam`, `@PlsqlType`, `@PlsqlConvert` or `@PlsqlBoolean`; on a block's `PlsqlOut`; on a routine's parameter, a package's or a standalone function or procedure, by position or by name, a `PlsqlOut` included, and in a stub of `penitent-test`: refused by `validate` and before the first call, with the same message; compiled without `-parameters`, the message names the parameter by its position, as `#2` ([#352](https://github.com/rponte/penitent/issues/352)) | ❌ Not supported, with a clear error |
| Scalar or `BOOLEAN` `:result`, or composite with `resultType` | ✅ Validated |
| A `Boolean` `:result` or bind with `@PlsqlBoolean(nullAs = ...)` alone, which declares no literals: PL/SQL's `BOOLEAN`, `nullAs` applied to a `NULL` read, as a routine's `BOOLEAN` ([#553](https://github.com/rponte/penitent/issues/553)). Before, the annotation's presence made it a text, sent as `Y`/`N`, and a block that assigned a `BOOLEAN` to `:result` failed with `PLS-00382` | ✅ Validated |
| Composite `:result` without `resultType`, typed by `@PlsqlType` on its class, as a parameter is: a record, a JavaBean, `Optional`, `NULL`, an OBJECT, a package RECORD and a `%ROWTYPE`, its nested types checked on the first call; with `resultType` too, the two must agree. Before, the class's annotation was ignored and the block failed with `PLS-00382` ([#312](https://github.com/rponte/penitent/issues/312)) | ✅ Validated |
| Composite `:result` that nothing types, neither `resultType` nor `@PlsqlType` on its class: refused in `validate` and before the first call, saying what to declare. Before, it reached the database and failed with `PLS-00382` ([#312](https://github.com/rponte/penitent/issues/312)) | ❌ Not supported, with a clear error |
| Collection `:result`, with `resultType` naming the collection: scalars, OBJECT or collections; `NULL` is `null`, as for a routine ([#213](https://github.com/rponte/penitent/issues/213)) | ✅ Validated |
| Cursor `:result`, opened with `OPEN :result FOR` or declared with `resultType = "SYS_REFCURSOR"`, of `record`, JavaBean or scalar | ✅ Validated |
| An Oracle type a block names, in `resultType` or in `@PlsqlType` on a parameter or on a class, that does not exist or does not fit the Java type: a composite into a `List` or a `String`, a collection into a record, a collection of scalars into records or of composites into a `String`, its levels, and a class that does not cover its attributes, an `Optional` too. Refused by `validate` and before the first call, with the same message. Before, `validate` passed them, and some passed the first call while the value was `null` ([#338](https://github.com/rponte/penitent/issues/338)) | ❌ Not supported, with a clear error |
| `List` `:result` without `resultType` and without `OPEN :result FOR` (in a comment or literal it does not count) | ❌ Not supported, with a clear error |
| Cursor or collection `:result` declared as something other than `List<T>`, or composite `resultType` declared as a `List` | ❌ Not supported, with a clear error |
| Block without output | ✅ Validated |
| Block inconsistent with the method signature | ❌ Validated, with a clear error |
| `PlsqlOut` in a block, at a single placeholder ([#356](https://github.com/rponte/penitent/issues/356)): `OUT` when empty, `IN OUT` with `PlsqlOut.of(value)`, an empty one reaching a routine's `IN OUT` as `NULL`; with `:result` and in a `void` method, several in one block, named by `@PlsqlParam`; a scalar, a date, a decimal, a PL/SQL `BOOLEAN`, a flag by `@PlsqlBoolean` both ways, a converter both ways, an OBJECT typed on the parameter or on its class, a package RECORD, a `%ROWTYPE`, a schema and a package collection, an `INDEX BY` read, and a cursor opened with `OPEN :name FOR` or named by `@PlsqlType("SYS_REFCURSOR")`; `NULL` replacing a value, a `NULL` collection and OBJECT read as `null` and an empty collection as an empty list, a cursor the block does not open and an `INDEX BY` nothing assigns as an empty list, a RECORD placeholder the block never hands to anything as `null`, and `PlsqlOut.of(null)` reaching a routine's `IN OUT` as `NULL`; `validate`; on 26ai, 21c and 19c, with drivers 23 and 19 | ✅ Validated |
| A block's call that fails, after the block or the routine it calls assigned the output: every `PlsqlOut` keeps the value it had, since the driver cannot read an output after the error ([#356](https://github.com/rponte/penitent/issues/356)) | ✅ Validated |
| A `PlsqlOut` whose placeholder the block uses more than once, as in `:x := :x + 1`: each occurrence is a bind of its own, and binding by name is refused by the driver for a name used twice (`ORA-17135`, drivers 19, 21 and 23). Refused by `validate` and before the first call, with the same message, pointing to an input and an output ([#356](https://github.com/rponte/penitent/issues/356)) | ❌ Not supported, with a clear error |
| A block that reaches into an output's placeholder, a `PlsqlOut` or `:result`, with a field, an attribute or an element, as in `:v.origin := 'SP'`, `select ... into :v.origin`, `pkg.fill(:v.origin)`, `:v(1) := 'x'`, or a read of one: Oracle does not carry it back, and a RECORD's or a `%ROWTYPE`'s field written came back `null` without a word, an OBJECT's attribute failed with `ORA-06530`, an element with `ORA-06531`, and a read with `ORA-17021`, in plain JDBC too, on 26ai and 19c, with drivers 23 and 19. Refused by `validate` and before the first call, with the same message, pointing to the output assigned whole or handed to a routine; read past comments, blanks and quoted fields ([#370](https://github.com/rponte/penitent/issues/370)) | ❌ Not supported, with a clear error |
| What Oracle carries back of a block's output, not refused ([#370](https://github.com/rponte/penitent/issues/370)): a collection's method called as a statement of its own, as in `:v.extend(2);`, `:v.delete(1);` and `:v.trim;`, an OBJECT's member procedure, as in `:v.set_name('x');`, a method of a field, as in `:v.names.extend;`, and a field of an element, written, selected into or handed to a routine's `OUT`, as in `:v(1).street := 'x'`; on 26ai and 19c, with drivers 23 and 19 | ✅ Validated |
| A block that writes into an input's placeholder, one that is not a `PlsqlOut`: assigned, whole or a field or an element, as in `:x := 5`; an `INTO` target, of a `SELECT`, a `FETCH`, a `RETURNING` or an `EXECUTE IMMEDIATE`, `BULK COLLECT` too; or an `OUT` bind of `EXECUTE IMMEDIATE`. Bound `IN` only, each occurrence a bind of its own, the write reached neither the caller nor a later read, without a word, and a field or an element failed with `ORA-06530` or `ORA-06531`, in plain JDBC too, on 26ai and 19c, with drivers 23 and 19. Refused by `validate` and before the first call, with the same message, pointing to a `PlsqlOut` or a variable of the block ([#372](https://github.com/rponte/penitent/issues/372)) | ❌ Not supported, with a clear error |
| An input that a block hands to a routine, an `IN OUT` argument too, to a method called as a statement of its own, or to `EXECUTE IMMEDIATE` `USING IN OUT`, which it may only feed: not refused, and fed as sent; what the routine writes into it is lost ([#372](https://github.com/rponte/penitent/issues/372)) | ✅ Validated |
| A block's `PlsqlOut` that is raw, `@PlsqlTransient`, `null`, a `List` or a composite without `@PlsqlType`, a cursor not read into a `List`, a cursor holding a value, which is never sent, and an `INDEX BY` holding a value, which the driver would write from index 0 ([#356](https://github.com/rponte/penitent/issues/356)) | ❌ Not supported, with a clear error |
| `null` as parameter | ✅ Validated |
| `boolean` or `Boolean` parameter, including `null`: goes as a PL/SQL `BOOLEAN` | ✅ Validated |
| `PlsqlJson` parameter and `:result`, Oracle's `JSON` type both ways, `null` included, `Optional<PlsqlJson>` as `:result` only, as for any type, above 32 KB; from 21c on, with driver 21 or later ([#136](https://github.com/rponte/penitent/issues/136)) | ✅ Validated |
| `PlsqlJson` parameter or `:result` on 19c, or with driver 19, where the `JSON` type does not cross: refused before the call, the block never run, pointing at a `String` converted in the block ([#136](https://github.com/rponte/penitent/issues/136)) | ❌ Not supported, with a clear error |
| `@PlsqlBoolean` on the parameter or on the method: replaces `BOOLEAN` with the literal | ✅ Validated |
| Composite or collection parameter, with `@PlsqlType` on the parameter or on the composite's class: OBJECT, collection of scalars, of OBJECT or of collections, and `null` | ✅ Validated |
| A block's `@PlsqlType` and `resultType` naming a type of another schema, `SCHEMA.TYPE`, `SCHEMA.PACKAGE.TYPE` and `SCHEMA.TABLE%ROWTYPE`, or reached through a private synonym of an OBJECT, a collection, a package or a table, resolved as PL/SQL resolves them; one that does not exist, refused naming it; on 23ai, 21c and 19c | ✅ Validated |
| `@PlsqlType` on a class naming its type through a private or public synonym, a chain of them, or with its schema: an OBJECT, a package RECORD, a `%ROWTYPE`, a quoted name, in lower case; on a block's parameter and `:result`, a routine's parameter, return value, `OUT` and `IN OUT`, and a nested type's class; one naming another type, or none, refused naming both. Before, compared as text and refused ([#313](https://github.com/rponte/penitent/issues/313)) | ✅ Validated |
| A block's `@PlsqlType` resolved by Oracle itself, `DBMS_UTILITY.NAME_RESOLVE`, in a round trip whatever the synonyms: through a public synonym, a synonym of a synonym, a package's public synonym, a view's `%ROWTYPE`; with the schema named, no public synonym counts | ✅ Validated |
| Composite or collection parameter without `@PlsqlType` | ❌ Not supported, with a clear error |
| `:` inside a string literal, including `q'[...]'`, a comment or a quoted identifier: not a placeholder | ✅ Validated |
| `?` inside a string literal and a comment | ✅ Validated |

## Error handling

| Situation | Behavior | Status |
|---|---|---|
| Nonexistent routine, package or standalone routine, wrong arity, procedure × function | `PlsqlMappingException` saying what the database expects | ✅ Validated |
| A package or standalone routine left INVALID by a failed compilation, which lists none of its routines: `PlsqlMappingException` saying it is INVALID and how to compile it, not that it does not exist; on 19c, resolving its name compiles it, and the call works | `PlsqlMappingException` | ✅ Validated |
| Attribute without a property, mismatched `@PlsqlType`, duplicate Oracle name | `PlsqlMappingException` naming the problem | ✅ Validated |
| Any mapping error of a method, in a call or in `validate` | The message starts with `method(types): `, once, and the detail does not repeat the method; the routines that exist are listed once each, overloads included | ✅ Validated |
| `RAISE_APPLICATION_ERROR` | `PlsqlRoutineRaisedException` with Oracle's message in `getMessage()`, the unsigned number in `getCode()` and the text in `getReason()`, including multi-line text. The `SQLException` is kept as the cause | ✅ Validated |
| `RAISE` of an exception with `EXCEPTION_INIT` in the `-20000` to `-20999` range | `PlsqlRoutineRaisedException` with the code, and an empty `getReason()`: nobody supplied a text | ✅ Validated |
| A value the driver does not accept in an attribute or element, such as text in a `NUMBER` | `PlsqlMappingException` with the Oracle type and the attributes, instead of a driver exception | ✅ Validated |
| Native error during execution: `NO_DATA_FOUND`, `TOO_MANY_ROWS`, `ZERO_DIVIDE`, `VALUE_ERROR`, number and date conversion, user-defined exception without `EXCEPTION_INIT`, null collection and object, `CASE_NOT_FOUND`, constraints, value too large, invalid dynamic SQL and `ORA-21000` | `PlsqlRoutineRaisedException`, with the native code | ✅ Validated |
| Code not listed in `PlsqlFailure`, during execution, sent by the database | `PlsqlRoutineRaisedException`. Includes infrastructure errors the list does not anticipate | ⚠️ Validated by the rule, without triggering the error |
| An error the driver raises itself, in the client, during execution, whatever its code: `ORA-17001`, `ORA-17004`, driver 23's `ORA-18722`; and a failure of the driver itself, which Penitent wraps with code 0 after discarding the connection. Only an error the database sent carries `oracle.jdbc.OracleDatabaseException` as its cause, measured with drivers 19, 21 and 23 | `PlsqlExecutionException`, never `PlsqlRoutineRaisedException`. Before #141's fix, a code outside the driver's old range, and the failure with code 0, were the routine's | ✅ Validated |
| A runtime exception or an `AssertionError` the driver throws of its own, outside `execute()` too: binding a value, registering an `OUT`, building an object type or a collection; reading the return value, an `OUT`, a cursor's rows, a `Struct`'s attributes, an `Array`'s elements; writing or freeing a temporary LOB; preparing or closing the statement; reading the dictionary; in a routine and in a block. A converter's own failure, and a failure while the call log reads a value | Binding: `PlsqlMappingException` naming the parameter, the connection kept. Anywhere else: `PlsqlExecutionException` naming the call, "SCHEMA.PKG.ROUTINE: the Oracle driver failed itself in ...", the connection discarded. Freeing a LOB after the call: ignored. The original is the cause. A converter's failure: `PlsqlMappingException`, the connection kept; the log's: ignored. Any other `Error`, such as a `StackOverflowError`: as it is. Before #147's fix, each escaped bare. Validated with a driver made to fail in each place, through a JDK proxy, as a pool's would be; the real cases known, such as a cursor with a `JSON` column on driver 19, fail in `execute()` | ✅ Validated |
| A constraint the routine declares on a formal parameter, broken at entry: `POSITIVE`, `NATURAL` or a `RANGE` below or above, `SIMPLE_INTEGER` or a `NOT NULL` subtype with `null`, `PLS_INTEGER` beyond its range; and on its return value | `PlsqlRoutineRaisedException`, codes `6502` and `1426`, the stack only at `line 1`: the routine's contract | ✅ Validated |
| The same constraints on an `IN OUT` ([#484](https://github.com/rponte/penitent/issues/484)): `NATURALN`, `POSITIVEN` or `SIMPLE_INTEGER` with `null`, `NATURAL`, `POSITIVEN` or a `RANGE` out of range. Bound directly, Oracle converts the `NUMBER` the driver sends and checks none of them, so a `null` reached a `NATURALN`; Penitent passes a `PLS_INTEGER` variable instead, which Oracle checks. Measured on 12.2, 19c, 21c, 23ai and 26ai, with drivers 19, 21 and 23 | `PlsqlRoutineRaisedException`, codes `6502` and `1426`, before the routine runs | ✅ Validated |
| `ORA-06502` at the call, before the routine runs, as a constraint above refuses it ([#438](https://github.com/rponte/penitent/issues/438)): the failure adds that it came from the call, before the routine ran, and names the arguments that were null and the `OUT`s, a `NOT NULL` subtype's refusal, or says that none was null, a value out of the subtype's range. Oracle said only `value or conversion error`, which read as the routine's own; the dictionary gives the base type alone, `NATURALN` as `BINARY_INTEGER`, so the call cannot be refused before. Told by the stack, only the call's block's lines and none of a stored unit's; an `ORA-06502` of the routine's body, or of a `NULL` it returns, stays as it is. On 12.2, 21c, 23ai and 26ai, with drivers 19, 21 and 23 | `PlsqlRoutineRaisedException`, code `6502`, its message kept and explained | ✅ Validated |
| A size or a precision on a formal parameter: a `VARCHAR2(3)` or `NUMBER(3)` subtype, a column's `%TYPE` | Not checked, as Oracle documents: any value arrives, and fails only where the routine stores it, as the routine's error. A `VARCHAR2(3)` subtype on a return value is not checked either; a `NUMBER(3)` one is | ✅ Validated |
| `PlsqlFailure` codes actually triggered: `ORA-00054`, `ORA-04063`, `ORA-06550` (also in dynamic SQL), `ORA-17004` | `PlsqlExecutionException` | ✅ Validated |
| Other `PlsqlFailure` codes and ranges, such as `ORA-00060`, `ORA-01013` and `ORA-03113` | `PlsqlExecutionException` | ⚠️ Validated by the rule, without triggering the error |
| Failure reading the dictionary or preparing the call | `PlsqlExecutionException`, even with a code that would belong to the routine | ✅ Validated |
| Error reading a cursor returned by the routine, such as a division by zero in the query | `PlsqlRoutineRaisedException`, with the native code. When reading, the same `PlsqlFailure` list applies | ✅ Validated |
| Custom translator (`PlsqlExceptionTranslator`) | Decides every exception, and receives the `PlsqlFailure` | ✅ Validated |
| Failure obtaining the connection | Goes through the same translator | ✅ Validated |
| Package with an invalid body | Exception with `ORA-04063` as the cause | ✅ Validated |
| Value that does not convert (enum, number, decimal or `Integer` overflow) | `PlsqlMappingException` with the routine, the attribute or the column, and the value. The original cause is preserved | ✅ Validated |
| A `SQLException` the driver reports while reading a nested object's attributes or a collection attribute's elements | `PlsqlMappingException` naming the attribute and its type, with the driver's message; the `SQLException` is the cause, with its error code. Before [#628](https://github.com/rponte/penitent/issues/628)'s fix, only its message was kept. Validated with a driver made to fail there, through a JDK proxy | ✅ Validated |

## Converters

| Situation | Status |
|---|---|
| `@PlsqlConvert` on parameter, return value, `OUT`, `IN OUT`, attribute, cursor column and block | ✅ Validated |
| `PlsqlConverters` for the type across the whole interface, with the annotation winning | ✅ Validated |
| `List<J>` and `J[]`, per element, as parameter, return value and attribute | ✅ Validated |
| `NULL` and null elements go through the converter; a whole null collection does not | ✅ Validated |
| `ofNullable` keeps `null` without calling the function | ✅ Validated |
| Converter failure: `PlsqlMappingException` with the converter, the value and the point | ✅ Validated |
| Converter returning `null` for a primitive: `PlsqlMappingException` | ✅ Validated |
| Time zone validation and overload selection by `D` | ✅ Validated |
| Converter on an OBJECT, RECORD or collection of composites: rejected | ✅ Validated |
| Converter on the element of a cursor (`List<J>`): a cursor of that scalar, read from its only column | ✅ Validated |
| With `penitent-spring` | ✅ Validated |
| Enum by code (`PlsqlConverter.enumByCode`, `PlsqlEnumCodeConverter`): text or numeric code, per element, with `@PlsqlConvert`, and a code padded by `CHAR` | ✅ Validated |
| Enum by code: duplicate code, constant without a code, unknown code | ❌ Not supported, with a clear error |
| Several converters in one registry, one per Java type; `with` replacing the converter of the same type; a converter for a type Penitent carries, as `LocalDate`, replacing its built-in conversion everywhere | ✅ Validated |
| A converter applies to its exact type: one for an interface does not apply to a type that implements it, nor the other way around, and the refusal says so | ✅ Validated |
| `CharSequence` or `Number` declared for a scalar: a value Penitent carries goes, as before ([#206](https://github.com/rponte/penitent/issues/206)). `Object` is refused by its declaration ([#441](https://github.com/rponte/penitent/issues/441)) | ✅ Validated |
| A Java type Penitent does not carry, as a record, a class, `Year`, `StringBuilder` or an interface, without a converter: refused by its type, `null` included, before the call and by `validate`, for a parameter, an `IN OUT`, an `OUT`, a return value, an attribute, a field and an element, the routine not run; for a cursor's column as it opens, empty or not; the message names the converter to declare. Before #206, a value sent failed with the driver's `ORA-17004`, one read was refused after the routine ran, and an attribute or an element sent was written as its `toString()`, `TaxId[value=x]`, without a word | ❌ Not supported, with a clear error |
| A value Penitent does not carry in a `CharSequence` or a `Number`, as a `StringBuilder`: refused on the call, by the value, before the routine runs | ❌ Not supported, with a clear error |
| `Object` declared where Oracle has a value ([#441](https://github.com/rponte/penitent/issues/441)): a parameter, an `OUT`, an `IN OUT`, a return value, a record's or a JavaBean's property for an attribute, a field or a cursor's column, the element of a `List<Object>` for a collection of scalars or a one-column cursor, and a `@PlsqlBlock`'s parameter or `:result` without a declared type; a type variable, as `<T> T` or an interface's `T`, which compiles to `Object`. Refused by `validate` and before the call, a cursor's column as the cursor opens, naming the Oracle type and the Java types to declare; an OBJECT as a composite type, to declare as its record or JavaBean, instead of a class with no properties; a collection, whose parameter took a `List` and refused a `String`, as a `List<T>`. `Object` inside a JSON document, as `Map<String, Object>` and `List<Object>`, is unchanged | ❌ Not supported, with a clear error |
| Two converters for the same Java type in `PlsqlConverters.of`, to the same `D` or not; a `null` converter | ❌ Not supported, with a clear error |
| A converter whose `D` Penitent does not carry, refused when it is registered or its annotation is first used; one that returns another type than its `D` or its `J`, through a raw type, refused on the call. Before #206, the first failed with the driver's `ORA-17004` and the second was sent as it was | ❌ Not supported, with a clear error |
| A converter of `Object`, as `PlsqlConverter<TaxId, Object>` or `PlsqlConverter<Object, String>`, refused when it is registered or its annotation is first used ([#441](https://github.com/rponte/penitent/issues/441)): a `D` of `Object` took the value across as the driver takes and gives it, a `java.sql.Date` for a `DATE`; a `J` of `Object` left the interface saying nothing of the value. A converter of an interface of the application's takes any class that implements it, as a parameter declared with that interface | ❌ Not supported, with a clear error |
| One-way converter, or converter as a Spring bean | ❌ Not supported |

## Transactions and connections

| Situation | Status |
|---|---|
| A connection per call from the `DataSource`, given back after a call, a routine error, a mapping error, a cursor read and a validation | ✅ Validated |
| The library never commits, rolls back or changes auto-commit | ✅ Validated |
| Pool in auto-commit: each call commits on its own; a failed call undoes only its own work | ✅ Validated |
| Pool without auto-commit and nothing that commits: the call succeeds and its work is lost when the pool takes the connection back | ✅ Validated |
| On the application's connection: calls and plain JDBC share the transaction; `OUT` and cursors read uncommitted work; a failed call leaves the rest pending | ✅ Validated |
| `PlsqlPackages.using`: every call and `validate` on the given connection, routines and blocks; the connection is never closed, committed or rolled back | ✅ Validated |
| `PlsqlPackages.using`: shares the dictionary cache both ways, the settings and the translator; reads nothing to be created; one view per transaction in a loop reads the dictionary once in all | ✅ Validated |
| `PlsqlPackages.using`: a view of a view; a closed connection fails as a translated connection failure; `null` and a foreign object rejected | ✅ Validated |
| `PlsqlPackages.using`: an unreferenced view is collected while the interface lives on | ✅ Validated |
| `PlsqlPackages.using` on an interface of `SpringPlsqlPackages`: Spring's exceptions kept (`BadSqlGrammarException`, `UncategorizedSQLException`, `PessimisticLockingFailureException`), routine errors as `PlsqlRoutineRaisedException`; inside a Spring transaction, the view runs on its own connection, not the transaction's | ✅ Validated |
| A routine's own `COMMIT` or `ROLLBACK` ends the caller's transaction, with and without Spring; a `ROLLBACK` erases savepoints, and a failing Spring nested transaction then reports `ORA-01086` | ✅ Validated |
| An autonomous transaction commits only its own work; a cursor opened before the routine's `COMMIT` is read whole | ✅ Validated |
| With `penitent-spring`: routines and `JdbcTemplate` committed and rolled back together; a routine error caught inside the transaction undoes only that call | ✅ Validated |
| `PlsqlTransactions`: commit when the block returns; rollback on a `RuntimeException`, a checked exception, an `Error` or `setRollbackOnly`; the exception comes out as thrown; `runWithResult` returns the value | ✅ Validated |
| `PlsqlTransactions`: a failed commit (`ORA-02091`) is rolled back and translated, with the `TRANSACTION` phase; a connection that cannot be obtained is translated and the block does not run; rollback and close failures are suppressed into the block's failure | ✅ Validated |
| `PlsqlTransactions`: the connection goes back to the pool in every case, with auto-commit restored by the block itself, and left off when it was off | ✅ Validated |
| `PlsqlTransactions`: `tx.connection()` refuses `commit`, `rollback()`, `setAutoCommit`, `close` and `abort`, allows savepoints and `unwrap` | ✅ Validated |
| `PlsqlTransactions`: refuses a proxy of the same `DataSource` without `tx.using`, a view or the connection after the block or from another thread, and a nested block; a proxy of another `DataSource`, or of a wrapper of the same one, runs on its own, since the `DataSource` is compared by identity | ✅ Validated |
| `PlsqlTransactions`: a routine's own `COMMIT` commits the block's work so far | ✅ Validated |
| `PlsqlTransactions` with `penitent-spring`: a block inside a Spring transaction is refused before it takes a connection, and Spring's rollback still undoes the rest; a block outside any Spring transaction runs side by side with them | ✅ Validated |
| `PlsqlTransactions` with `penitent-spring`: a Spring transaction that begins inside a block is refused before it takes a connection, and the block rolls back; `@EnablePlsqlPackages` and the starter add the refusal once to each transaction manager in the context, the one Spring Boot creates included, also when both are present | ✅ Validated |
| `PlsqlTransactions` with the starter: a `@Transactional` method, through the proxy Spring Boot creates, is refused inside a block before it takes a connection, and a block inside one is refused before it takes its own | ✅ Validated |
| `PlsqlTransactions` with `penitent-spring`: an interface of `SpringPlsqlPackages` of the block's `DataSource` is refused without `tx.using`, and runs in the block's session through it; one of another `DataSource` runs on its own | ✅ Validated |
| `SpringPlsqlTransactions.of`: a failed commit and a connection that cannot be obtained arrive as Spring's `DataAccessException`; a translator in the settings is used as it is; what the block throws comes out as it was; every refusal of `PlsqlTransactions` holds, also given Spring's `TransactionAwareDataSourceProxy` | ✅ Validated |
| The starter's `PlsqlTransactions` bean: on the `DataSource` (the primary one, with several) and the `PlsqlSettings` of the interfaces, customizers and a settings bean of the application included; one of the application replaces it; none with several `DataSource`s and no primary, nor from `@EnablePlsqlPackages` alone; the refusals hold, with a `DataSource` a library wraps too | ✅ Validated |
| An object type changed under a pool of HikariCP: the connection that bound it keeps the old type in the driver (`ORA-17049`), which HikariCP keeps by itself; `softEvictConnections()`, or an `SQLExceptionOverride` returning `MUST_EVICT` for 17049 and 3101, gives a connection that reads the new type; on 23ai, 21c and 19c | ✅ Validated |
| A routine changed after the proxy described it, as a deploy does: a parameter added, renamed when binding by name, a function turned into a procedure, or the routine removed: the call that fails says the routine changed since the proxy described it, with what no longer fits, and the calls after it are refused before they run; a `PLS-00306` raised inside the routine, when nothing changed, stays as Oracle says it; on 23ai, 21c and 19c; with `penitent-spring`, a `PlsqlMappingException`, not the `BadSqlGrammarException` of `ORA-06550` | ✅ Validated |
| An object type changed after the proxy described it: the call says the type changed, with the attributes the Java type lacks, or, on 21c, whose `ORA-00600` closes the connection, the next call does; `ORA-17049` keeps its code and says to renew the connections; on 23ai, 21c and 19c | ✅ Validated |
| A package body with state recompiled: `ORA-04068` once on the connection, as a `PlsqlExecutionException` with `getCode()` 4068, and the new body on the next call; on 23ai, 21c and 19c | ✅ Validated |
| `SESSION_EXIT_ON_PACKAGE_STATE_ERROR` set with HikariCP's `connectionInitSql`: the session ends, the transaction's earlier work undone, and a new connection, on a new session, with the new body. On 26ai the call fails with `ORA-00028` instead of `ORA-04068`; on 23ai (23.9) it fails with `ORA-04068`, and closing the connection throws the driver's lost connection, `ORA-03113` or `ORA-17410`, as HikariCP evicts it. On the Autonomous Database, 19c and 26ai, the statement fails with `ORA-01031: insufficient privileges`, and with it the pool, whose every new connection runs it | ⚠️ Validated: on 26ai and 23ai (23.9), and refused on the Autonomous Database |

## Interface behavior

| Situation | Status |
|---|---|
| Concurrent calls on the same proxy (40 calls on 4 threads) | ✅ Validated |
| Single-connection pool: the dictionary is read on the call's connection | ✅ Validated |
| With `penitent-spring`: same session and same rollback as the current transaction | ✅ Validated |
| With `penitent-spring`: `PessimisticLockingFailureException`, `BadSqlGrammarException` and `UncategorizedSQLException` for what is not a routine error | ✅ Validated |
| With `penitent-spring`: routine error as `PlsqlRoutineRaisedException`, with rollback, including duplicate key | ✅ Validated |
| `default` method in a `public` interface | ✅ Validated |
| `default` method in a non-public interface, on the classpath | ✅ Validated |
| Exception thrown by a `default` method: comes out as it is, without a wrapper | ✅ Validated |
| `equals`, by proxy identity | ✅ Validated |
| With `@EnablePlsqlPackages`: interfaces found by annotation and by `@PlsqlBlock`, in subpackages; others ignored; nested only with `considerNested` | ✅ Validated |
| With `@EnablePlsqlPackages`: one proxy per interface, injected by type; transaction; `DataSource` by name; mapping error at startup | ✅ Validated |
| `PlsqlSettings`: default `bind` for interfaces that declare none, and the declared one wins in both directions | ✅ Validated |
| `PlsqlSettings`: converters for every interface, `@PlsqlConvert` over them, and `PlsqlConverters.with` to add | ✅ Validated |
| `PlsqlSettings`: exception translator, with and without `penitent-spring`; a `PlsqlSettings` bean applies to registered interfaces | ✅ Validated |
| `PlsqlPackages.validate`: every mismatch in one exception, nested composites and collection elements, cursor not in a `List`, block placeholders, database failure translated | ✅ Validated |
| `PlsqlPackages.validate` finds without calling the same mismatches that the calls find | ✅ Validated |
| After `validate`, calls read nothing from the dictionary | ✅ Validated |
| Dictionary queries on the first call: 2 for a scalar, 3 for an OBJECT, 5 for a collection of OBJECT, 6 for nested composites; none after | ✅ Validated |
| Each type a proxy uses described once, whole, and read by the validation, the collections and the bindings alike | ✅ Validated |
| What a method maps checked all the way down on its first call, whatever the values, as `validate` checks it: a nested type or a collection's element that its class does not fit, read or sent while `null`, refused then; a block's `resultType` and `@PlsqlType` too | ✅ Validated |
| The types a type refers to read ahead, a level at a time, each kind in a query per owner and package; a type read ahead that is not there, or a failure reading ahead, raises nothing until the type is asked for | ✅ Validated |
| Validating an interface: a few dictionary queries, whatever its number of methods, plus its composite types: 4 for 38 methods | ✅ Validated |
| A package interface's signatures read in one query, on the first call of any method; each method described and checked on its own first call, so one that does not fit fails only when called | ✅ Validated |
| Signatures of more than 1000 routines read in chunks of 1000, an `IN` list's limit | ✅ Validated |
| Routine names resolved by Oracle itself, `DBMS_UTILITY.NAME_RESOLVE`, every name of an interface in one round trip: an object of the schema over a public synonym of its name, a private synonym over a public one, no public one with a schema declared, synonyms of synonyms, a package with errors; a missing name and a routine this user sees but may not execute fail as not existing, without the interface's other routines, and a synonym that leads to nothing a call can use is refused saying where it leads ([#75](https://github.com/rponte/penitent/issues/75)); on Oracle 12.2, whose `NAME_RESOLVE` fails with `ORA-01031` for one seen through `DEBUG`, where 18c and later fail with `ORA-06564`, the same ([#341](https://github.com/rponte/penitent/issues/341)) | ✅ Validated |
| Validating an `@PlsqlSchema` interface of 30 standalone routines, 10 of them through synonyms, two owners: 3 dictionary queries | ✅ Validated |
| First calls of many methods at once, on a new proxy: each right, the signatures read at most once per thread | ✅ Validated |
| A spec changed after the signatures were read: a method's first call fails without running, saying it changed, and the next call works | ✅ Validated |
| A proxy resolves its package and the current schema once; a name not found is resolved again, so a package or synonym deployed later is found | ✅ Validated |
| With `@EnablePlsqlPackages(validateOnStartup = true)`: a mismatch stops the context and names every interface; off by default | ✅ Validated |
| Starter: interfaces of the application's packages, nested ones skipped; nothing without a `DataSource`; backs off with two and no primary | ✅ Validated |
| Starter: an `@EnablePlsqlPackages` wins and the starter does not scan | ✅ Validated |
| Starter: `penitent.bind`, `DEFAULT` refused at startup; `PlsqlSettingsCustomizer` in `@Order` | ✅ Validated |
| Starter: a `PlsqlSettings` bean of the application wins, with a warning naming `penitent.bind` and each `penitent.features.*` set | ✅ Validated |
| Starter: `penitent.features.*`, in kebab-case, as the constant's name, or as an environment variable, `PENITENT_FEATURES_FOLLOW_SYNONYMS_ON_ERROR`; unset, each feature's default; customizers apply on top; a name that is no feature, or a value that is not a boolean, stops the context ([#394](https://github.com/rponte/penitent/issues/394)) | ✅ Validated |
| Starter: `penitent.validation.enabled` off by default, and covering the interfaces of an `@EnablePlsqlPackages` | ✅ Validated |
| An interface created by hand as a bean, with `SpringPlsqlPackages.create` ([#231](https://github.com/rponte/penitent/issues/231)): validated at startup by `penitent.validation.enabled`, wrapped by Spring's AOP or not, and an interface also scanned validated once; a lazy bean not yet created, and a prototype, left out; not by `@EnablePlsqlPackages(validateOnStartup = true)`, which validates the interfaces it found; validated in its bean method with `PlsqlPackages.validate`, which stops the context on a mismatch | ✅ Validated |
| Spring's method validation on an interface: constraints on parameters refused before the call takes a connection, `@Valid` into a record's fields, and on the return value after the call, as `ConstraintViolationException` | ✅ Validated |
| Resilience4j on Spring Boot, on an interface's methods: `@Retry` calls again up to the attempts configured; `@CircuitBreaker` opens after the failures configured and refuses without calling | ✅ Validated |
| `@Transactional` on an interface's methods: alone, a transaction of its own, committed on return; inside another, part of it; `REQUIRES_NEW` commits on its own; inside a `PlsqlTransactions` block, refused | ✅ Validated |
| An interface Spring wraps (`@Transactional`, `@Validated`, the application's advice, one or more layers): `validateOnStartup` and `PlsqlPackages.validate` reach it; a view of `tx.using` or `PlsqlPackages.using` keeps every layer, runs on its connection and stops with the block; inside a block, a `@Transactional` method of the view is refused | ✅ Validated |

## Mocking PL/SQL in tests

With `penitent-test`, measured on Oracle 23ai, 21c and 19c, and on Oracle's Autonomous Database Free, 19c and 26ai,
whose `ADMIN` enables editions and grants what `penitent-mock-admin.sql` asks for, as [Testing](testing.md#mocking-a-routine)
shows. A `BOOLEAN`
argument goes into SQL only from 23ai on, so a call records it as `'true'` or `'false'`, and `verify` compares it as
that text, on every version.

| Situation | Status |
|---|---|
| A stub of a function returns its value, `null` included; of a date argument, matches it by value | ✅ Validated |
| A stub with a date before Christ, from a `LocalDate` and a `LocalDateTime`, returned and matched by value, the year 0 (1 BC) and Oracle's first day included: the same day the core sends. Before #142's fix, the literal was a year later, the year 0 did not compile, and a `TIMESTAMP` lost its era. A stub's date beyond Oracle's range is rejected with `PlsqlMappingException` | ✅ Validated |
| A stub's number at `NUMBER`'s edges, returned and matched; beyond its range, returned or matched, rejected with the core's `PlsqlMappingException` | ✅ Validated |
| Oracle's `JSON` type, on 23ai and 21c, with drivers 19, 21 and 23: a stub returns a document, a `Map`, `null` and a document above 32 KB, and PL/SQL calling it gets it; matches by document equality, `JSON_EQUAL`, ignoring an object's member order, spacing and `1` against `1.0`, but not an array's order; matches a `Map`, a scalar at the top, and SQL `NULL` apart from the JSON `null`; sets a `JSON` `OUT` and `IN OUT`, with driver 19 too; `verify` counts by document equality, a scalar at the top included, and tells SQL `NULL` from the JSON `null`. A stub's text that is not JSON, or with a key twice, or empty, is refused with the core's message | ✅ Validated |
| A `PlsqlJson` in Oracle's `JSON`, on 26ai, 23ai and 21c ([#325](https://github.com/rponte/penitent/issues/325)): a stub returns one and `null`, and PL/SQL calling it gets it; sets it as an `OUT` and an `IN OUT`; matches and `verify` counts it by document, a scalar at the top included, SQL `NULL` apart from the JSON `null` | ✅ Validated |
| A `PlsqlJson` in a `VARCHAR2` or a `CLOB`, JSON kept as text, on every database ([#325](https://github.com/rponte/penitent/issues/325)), and a value whose converter's database type is `PlsqlJson`, as an `IN` and an `IN OUT`: a stub returns one as its text, and sets it as an `IN OUT`; matches and `verify` counts it by document, as `PlsqlJson.equals` compares, ignoring an object's member order, spacing and `1` against `1.0`, but not an array's order, where a `String` matches by text; `isNull()` is SQL `NULL`; a text that came in and is not JSON matches no `PlsqlJson`, in a stub and in `verify`, rather than failing | ✅ Validated |
| A `PlsqlJson` in an `NVARCHAR2` or an `NCLOB` in `verify`, whose calls are recorded as the hexadecimal of their bytes ([#325](https://github.com/rponte/penitent/issues/325)); a stub matches it by document | ❌ Refused with a clear error, pointing to `any()` |
| A stub's `NVARCHAR2`, `NCHAR` and `NCLOB` arguments ([#215](https://github.com/rponte/penitent/issues/215)): verified by their value, CJK and emoji included, above 32 KB and `null`; a failed verification shows the text | ✅ Validated |
| National text inside a stub's composite ([#397](https://github.com/rponte/penitent/issues/397)): an `NVARCHAR2`, `NCHAR` or `NCLOB` attribute of an object type, field of a RECORD or `%ROWTYPE`, and element of a nested table or an `INDEX BY`, with CJK and an emoji, matched, returned and verified by value, written as a national literal, which keeps them in a database whose character set is not Unicode; measured on Oracle 12.2 in WE8DEC, with drivers 19, 21 and 23. A plain literal turned them into `¿` | ✅ Validated |
| Stubs at the size PL/SQL holds ([#215](https://github.com/rponte/penitent/issues/215)): a text of 32,767 bytes returned, set as an `OUT` and an `IN OUT`, matched and verified; 32,767 bytes sent to an `IN OUT`; an `NVARCHAR2` of 16,383 three-byte characters returned, matched and verified | ✅ Validated |
| A stub's text or bytes beyond the 32,767 bytes PL/SQL holds ([#605](https://github.com/rponte/penitent/issues/605)): a `VARCHAR2` or an `NVARCHAR2` returned, set as an `OUT` or matched, and a `RAW` set as an `OUT`, refused as a call refuses them, naming the parameter or the return value, the bytes counted in the database's or the national character set, and the LOB to declare. Before #605's fix, the text was taken, and the call failed with an `ORA-06502` reported as the routine's own error, measured on 26ai; the bytes were refused only as a literal too long to write | ✅ Validated |
| An `IN OUT`, a `VARCHAR2`, a `CLOB` above 32 KB and a `JSON`: a stub sets it with `out(value)` whatever came in, or with `inOut(cameIn, goesOut)` when `cameIn` came in, `null` for SQL `NULL`, `JSON` by document equality; a `PlsqlOut` given as it is matches by its value and sets nothing, `isNull()`, a plain `null` and `new PlsqlOut<>()` matching SQL `NULL`; `inOut(cameIn, null)` setting SQL `NULL`; `verify` counts by the value that came in, recorded at the call, not by what the `PlsqlOut` holds afterwards; beside an `IN` and a pure `OUT` | ✅ Validated |
| `inOut` or `out(value)` in `verify`, which matches what came in; `inOut` on an `IN` parameter; a `PlsqlOut` with a value or `inOut` on a pure `OUT`, which nothing comes in through. Before #150, `out(value)` in `verify` also counted as `any()`. Before #150, a value given for an `IN OUT` or a pure `OUT` counted as `any()`, so such a stub or `verify` matched any call | ❌ Refused with a clear error, naming the parameter and what fits it |
| A failed `verify`, by any count, `never()` included: the message lists the routine's calls in the test, in order by `CALLED_AT` then `ROWID`, the first 10 and how many more, each value as the expected side shows it: text, a number, `null`, a `BOOLEAN`, a date as the ISO text recorded, a `JSON` document as text apart from SQL `NULL`, the value an `IN OUT` came in with, a pure `OUT` as `(OUT)`, an object type as `(not recorded)`; a value beyond 100 characters cut with its length; a routine not called at all says so. No two calls shared a `CALLED_AT` when measured, 20,000 from a PL/SQL loop ([#148](https://github.com/rponte/penitent/issues/148)) | ✅ Validated |
| An `IN OUT` of an object type, a collection or a record: set with `out(value)`, matched with `any()` only, as an `IN` one | ✅ Validated |
| A mock made from the application's instance, `mocks.mock(bean)`: Penitent's proxy, a bean Spring wrapped with advice of its own, and a view from `PlsqlPackages.using`; or from the class of such a proxy, `mocks.mock(bean.getClass())`; a stub made through it answers the instance ([#252](https://github.com/rponte/penitent/issues/252)). Before #252, the class of a proxy was refused as `must be an interface` | ✅ Validated |
| A mock binds and converts as the application's proxy: with the bind and the converters of the `PlsqlSettings` it was created with, besides what the interface declares; through `mocks.mock(instance)`, a view and a proxy Spring wrapped included; through `mocks.mock(Class, settings)`; and through `mocks.mock(Class)` with `@EnablePlsqlMocks`, from the context's bean of the interface, a scanned one included, or else its `PlsqlSettings` bean, a `@Lazy` bean not created for it and a bean that is not Penitent's passed over; a stub's argument, return value and `OUT` value, `doReturn` and `verify`; the interface's bind and converter winning over the settings' ([#395](https://github.com/rponte/penitent/issues/395)). Before #395, a mock always took the defaults: a call bound by name matched no stub, or the stub of another call, and a converter of the settings was missing | ✅ Validated |
| `mocks.mock(Class)` with `@EnablePlsqlMocks` and two beans of the interface created with different settings, a feature included, one of them `@Primary` or not, or with two `PlsqlConverters` objects made apart that convert alike; `mocks.mock(Class, null)` ([#395](https://github.com/rponte/penitent/issues/395)) | ❌ Refused with a clear error, saying to mock the bean the test stubs or to give its settings |
| `mocks.mock` given a mock, an object that is not Penitent's, a class that is neither an interface nor a proxy of one, or a proxy of more than one interface of Penitent ([#252](https://github.com/rponte/penitent/issues/252)) | ❌ Refused with a clear error, saying what to pass |
| `PlsqlMocks.prepare`, and `penitent-mock-admin.sql`, on a schema whose private synonyms point to its packages or standalone functions, a package body using such a synonym included: synonyms editioned with every type, nothing left `INVALID`, the synonym answering, and a stub answering through it; applied again, nothing changes; a type using a synonym, with no synonym for a package, leaves synonyms without editions ([#247](https://github.com/rponte/penitent/issues/247)). Before #247, it failed with `ORA-38819` | ✅ Validated |
| `PlsqlMocks.prepare` on a schema whose packages a public synonym, an object type's body or another schema's package without editions depends on, or whose synonym for a package sits beside a type using a synonym: stopped with `ORA-20998` before changing the type, naming each object and what to do, nothing left `INVALID`; never `FORCE`, which leaves such an object `INVALID` for good, as measured on 23ai ([#247](https://github.com/rponte/penitent/issues/247)) | ❌ Refused with a clear error, naming each object and what to do |
| A stub raises an application error or a predefined exception, which arrives as `PlsqlRoutineRaisedException` | ✅ Validated |
| A stub of a procedure sets its `OUT` value; matchers `eq`, `any` and `isNull`, the last stub that matches winning; a call mixing matchers and values refused | ✅ Validated |
| `anyInt()`, `anyLong()`, `anyShort()`, `anyByte()`, `anyDouble()`, `anyFloat()` and `anyBoolean()` for parameters of primitive types, in a stub of a function and of a procedure, and in `verify` | ✅ Validated |
| A `BOOLEAN` argument, on 23ai, 21c and 19c: a stub matching it by value and with `anyBoolean()`, and `verify` counting its calls by value | ✅ Validated |
| `thenRaise` and `doRaise` of each of the 23 predefined exceptions of `STANDARD`, with its Oracle code, five of them as `PlsqlExecutionException`; of an exception declared in the spec of the mocked package and of another, caught by name; uncaught, as `ORA-06510`; a declared exception that does not exist, reported naming it | ✅ Validated |
| A stub whose body does not compile, refused, as one raising an exception the package does not declare, the test's first or after another, or replacing another: the package left as before it, the earlier stubs, the one it replaced and the real routines answering; a session that used the package fails its next call once with `ORA-04068`, as after any later stub. Before #330, every call of the package failed with `ORA-04063` until the next stub ([#330](https://github.com/rponte/penitent/issues/330)) | ✅ Validated |
| A stub of a standalone function and of a standalone procedure, from an interface with `@PlsqlSchema`: values, matchers, `OUT` values, errors and `verify`; PL/SQL calling them gets the stub, other sessions the real routine; gone with the edition; a script replacing one; a stub and a script on the same routine, one of another schema and a wrapped one, refused | ✅ Validated |
| `doNothing()`, `doThrow()`, `doRaise()` and `doReturn()`: a procedure setting its `OUT` values or raising, compiled once; a function returning, the last stub that matches winning; `verify` after them; `doNothing()` on a function, `doReturn()` on a procedure, a `doXxx().when(mock)` with no call after it, and something that is not a mock, refused | ✅ Validated |
| A routine taking a collection of an object type or an object type: its stub compiles, `any()` matches it in the stub and in `verify`, and the stub answers; a value or `isNull()` on such a parameter refused; a routine taking a `%ROWTYPE`: its stub compiles | ✅ Validated |
| A `%ROWTYPE` in the test's edition, through a subtype compiled there: as an argument, of a real routine and of a stubbed one; as a return value; a collection of them, in and back; in Spring's transaction; again in the next test's edition, with nothing left after it; of a table of another schema, without editions, with nothing created in it; a package per table, numbered, created once, also for a block that writes the name in lowercase; with drivers 23, 21 and 19 | ✅ Validated |
| A stub returns an object type, with a `DATE` from a `LocalDate` or a `LocalDateTime` and a `TIMESTAMP` with its fraction, a collection of object types, of text and a `VARRAY` of numbers, an object type holding an object type and collections, empty collections and `null` attributes and elements; PL/SQL calling the routine gets it; a procedure's stub sets an `OUT` of an object type; a Java type that does not fit, refused before compiling | ✅ Validated |
| Dropping the test's edition on a transient error, injected: `ORA-00060`, a deadlock, and `ORA-00604` over `ORA-04043`, tried again up to 3 times, each one logged; an error on every attempt fails `end()`, saying so, and the next `begin()` drops the edition left; any other error fails at once. Oracle 19c on the Autonomous Database showed both errors now and then in the CI, and 400 drops did not provoke them on purpose ([#91](https://github.com/rponte/penitent/issues/91)) | ✅ Validated |
| Dropping the test's edition when the drop answers `ORA-38802` though it removed the edition, as 21c XE does now and then, with no other session dropping it, which the database's log of the editions' DDL showed ([#480](https://github.com/rponte/penitent/issues/480)): injected after a real drop, the test ends, logged as `Dropped despite`. An edition gone before the drop, dropped by another session, or still there after the error, fails `end()` as before | ✅ Validated |
| A stub matching an argument by value, and `verify` counting the calls by value, for a `VARCHAR2` of 5,000 characters, a `CLOB` of 40,000 with quotes and accents, a `BLOB`, a `RAW`, a `TIMESTAMP WITH TIME ZONE`, a `WITH LOCAL TIME ZONE` from an `Instant`, both `INTERVAL`s, a `BINARY_DOUBLE`, and, through the parameter's mapping, an enum, a `UUID`, a boolean by the literals of `@PlsqlBoolean`, a `java.util.Date` with its time and a converter; on 23ai, 21c and 19c | ✅ Validated |
| `verify` of a `DATE`, a `TIMESTAMP`, both `TIMESTAMP`s with a time zone, both `INTERVAL`s and a `BINARY_DOUBLE`, with the calls of routines of other types in the same test, `isNull()` included; and of a `DATE` with a plan forced to convert before it keeps the routine's calls, through a SQL patch and the table's statistics, on 26ai and 12.2 ([#472](https://github.com/rponte/penitent/issues/472)). Before #472, such a plan converted another routine's argument, and `verify` failed with `ORA-01840` or `ORA-01858`: Oracle promises no order for a query's conditions, and its optimizer orders them by the table's statistics, which the Autonomous Database gathers by itself. Each conversion now runs inside a `CASE` on the routine and the edition, whose short-circuit evaluation Oracle documents | ✅ Validated |
| A stub's value through the application's mapping, returned and as an `OUT`: an enum by its name, a `UUID` as text, a `Boolean` by the literals of `@PlsqlBoolean` on a `VARCHAR2` and as `1` or `0` on a `NUMBER`, a `java.util.Date` and a `java.sql.Timestamp` with their time, an `Optional`, its value or `NULL`, `NaN` and the infinities of a `BINARY_DOUBLE` and a `BINARY_FLOAT`, and a converter on the method and on the parameter; PL/SQL calling the routines gets them; on 23ai, 21c and 19c | ✅ Validated |
| A stub returns, and sets as an `OUT`, a `TIMESTAMP WITH TIME ZONE` with an offset and with a region, a `WITH LOCAL TIME ZONE` from an `Instant`, both `INTERVAL`s, negative and with a fraction, a `RAW` and a `BLOB` from bytes, and a `CLOB` above 32 KB from a `String` and a `java.sql.Clob`, with quotes and accents, which PL/SQL reads whole; bytes above 16 KB refused, naming the limit ([#93](https://github.com/rponte/penitent/issues/93)); on 23ai, 21c and 19c | ✅ Validated |
| A stub of a function returns a `BOOLEAN`, `true`, `false` and `null`, which PL/SQL calling it also gets, and a `TIMESTAMP` and a `DATE` from a `LocalDateTime`, with the fraction and the time, and `null`; on 23ai, 21c and 19c. A `null` `BOOLEAN` read with driver 23 from a database before 23ai comes back as `true` or `false`, the driver's defect in [Database versions](#database-versions) | ✅ Validated |
| A stub returns a `RECORD` of a package, in its order whatever the order of the Java fields, a `RECORD` holding a `RECORD`, a nested table of them, a `%ROWTYPE`, also of a table whose column needs quotes, of tables whose names need quotes (mixed case, and a space), which also bind as arguments in the test's edition, of a view, and of two tables in one test, and an `INDEX BY` of text, of numbers and of records, each with its empty case where it has one; sets a `RECORD` and a `%ROWTYPE` as an `OUT`, also bound by name, with the Java arguments in another order or a parameter with a `DEFAULT` left out; PL/SQL calling the routines gets them; an `INDEX BY VARCHAR2` refused by the core, as a call would be; on Oracle 23ai, 21c and 19c | ✅ Validated |
| A stub of a `RECORD` holding an `INDEX BY` | ❌ Not supported, with the core's clear error: a call refuses it too, since the driver would write the `INDEX BY` from index 0 |
| One routine stubbed in one test through two interfaces that bind it differently, by position and by name or in another order | ❌ Not supported, with a clear error; the stubs made before it still answer ([#87](https://github.com/rponte/penitent/issues/87)) |
| A stub returns, and sets as an `OUT`, an object type and a package RECORD holding a collection of collections, an inner one empty and one `NULL`, and one whose innermost elements are object types; a collection of collections of package RECORDs and of `%ROWTYPE`s, returned and held by a RECORD; and matches each by value, each inner one in order, and `verify` counts it ([#612](https://github.com/rponte/penitent/issues/612)) | ✅ Validated |
| A stub returns a `%ROWTYPE` of a table with a virtual column and an invisible one, which it leaves out, and of a table with an object type and a `VARRAY` as columns, on 23ai, 21c and 19c | ✅ Validated |
| A stub returns an object type with `TIMESTAMP WITH TIME ZONE` and `WITH LOCAL TIME ZONE` attributes, and one with `RAW`, `BLOB` and `CLOB` attributes, the `CLOB` above 32 KB; collections of `TIMESTAMP WITH TIME ZONE` and of `RAW` elements; a nested table, a `VARRAY` and a table of object types declared in a package spec; a collection of collections, an inner one empty; on 23ai, 21c and 19c | ✅ Validated |
| A stub returns an object type with a `BOOLEAN` attribute, `TRUE` and `NULL`, on 23ai, the only version whose SQL types take one | ✅ Validated |
| A stub returns a package RECORD with a `BOOLEAN` field, `true`, `false` and `null`, written as `TRUE`, `FALSE` and `NULL` from the field's type in `ALL_PLSQL_TYPE_ATTRS` ([#557](https://github.com/rponte/penitent/issues/557)). Before, the field was written as `1` or `0`, and the mocked body failed to compile with `PLS-00306` | ✅ Validated |
| A stub returns a package `TABLE OF BOOLEAN`, `true`, `null` and `false`, with drivers 19, 21 and 23: its elements written as `TRUE`, `NULL` and `FALSE` from the element's type in `ALL_PLSQL_COLL_TYPES`, and not refused with drivers before 23, since a stub's value is written as PL/SQL, not sent ([#558](https://github.com/rponte/penitent/issues/558)). Before, the elements were written as `1` and `0` and the mocked body failed to compile with driver 23, and drivers 19 and 21 refused the stub with the message of [#224](https://github.com/rponte/penitent/issues/224) | ✅ Validated |
| A stub returns a package RECORD with a `TABLE OF BOOLEAN` field, `true`, `null` and `false`, with drivers 19, 21 and 23: not refused with drivers before 23, as a stub's `TABLE OF BOOLEAN` is not ([#615](https://github.com/rponte/penitent/issues/615)). Before, drivers 19 and 21 refused the stub with the message of [#224](https://github.com/rponte/penitent/issues/224); such a RECORD sent to a routine is still refused with them | ✅ Validated |
| A stub returns a `%ROWTYPE`, an OBJECT, a collection of it, a package RECORD and a package collection of a `%ROWTYPE` whose names' quotes hold a dot, and a RECORD of a package with such a name; `any()` matches and `verify` counts such an OBJECT as an argument; on drivers 23, 21 and 19, which give such a name without its quotes, as `SHOP.Dot.T`, so the mocks read it in the dictionary | ✅ Validated |
| A stub of a type the driver names as it names another, such as an OBJECT `"Twin.Box_T"` next to a package `"Twin"` declaring `"Box_T"`, both `SHOP.Twin.Box_T` | ❌ Not supported, with a clear error |
| A script in the test's edition, from the classpath, `file:`, a `Path`, an `InputStream` or text: a view and a package body replaced, seen only in the edition and gone with it; nothing of the test's transaction committed; a table, DML, `DROP`, `ALTER`, another schema and a type the schema does not edition refused before any statement runs; compilation errors reported; a package with stubs and a script refused, in either order | ✅ Validated |
| A script that replaces a package spec with its body, seen only in the edition; a spec alone with the same declarations, whose body compiles again in the edition; a private synonym pointed to another package, followed by Java and by PL/SQL in the edition, in a schema whose editions keep synonyms; on 23ai, 21c and 19c | ✅ Validated |
| A script that replaces a package spec alone, declaring what the body lacks | ❌ Not supported, with a clear error when applied, rather than `ORA-04063` at the first call |
| `@PlsqlMockScript` with the JUnit 5 extension, also without Spring, and with `@EnablePlsqlMocks` in a transactional test: the class's scripts in every test, then the method's, repeated in their order, before `@BeforeEach`; found on a superclass, on the class enclosing a `@Nested` one and as a meta-annotation; one with no script, and one with different `value` and `scripts`, refused; in Spring without `@EnablePlsqlMocks`, refused | ✅ Validated |
| Several stubs of the same routine: different arguments each answered; the same arguments twice, the later one wins; a second answer on the same stub replaces the first | ✅ Validated |
| A call no stub matches fails with `ORA-20999`, naming the routine and showing the arguments | ✅ Validated |
| The message of a call no stub matches, from Java and from PL/SQL ([#320](https://github.com/rponte/penitent/issues/320)): the arguments as JSON, an object type by its attributes, `NULL` and `NULL` attributes apart, a JSON argument as its document, SQL `NULL` and JSON `null` both `null` (21c on), national text as text; the stubs the last first, `any()`, `isNull()` and `eqIgnoringFields` by name; a long argument cut with its length and many stubs counted, within 2,048 bytes | ✅ Validated, on 23ai, 21c and 19c |
| A stub of overloads with the same parameter names, that differ only in their types, as `CLOB` and `BLOB`, `NUMBER`, `VARCHAR2` and `DATE`, a package's `TABLE` and a SQL `VARRAY`, a `SUBTYPE` or a `%TYPE` against another type; with the body declaring them in another order than the spec: each version stubbed, counted and verified apart, the others real ([#288](https://github.com/rponte/penitent/issues/288)) | ✅ Validated |
| The rest of the package stays real: other routines, private ones, other overloads; a real routine calling the stubbed one, in the same package or another, gets the mock; outside the test's edition, the routine is real | ✅ Validated |
| `verify` counts the calls of a stubbed routine, from Java and from PL/SQL, with `times` and `never`; refused for a routine with no stub | ✅ Validated |
| An `IN` of an object type, a record of a package, a `%ROWTYPE` and a nested table or a `VARRAY` of the schema or of a package matched by value, with `eq`, `isNull()` and beside scalars, in a stub and in `verify`, from Java and from PL/SQL ([#259](https://github.com/rponte/penitent/issues/259)): every attribute, field and column, a virtual one included; nested objects and records, collections of objects, of records, of `%ROWTYPE` and of collections, in order; `NULL` at each level, an empty collection apart from a `NULL` one, a `NULL` element apart from a missing one, a gap of a nested table skipped; attributes and elements of every scalar type, `NUMBER` by value whatever its scale, `CHAR` whatever its padding, `DATE`, `TIMESTAMP` to its fraction, time zones by the instant, intervals, `BINARY_DOUBLE` and `BINARY_FLOAT` with `NaN` and the infinities, `RAW`, `CLOB` above 32 KB, `BLOB`, `NVARCHAR2` and `NCLOB` with emoji, `BOOLEAN` on 23ai; a failed `verify` showing each value by its attributes, national text as text; on 23ai, 21c and 19c | ✅ Validated |
| `eqIgnoringFields(value, fields...)` in a stub and in `verify` ([#322](https://github.com/rponte/penitent/issues/322)): an object type, a record of a package, a `%ROWTYPE` and a nested table of objects, from Java and from PL/SQL filling the moment of the call; a field at the top, renamed with `@PlsqlAttr`, nested with a dot and through a collection to each element; the rest compared, a collection's order and size included; beside another argument | ✅ Validated, on 23ai, 21c and 19c |
| A `BINARY_DOUBLE` beyond the range of a `NUMBER`, about `1E-130` to `1E+126`: `1E+200`, `1.7976931348623157E+308`, `1E-200`, `4.9E-324`, as a stub's value, an argument matched by value, and an attribute of a composite matched by `eq` and by `eqIgnoringFields`, in a stub and in `verify` ([#357](https://github.com/rponte/penitent/issues/357)). Before, a stub's value did not compile, `PLS-00569`, and a composite's attribute was written as a `NUMBER`, so that `1E+200` matched `1E+308` and `1E-200` matched `0`; on 23ai, 26ai, 21c and 12.2 | ✅ Validated |
| `eqIgnoringFields` with a field that does not exist, a path through a field that holds none, an argument of a scalar or a collection of scalars, or a `null` value | ❌ Refused with a clear error, naming the fields there are |
| `isNull()` or `eq(null)` for a record or a `%ROWTYPE`, which PL/SQL never has `NULL` ([#259](https://github.com/rponte/penitent/issues/259)) | ❌ Refused with a clear error, in a stub and in `verify` |
| By value, an `IN OUT` of a composite, an object type that is not `FINAL`, and a type with an attribute the mocks do not write, as an `XMLTYPE` or a `REF` ([#259](https://github.com/rponte/penitent/issues/259)) | ❌ Not supported so far, with a clear error pointing to `any()`; recorded as `(not recorded)` |
| An `INDEX BY PLS_INTEGER` with its keys ([#227](https://github.com/rponte/penitent/issues/227)): a stub returns it, and sets it as an `OUT`, from a `Map` at its sparse and negative keys or from a `List` from 1, of numbers and of package RECORDs, below 18c through the type's builder given the keys; a stub matches one sent by its keys and values, in their order, a `List` at keys from 1, and `verify` counts it; an `IN OUT` set, not matched by what came in, as a composite's. Before, a routine taking one could not be stubbed, even with `any()` | ✅ Validated |
| A routine taking a cursor, `IN` or `IN OUT`, stubbed through an interface, even with `any()` | ❌ Not supported, with the core's clear error, as a call cannot send one ([#358](https://github.com/rponte/penitent/issues/358)) |
| A stub of a routine that returns a cursor, weak or strong, or sets one as an `OUT`, leaving it `NULL`: `thenReturn(null)`, `any()` or an empty `PlsqlOut`, read as an empty list; an error raised instead; `verify` ([#421](https://github.com/rponte/penitent/issues/421)) | ✅ Validated |
| A stub that gives a cursor rows, with `thenReturn` or `out(...)`, a list empty or not ([#63](https://github.com/rponte/penitent/issues/63)) | ❌ Not supported so far, refused at the stub naming the routine and the parameter, the routine left as it was. Before, an internal error naming a JDK class ([#421](https://github.com/rponte/penitent/issues/421)) |
| A call on the mock itself that is neither stubbed nor verified fails, at the next call on a mock or at `end()`, which still drops the edition | ✅ Validated |
| A wrapped body refused; prerequisites missing reported all at once, naming the scripts; `prepare` twice harmless | ✅ Validated |
| An edition per test, dropped after it, also after a test that fails or a run that died; a second mocks on the same database refused | ✅ Validated |
| A stub made after the package was used fails the next call once with `ORA-04068`, and the one after sees it | ✅ Validated |
| That `ORA-04068`, for a package the mocks recompiled in the test, says by which stub or script and what to do, its code and the original kept, through Penitent, plain JDBC and a call from PL/SQL through another package; a package without state not affected; stubs made first never meeting it; any other `ORA-04068` as it was ([#57](https://github.com/rponte/penitent/issues/57)) | ✅ Validated, on 23ai, 21c and 19c |
| A pool with no connection to spare: a clear message | ✅ Validated |
| JUnit 5: `PlsqlMockExtension`, stubs in `@BeforeEach`, `PlsqlMocks` as a parameter of `@Test`, `@BeforeEach` and `@AfterEach`; refused in `@BeforeAll` | ✅ Validated |
| Spring: `PlsqlMocks` as a parameter with `@Autowired`; without it, not resolved | ✅ Validated |
| Spring: `@EnablePlsqlMocks` in a transactional test, rolled back as usual, the stub never committing it; without a transaction; several `DataSource`s; the context cached; Spring Boot's `DataSource` | ✅ Validated |
| The core and the JUnit 5 extension without Spring on the classpath | ✅ Validated |
| The log of the mocks, under `io.github.rponte.penitent.mock`: the edition, stubs, verifies and the subtype of each `%ROWTYPE` at `DEBUG`, the generated PL/SQL at `TRACE`, a leftover edition and a drop of the edition tried again at `WARN`, nothing at `INFO`; a record bound by its subtype's name, in the call log | ✅ Validated |

## Not measured

- Oracle's cloud itself, on a real Autonomous Database: whether its lockdown profile lets `ADMIN` run
  `penitent-mock-admin.sql` and a test user create, use and drop an edition, as the Autonomous Database Free does;
  `ADMIN`'s privileges in the dedicated service, which lacks some `CREATE ANY` and `BECOME` privileges; the release
  updates the cloud applies before they reach a container; and the workload services' limits, `_tp`, `_low` and
  `_high`, on the dictionary queries' cost ([#265](https://github.com/rponte/penitent/issues/265)).
- A database of a character set other than Unicode, such as `WE8MSWIN1252`, where a national text sent in the
  database's character set would lose what it cannot hold, from 19c on: there the tests run on `AL32UTF8`, where no
  loss shows, and Penitent sends national text as Oracle documents to avoid it
  ([#215](https://github.com/rponte/penitent/issues/215)). On Oracle 12.2, the whole suite runs in `WE8DEC` too
  ([#396](https://github.com/rponte/penitent/issues/396)).
- A national character set `UTF8`, which Oracle deprecates; and a national text through an anonymous block's bind,
  which declares no type and goes in the database's character set.
- Oracle 18c, between 12.2 and 19c, and Oracle 12.1 ([on demand](roadmap.md#on-demand)). Oracle 11.2 and older are
  refused ([#450](https://github.com/rponte/penitent/issues/450)).
- A stub of a standalone routine in a schema that does not edition its type, refused saying what to run: not run by a
  test, since editions cannot be undone in the test database; nor a standalone routine with `AUTHID`, `DETERMINISTIC`,
  `RESULT_CACHE`, `PIPELINED` or `PARALLEL_ENABLE`, which IslandSQL parsed in a one-off probe
  ([#67](https://github.com/rponte/penitent/issues/67)).
- `ENABLE EDITIONS FOR VIEW` with a materialized view reading one of the schema's views, which the admin script now
  refuses naming it, and with `FORCE` the materialized view left `INVALID`, measured once by hand, not by a test that
  runs ([#68](https://github.com/rponte/penitent/issues/68)); nor a materialized view with an evaluation edition,
  which Oracle lets depend on editioned objects.
- What a stub with a large value costs, measured once by hand, not by a test that runs: a collection of 1,000 object
  types compiled in under 1 s and one of 5,000 in about 3 s on 23ai Free; one of 20,000 did not compile, with
  `ORA-04036`, the instance's PGA limit, on 23ai Free and on 26ai, after about 23 s. The stub is then refused saying
  that it is too large and what to do, without the body, as a test of that message checks; where the limit lies
  depends on the instance, so no test reaches it ([#130](https://github.com/rponte/penitent/issues/130)).
- Resilience4j's `@Retry` on a `@Transactional` method, `@Bulkhead` and `@RateLimiter`
  ([#72](https://github.com/rponte/penitent/issues/72)).
- A Jakarta EE container's `DataSource` inside a JTA transaction, with `create` or with `PlsqlPackages.using`
  ([#73](https://github.com/rponte/penitent/issues/73)).
- Oracle types the library does not map yet, each with its own issue, grouped in
  [#74](https://github.com/rponte/penitent/issues/74): `XMLTYPE` ([#122](https://github.com/rponte/penitent/issues/122)), refused clearly until then
  ([#386](https://github.com/rponte/penitent/issues/386)),
  the `JSON` type of 21c and later ([#123](https://github.com/rponte/penitent/issues/123)), the object-relational `REF`,
  not `REF CURSOR`
  ([#125](https://github.com/rponte/penitent/issues/125)).
- Calling a routine through a database link ([#391](https://github.com/rponte/penitent/issues/391)), refused clearly
  until then ([#75](https://github.com/rponte/penitent/issues/75)).
- A `default` method of a non-public interface on the module path: the package must be open to the library, and
  otherwise the call is a `PlsqlMappingException` saying so ([#77](https://github.com/rponte/penitent/issues/77)).
- A collection column in a cursor, beyond the clear error ([#79](https://github.com/rponte/penitent/issues/79)).
- A `%ROWTYPE` whose table changed after the proxy described it, as a deploy does: the database closes the
  connection, with `ORA-03138`, or `No more data to read from socket` with driver 19, measured once, by hand, on 23ai
  and 19c, not by a test that runs. It cannot be told apart from a network failure, and is left to the pool
  ([#118](https://github.com/rponte/penitent/issues/118)). A changed routine or object type is Validated above.
- A routine whose parameters change order, described after the change, as after a restart: binding by position
  matches the new order, so a parameter with `DEFAULT` inserted in the middle, or two that swap places, take values
  meant for others, with no error; binding by name gives the right result. Measured on 23ai, 21c and 19c, and pinned
  by `PositionAfterChangeTest`. A limit of binding by position, not a gap in the tests: see
  [By position or by name](routines.md#by-position-or-by-name).
- `java.util.Date` and `java.sql.Timestamp` for a local time that the JVM's time zone skips: they hold an instant in
  that zone, so they cannot represent it. Declare `LocalDateTime` or `LocalDate`. A limit of those Java types, not a
  gap in the tests. A `java.sql.Date` goes by its date, so it holds such a day.
