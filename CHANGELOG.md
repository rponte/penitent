# Changelog

All notable changes to this project are listed here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project uses
[Semantic Versioning](https://semver.org/): while in `0.x`, a minor version may change the public API.

## [Unreleased]

### Upgrading from 0.38.0

1. A number beyond a `NUMBER(p,s)` that an attribute of an OBJECT, a field of a RECORD, a column of a `%ROWTYPE`, a
   collection's element or a block's `@PlsqlType` declares is refused before the call, and by a stub of
   `penitent-test` it matches ([#659](https://github.com/rponte/penitent/issues/659)): `1.555` into a
   `NUMBER(10,2)`, `123456789.5` too, and `12345` into a `NUMBER(5,-2)`. It reached the routine whole, to be rounded
   or refused where the routine stored it. Round it in Java as it is meant, with `setScale` and a `RoundingMode`.
   Trailing zeros, a parameter and a `FLOAT(b)` go as before.

### Added

- Measured on Oracle 19c on premises, 19.19 Enterprise Edition in AL32UTF8, through Penitent's own image,
  `ghcr.io/rponte/penitent-oracle:19.19.0.0-ee-al32utf8-slim-20261229b` (`docker/oracle-19c`): the whole suite and the
  mocks, with `ojdbc17`, in a job of the CI on every pull request and push to `main`, beside the 19c Autonomous
  Database, on GitHub's arm64 runner, as the image is for arm64 only
  ([#677](https://github.com/rponte/penitent/issues/677)). Its time zone file, version 32, still has Brazil's
  abolished daylight saving time, as 12.2's does.

- `penitent-test` stubs a routine of Oracle's packages called through its public synonym, as `DBMS_UTILITY.get_time` or
  `UTL_RAW.length` ([#658](https://github.com/rponte/penitent/issues/658)). The mocks compile in the test's
  edition a package of the schema of the mocks named as Oracle's, from its spec, whose routines call Oracle's, so a
  routine without a stub answers as the real one; and compile there again the schema's units that call the package
  without its owner, which PL/SQL then resolves to it. It goes with the edition. Measured on 26ai, 19c and 12.2: the
  copy compiles for 25 of 32 common packages, `DBMS_LOB`, `UTL_RAW`, `DBMS_SESSION`, `UTL_FILE` and `DBMS_LOCK`
  among them. Refused before anything is left compiled, saying why:
  - a spec declaring pipelined functions, as `DBMS_XPLAN`'s, `DBMS_STATS`'s and `DBMS_METADATA`'s
    ([#725](https://github.com/rponte/penitent/issues/725)), or variables, as `OWA_UTIL`'s, `DBMS_TYPES`'s and, on 21c only, `DBMS_RANDOM`'s
    ([#726](https://github.com/rponte/penitent/issues/726)), the functions or variables named;
  - a copy that does not compile, as `DBMS_SQL`'s, with Oracle's errors;
  - a unit of the schema the edition does not hold calling the package, as a trigger, the unit named
    ([#727](https://github.com/rponte/penitent/issues/727));
  - a spec that is wrapped, as `DBMS_AQ`'s;
  - the interface, or a unit of the schema, naming the package with its owner, `SYS`, the unit named;
  - a private synonym of the package's name in a schema that does not edition its synonyms.

  Through a private synonym of the schema, of the package's name or another, in a schema that editions its synonyms,
  the copy takes a name of the mocks' own, and the synonym is replaced in the test's edition, pointing to it: the
  units calling through it reach the copy without being compiled again, and the synonym points to Oracle's package
  again once the edition goes. It was refused as any other schema's package.

- `penitent-test` stubs a routine of another schema's package called through a synonym, public or private, as one of
  Oracle's packages ([#737](https://github.com/rponte/penitent/issues/737)): the copy lives in the schema of the mocks,
  in the test's edition, and nothing is created or changed in the other schema, which needs no editions. A name the
  package's spec gives without its owner, as a table whose column's `%TYPE` a parameter takes, is given its owner in
  the copy. It was refused as any other schema's package; named with its owner, by the interface or by a unit, it
  still is.

- `penitent-test` stubs a routine of another schema's package named with its owner, by the interface or by a unit, as
  `LEDGER.RATES_PKG` ([#742](https://github.com/rponte/penitent/issues/742)): the package's body is replaced in the
  test's edition, under its owner, and goes with the edition. The other schema is prepared once, by a DBA, with the new
  `penitent-mock-admin-other-schema.sql`, or by `PlsqlMocks.prepareOtherSchema(admin, schema, otherSchema)` on a
  disposable database: editions enabled in the other schema; the units of other schemas calling its packages compiled
  again, keeping their compiler settings, as their first call would otherwise fail once with `ORA-04068`; `EXECUTE`
  on `PENITENT_MOCK` granted to it, and `CREATE ANY PROCEDURE` to the schema of the mocks. Until then, the stub is
  refused, naming what is missing, the script and the method. `penitent-mock-admin.sql` does not change.

### Changed
- A stub of a package of Oracle's, or of another schema, is refused when a name its spec gives without its owner is
  another object in the copy, in the schema of the mocks, than in the package
  ([#737](https://github.com/rponte/penitent/issues/737)): a table of the schema of the mocks named as one the spec
  names, whose column's `%TYPE` a parameter takes, gave the copy another type than the package's, and a value passed
  through it converted. Both objects are named. It compares the copy's dependencies with the package's, synonyms
  followed, and refuses none of Oracle's packages whose copy compiles, measured on 26ai, 19c and 12.2.
- `ORA-00600 [kope2_readstr232]`, which some release updates raise for a value sent in an older shape of its object
  type, adds that a type of the routine probably changed since the proxy described it, as a deploy does, and that the
  next call says what changed ([#416](https://github.com/rponte/penitent/issues/416)). It keeps Oracle's code and
  message. Measured on 19c on premises (19.19), as on 12.2 and 21c: the error closes the connection, so the call
  could not read the dictionary again, and said nothing of the change. The 19c Autonomous Database, 23ai and 26ai
  answer `ORA-03101` instead, on a connection that stays open, and the call says what changed at once.
- A number beyond a declared `NUMBER(p,s)` is refused before the call, naming the point and its declaration
  ([#659](https://github.com/rponte/penitent/issues/659)), as a text longer than its attribute is (#431). Measured on
  26ai, `1.555` and `123456789.5` reached a composite's `NUMBER(10,2)` whole, and a block's `NUMBER(10,2)` variable
  rounded `1.555` to `1.56`, silently.
- On Oracle before 18c, `penitent-test` refuses a stub that returns an `INDEX BY` holding a LOB, or sets one as an
  `OUT`, as it is stubbed, before anything reaches the database
  ([#678](https://github.com/rponte/penitent/issues/678)). Oracle 12.2 frees the LOB the stub makes as it hands the
  `INDEX BY` back, so the call failed reading it, and now and then the database killed the session freeing it, with
  `ORA-00600 [kghufree_06]`. A `null` LOB goes, and 18c and later return it whole, as before.
- A number sent to a `BINARY_DOUBLE` or a `BINARY_FLOAT` that the type does not hold exactly, as a `BigDecimal`, is
  checked about 4 times faster ([#714](https://github.com/rponte/penitent/issues/714)): finding the shortest decimal of
  what the type holds took about 6 µs for a value of ordinary size, and now 1.5 µs. It went through the binary
  value's exact decimal, of up to 767 digits, for every candidate. What goes and what is refused is the same,
  compared on 8 million values.

### Fixed

- A `@PlsqlBlock`'s `java.sql.Clob` or `java.sql.Blob`, a parameter or `:result`, is bound, registered and read as a
  `CLOB` or a `BLOB`, past 32,767 bytes ([#135](https://github.com/rponte/penitent/issues/135)). A `Clob` `:result`
  above 32,767 characters failed with `ORA-06502`, registered as a `VARCHAR2`; a `Blob` `:result` failed with
  `PLS-00382`; and a `Clob` or a `Blob` parameter failed with `ORA-17004`, of any size. A `String` or a `byte[]`
  `:result` above 32,767 bytes declares `resultType = "CLOB"` or `"BLOB"`, as it can since 0.38.0.
- `penitent-test` tries dropping the test's edition again on `ORA-38805`, the edition in use, as on a deadlock
  ([#678](https://github.com/rponte/penitent/issues/678)). A session the database killed in a test held the edition
  for under half a second on Oracle 12.2, and every later test of the run failed with it. A connection the test left
  open still fails `end()`, after 3 attempts.
- The library's own PL/SQL names Oracle's packages with their owner, `SYS`: `DBMS_ASSERT`, `DBMS_UTILITY`,
  `DBMS_SQL` and `UTL_I18N` in the core, and `DBMS_LOB`, `UTL_RAW`, `UTL_I18N` and `DBMS_SESSION` in `penitent-test`
  ([#711](https://github.com/rponte/penitent/issues/711)). In a schema with a package of one of those names, PL/SQL
  reached that package instead, and every call failed to describe its routine, with `PLS-00302`; a stub, its
  recording and `verify` failed too.
- A stub of a package of another schema, `@PlsqlPackage(schema = ...)` or through a synonym, is refused before
  anything is compiled, saying to stub the routine of the schema of the mocks that calls it
  ([#705](https://github.com/rponte/penitent/issues/705)). When the schema of the mocks could read its body, with
  `CREATE ANY PROCEDURE` or a `DEBUG` grant, the stub was accepted and had no effect: the body, read without its
  owner, was compiled in the schema of the mocks, where it did not compile, and the code under test got the real
  routine. The real body was never changed.
- `penitent-test` compiles what it puts in the test's edition in place of a real unit with the real unit's PL/SQL
  compiler settings, as `PLSQL_CCFLAGS` and `NLS_LENGTH_SEMANTICS`, not the session's
  ([#744](https://github.com/rponte/penitent/issues/744)): a mocked body, a copy of another schema's package (its
  spec's), and the units compiled again there. A `CREATE OR REPLACE`, and an `ALTER ... COMPILE` without `REUSE
  SETTINGS`, took the session's, so a routine without a stub could answer otherwise than the real one: a `$IF` on a
  flag took the other branch, and a `VARCHAR2(n)` of `CHAR` semantics became `BYTE`, failing with `ORA-06502` on
  multibyte text. The session's own settings are set back after.

## [0.38.0]

Penitent reads and sends what it used to refuse or lose: an `INDEX BY PLS_INTEGER` or `INDEX BY VARCHAR2` of a scalar
with its keys, as a `Map`, a collection of collections as an attribute, a field or a column, a collection of `CLOB`,
`NCLOB` or `BLOB`, a `TIMESTAMP WITH LOCAL TIME ZONE` `IN OUT`, and a `@PlsqlBlock`'s scalar by the Oracle type it
declares. Values that reached the routine wrong, without a word, now arrive as sent or are refused: a `Character`, an
enum or a `Boolean` sent to a `RAW`, an `Instant` with driver 19, `NaN` and the infinities, an `INDEX BY` of `DATE` or
`TIMESTAMP` read into a `LocalDateTime`, and a character the database's character set cannot hold. Each Oracle type
takes the Java types of its family only, and no type is bound as text by default any more. What would lose data is
refused before the call, naming where: a text or bytes longer than an attribute, a field, a column or an element
declares, a `null` into a RECORD's `NOT NULL` field, a number a `BINARY_DOUBLE` does not hold exactly,
`java.lang.Object` where Oracle has a value, a `BFILE`, a `REF` or a `VECTOR`, and a RECORD or a package collection
the database cannot describe. Errors say more: an `ORA-06502` raised at the call says the routine did not run and
names the null arguments, the driver's `ORA-17072` says what it means, and a JSON document with no JSON parameter is
refused as JSON, not as XML. What varies by Oracle's and the driver's version is read once per physical connection,
not on each call. The mocks match and return a RECORD with a `BOOLEAN` field and a `TABLE OF BOOLEAN` before 23ai,
and no longer fail now and then on 21c XE with `ORA-38802`. A connection to Oracle 11.2 or older is refused on its
first use, and the build runs on Java 25 too.

### Upgrading from 0.37.0

1. A text or bytes longer than an attribute of an OBJECT, a field of a RECORD or a column of a `%ROWTYPE` declares is
   refused before the call, naming it, its declaration and the value's length
   ([#431](https://github.com/rponte/penitent/issues/431)). In `AL32UTF8`, a value longer than a `VARCHAR2(n CHAR)`
   reached the routine, whose own validation then raised its error. A test that sends such a value to exercise that
   validation now gets Penitent's refusal on every database: send a value that fits the declared length. The same
   holds for a collection's element ([#458](https://github.com/rponte/penitent/issues/458)), as a
   `TABLE OF VARCHAR2(3 CHAR)`'s, which took `'abcd'` in `AL32UTF8`.
2. In a database whose character set is not Unicode, as `WE8DEC`, a text with a character the set cannot hold is
   refused before the call ([#460](https://github.com/rponte/penitent/issues/460)), where it reached the routine with
   `¿` in its place. A test that sends an emoji, a `€` or a Chinese character to a `VARCHAR2` there now gets Penitent's
   refusal: send it to an `NVARCHAR2`, or keep to what the set holds. A database in `AL32UTF8` sees no change.
3. A `null` sent into a RECORD's field that PL/SQL declares `NOT NULL` is refused before the call, naming the field
   ([#436](https://github.com/rponte/penitent/issues/436)): in an `IN` or an `IN OUT`, a nested record, a
   collection's element, a `@PlsqlBlock`'s value and a stub's value, and a RECORD sent `null` as a whole that has such
   a field. It reached the routine, which on 12.2 and 19c, by default, read it as if it were not NULL. A class that
   leaves such a field out with `@PlsqlIgnoreAttributes(writesNull = true)` is refused by `validate` and by the first
   call. Give the field a value, such as the one the record starts with in PL/SQL: for
   `DBMS_AQ.MESSAGE_PROPERTIES_T`, `DELAY` 0, `EXPIRATION` -1 and `DELIVERY_MODE` 1. Or, for an application that lives
   with the risk, turn `PlsqlFeature.CHECK_NOT_NULL_RECORD_FIELDS` off
   ([#483](https://github.com/rponte/penitent/issues/483)), which sends the NULL as before.
4. An `IN OUT` of `NATURALN`, `POSITIVEN`, `SIMPLE_INTEGER` or another subtype of `PLS_INTEGER` refuses a value its
   type does not allow, as an `IN` does: a `null`, or a value out of the subtype's range, now gets the routine's
   `ORA-06502` ([#484](https://github.com/rponte/penitent/issues/484)). It reached the routine before, with no error.
   A test that sends such a value expecting it to arrive now gets the error: send a value the type allows.
5. A `null` `Integer` into a routine overloaded between `PLS_INTEGER` and `VARCHAR2` now runs the `PLS_INTEGER`
   version, the one the Java type picks ([#488](https://github.com/rponte/penitent/issues/488)). It ran the `VARCHAR2`
   version before, with no error. A call that relied on it: declare the parameter as a `String`.
6. A `BFILE`, a `REF` or a `VECTOR` as a routine's parameter or return value is refused by `validate` and before the
   call, with a `PlsqlMappingException` that names it and a way out
   ([#490](https://github.com/rponte/penitent/issues/490)). The call failed before at the database, as a
   `PlsqlExecutionException` with `PLS-00306` or `PLS-00382`. Code that caught that exception for such a routine now
   gets the refusal: call the routine from a `@PlsqlBlock` that converts the value, as the message shows.
7. A RECORD with a field of `NATURAL`, `NATURALN`, `POSITIVE`, `POSITIVEN`, `SIGNTYPE` or another integer subtype with
   a `RANGE` is refused by `validate` and before the call, with a `PlsqlMappingException` that names its integer
   fields, one of which is the cause, and a way out ([#478](https://github.com/rponte/penitent/issues/478)). The
   database does not describe such a record to the driver, and the call failed before as a `PlsqlExecutionException`
   with `ORA-17060`; one that read such a record back failed after the routine had run. Declare the field `PLS_INTEGER`, or build the
   record in a `@PlsqlBlock` from scalars.
8. `java.lang.Object` declared where Oracle has a value is refused by `validate` and before the call, with a
   `PlsqlMappingException` that names the Oracle type and the Java types to declare
   ([#441](https://github.com/rponte/penitent/issues/441)): a parameter, an `OUT`, an `IN OUT`, a return value, a
   record's or a JavaBean's property for an attribute, a field or a cursor's column, a `List<Object>` for a collection
   of scalars or a one-column cursor, and a `@PlsqlBlock`'s parameter or `:result` without a declared type. It received
   the driver's value, which changed with the path, the version and the driver: a `java.sql.Date` for a `DATE`, its time
   hidden by its `toString()`, where an attribute gave a `LocalDateTime`; a `BigDecimal` for a `BOOLEAN` on 21c and on
   12.2 with driver 23; a driver's proxy for a LOB. Sent, a value with a time zone went into a `DATE` without it, which
   the declared type refuses. Declare the type the message names. A type variable, as `<T> T` or an interface's `T`,
   which compiles to `Object`, is refused the same way. A converter of `Object`, as `PlsqlConverter<TaxId, Object>` or
   `PlsqlConverter<Object, String>`, is refused when registered: declare `D` as the type the value has in Oracle, and
   `J` as a type of the application's, an interface if it must take several classes. `Object` inside a JSON document,
   as `Map<String, Object>`, is unchanged.
9. A `char` or a `Character` for a `RAW` or a `LONG RAW` is refused by `validate` and before the call, as a `String`
   is ([#496](https://github.com/rponte/penitent/issues/496)). Sent, it reached the routine as the byte its character
   spells in hexadecimal, `'b'` as `0x0B`, without an error. Declare a `byte[]`.
10. A `RAW` or a `LONG RAW` takes only a `byte[]`: any other type is refused by `validate` and before the call, in
    every path, a `java.sql.Blob` included ([#503](https://github.com/rponte/penitent/issues/503)). An enum or a `Boolean` reached the routine as the bytes its text
    spells in hexadecimal, an enum's `CAFE` as `0xCAFE`, without an error; a number, a date or a `Blob` failed with
    the driver's or Oracle's error, or, read, after the routine had run. Declare a `byte[]`, or a converter with
    `@PlsqlConvert` whose database type is `byte[]`, which is accepted whatever its Java type.
11. With driver 19, an `Instant`, or an `OffsetDateTime` at `Z`, sent to a `TIMESTAMP WITH TIME ZONE` is stored at
    the offset `+00:00`, as drivers 21 and 23 store it, no longer in the region `UTC` ([#501](https://github.com/rponte/penitent/issues/501)). The instant is the
    same, but a routine's `TO_CHAR(p, 'TZR')` gives `+00:00` instead of `UTC`, and `EXTRACT(TIMEZONE_REGION FROM p)`
    `UNKNOWN` instead of `UTC`. To keep the region, send a `ZonedDateTime` at `ZoneId.of("UTC")`.
12. Each Oracle type takes the Java types of its family only, as [Types](docs/types.md#scalars) lists them, and every
    other one is refused by `validate` and before the call, on every path, with a `PlsqlMappingException` that names
    the Oracle type, the Java type and the types to declare ([#507](https://github.com/rponte/penitent/issues/507)).
    A pair no rule named went to the driver before. Some arrived as another value, without an error: a `Period` in an
    `INTERVAL DAY TO SECOND` attribute, a `byte[]` in a `VARCHAR2` element as its `toString()`, an `Integer` 42 in a
    `BOOLEAN` `IN OUT` as `FALSE` on 12.2 and 21c with driver 23, a `Character` `'7'` in a `NUMBER` as 7, a `Duration`
    in a `VARCHAR2` as Oracle's text of it. The others failed with the driver's or Oracle's error, as
    `ORA-17012: Parameter type conflict`, or as the routine's own, `ORA-06502`. Read, a `BOOLEAN` into an `Integer`
    or a `String`, whose text was `true` as a parameter and `1` as an attribute or an element, and a `BLOB` into a
    `String` are refused too, and a cursor's column as the cursor opens. Declare a type the message
    names, or a converter with `@PlsqlConvert` whose database type is one of them, which is accepted whatever its Java
    type.
13. A number sent to a `BINARY_DOUBLE` or a `BINARY_FLOAT` that the type does not hold exactly is refused before the
    call, on every path, with a `PlsqlMappingException` that names the value and what it would arrive as
    ([#508](https://github.com/rponte/penitent/issues/508)). It arrived as the nearest value the type holds, without an
    error: a `Long` `9007199254740993` as `9007199254740992`, a `BigDecimal` `1.23456789` in a `BINARY_FLOAT` as
    `1.2345679`, a `Double` `1e300` in a `BINARY_FLOAT` as an infinity. The shortest decimal of a value the type holds
    goes, as `0.1`, and so do a `Double` to a `BINARY_DOUBLE` and a `Float` to either. Send a `Double`, as
    `value.doubleValue()`, or a `Float`, if the approximation is meant, or declare the parameter a `NUMBER`.
14. An `INDEX BY` of `DATE` or `TIMESTAMP` read into a `LocalDateTime`, a `LocalDate`, a `String` or a
    `java.sql.Date` is refused by `validate` and before the call ([#639](https://github.com/rponte/penitent/issues/639)). The first two
    came back with `null` elements, and the other two through the JVM's time zone. Declare `java.sql.Timestamp`, or
    have the routine hand back a `TABLE OF`.
15. A collection declared in a package whose element is an OBJECT type evolved by `ALTER TYPE`, or a schema collection
    evolved with it by `CASCADE`, is refused by `validate` and before the call, with a `PlsqlMappingException` that
    names it, its element and the ways out ([#653](https://github.com/rponte/penitent/issues/653)): a parameter, an
    `OUT`, an `IN OUT`, a return value and a RECORD's field, empty too. The driver cannot describe such a collection,
    and the call failed before as a `PlsqlExecutionException` with `ORA-01427`; a RECORD read back with the field
    filled failed with `ORA-01403`, and one with it empty came back. Take a schema collection of the same element in a
    routine of the application and fill the package's from it in PL/SQL, or leave a field the call does not need out
    with `@PlsqlIgnoreAttributes`, as `DBMS_AQ.MESSAGE_PROPERTIES_T`'s `RECIPIENT_LIST`, of `SYS.AQ$_AGENT`, which
    Oracle evolved.

### Added

- A `@PlsqlBlock`'s scalar may declare its Oracle type, with `@PlsqlType` on the parameter or a scalar `resultType`
  for `:result`, spelled as PL/SQL spells it, as `VARCHAR2(10 CHAR)`, `NVARCHAR2(5)`, `RAW(16)`, `PLS_INTEGER`,
  `BINARY_DOUBLE` or `CLOB` ([#602](https://github.com/rponte/penitent/issues/602)). The value is then checked as a
  routine's parameter of that type is: PL/SQL's 32,767 bytes, a fraction into an integer, which PL/SQL rounds, an exact
  `BINARY_DOUBLE`, and a national text by its own count. Its declared length is checked too, a text's or a `RAW`'s, as
  an attribute's is. The output is registered and read by it, so a `CLOB` `:result` comes back past 32,767 bytes. The
  Java type is checked against it, and a spelling PL/SQL does not take is refused, by `validate` and before the call:
  a malformed one, or a part beyond PL/SQL's ranges, a length from 1 to 32,767, a precision from 1 to 38, a scale from
  -84 to 127, as PL/SQL itself refuses them: `PLS-00215` for a text too wide, and SQL's `NUMBER(*,s)`, which no
  release's PL/SQL compiles.
  Before, such a declaration was refused as if it named a composite. A name that is neither a scalar type nor one the
  dictionary has, as `VARCHAR3(10)`, is refused saying so, and a `VECTOR` or a `BFILE` as a routine's is. A declared
  `BOOLEAN` and `JSON` go as an undeclared `Boolean` and `PlsqlJson` do, on each version. An empty `PlsqlOut` is read
  by the declared type, `@PlsqlBoolean`'s literals and a converter's database side are checked by it, and a record,
  a `List` or an array declared as a scalar type, as a parameter or as `:result`, or a record whose class's
  `@PlsqlType` names one, is refused saying so. Without a declaration, a
  block's scalar goes by its Java type, as before. A `Double` beyond `NUMBER`'s range sent to a block, refused as before, now points to
  `@PlsqlType("BINARY_DOUBLE")`. A `NUMBER(p,s)`'s precision and scale are not checked, on any path: that is
  [#659](https://github.com/rponte/penitent/issues/659).

- An `INDEX BY PLS_INTEGER` read and sent with its keys, as a `Map<Integer, V>`
  ([#227](https://github.com/rponte/penitent/issues/227)): a return value and an `OUT` into a `LinkedHashMap` in the
  order of its keys, or a `TreeMap` for a `SortedMap`, and an `IN` and an `IN OUT` from any `Map`, at its keys. A
  `List<T>` or an array is sent too, from index 1, as a `TABLE OF` is numbered; sending one was refused, since the
  driver numbers from 0. The driver carries the keys itself, read with `OracleArray.getJavaMap()` and sent from a
  `Map<Integer, ?>` ([#643](https://github.com/rponte/penitent/issues/643)), so the call is direct. A RECORD's
  `INDEX BY` field is read and sent the same way, where writing one was refused, nested and as a collection's element
  too. A stub of `penitent-test` returns one at its keys,
  sets it as an `OUT`, and matches one sent by its keys and values, where a routine taking an `INDEX BY` could not be
  stubbed.
- An `INDEX BY VARCHAR2` of a scalar read and sent with its keys, as a `Map<String, V>`
  ([#227](https://github.com/rponte/penitent/issues/227), phase 3a), where it was refused: a return value and an `OUT`
  into a `LinkedHashMap` in Oracle's order of its keys, or a `TreeMap` for a `SortedMap`, and an `IN` and an `IN OUT`
  from any `Map`. No driver binds one, so the call goes in an anonymous block, which fills the routine's type from two
  lists the driver binds, the keys in a `DBMS_SQL.VARCHAR2A` and the values in the `DBMS_SQL` table of their family,
  and walks it back into them. Every scalar family, `BOOLEAN` with every driver, measured on 12.2 and 26ai, in
  `AL32UTF8` and `WE8DEC`. Refused before the routine runs: a `null` key, one the database's character set cannot
  hold, one longer than the `INDEX BY` declares, and keys the session's `NLS_COMP` and `NLS_SORT` make one, as a
  linguistic, case-insensitive session does to `a` and `A`, which Oracle would keep one of; a `List`, which would
  drop the keys; and one of a RECORD, an OBJECT, a `%ROWTYPE`, a collection, an `NCLOB` or a `JSON`. A `JSON` output
  of the same call goes as text, since 21c and 23ai fail a `JSON` output bound after the block's check of the keys
  with `ORA-00600`, as #315 found. A stub of `penitent-test` returns one, sets it as an `OUT`, and matches one sent
  by its keys and values.

- A collection of collections as an attribute of an OBJECT, a field of a package RECORD or a column of a `%ROWTYPE`
  ([#612](https://github.com/rponte/penitent/issues/612)), as `CELLS MATRIX_T` in `List<List<String>>` or
  `String[][]`, written and read as a parameter is. It was refused with a clear error. Its innermost elements may be
  scalars, OBJECTs, package RECORDs or `%ROWTYPE`s, which a parameter and a return value are now proved to take too. A
  stub of `penitent-test` returns it, sets it as an `OUT` and matches it by value. A converter of the innermost
  elements stays refused, and the refusal now names the way out on every path: declare the converter's database type,
  as `List<List<String>>`, and convert in Java.
- [Two databases of different versions](docs/compatibility.md#two-databases-of-different-versions), as a 26ai and a
  12.2 called from one JVM with one driver, proved by tests in the core and in Spring
  ([#440](https://github.com/rponte/penitent/issues/440)): a proxy per database, two `@EnablePlsqlPackages` with
  their own `DataSource` and transactions, and one proxy routed to either, with the same schema on both.
- `PlsqlFeature.CHECK_NOT_NULL_RECORD_FIELDS`, on by default, and `penitent.features.check-not-null-record-fields` in
  Spring Boot ([#483](https://github.com/rponte/penitent/issues/483)): off, Penitent neither asks which fields of a
  RECORD are `NOT NULL` nor refuses a `null` in one, and sends what PL/SQL itself would, a record of NULL fields for a
  `null` record. PL/SQL refuses a NULL in one field at compile time, but accepts it for a whole record, as
  `RETURN NULL`, `r := NULL` or a NULL argument, at any depth and as a collection's element, measured on 11.2, 12.2,
  19c, 21c, 23ai and 26ai with drivers 19, 21 and 23. A stub of `penitent-test` may then return a record `null`; a
  NULL in such a field alone fails to compile in a stub, with a message that says what to stub instead.

### Changed

- What varies by Oracle's version and by the driver's is read once per physical connection, kept for as long as it
  lives, and asked as named facts ([#562](https://github.com/rponte/penitent/issues/562)). A call that sends a long
  national text no longer reads the national character set from the database each time: once per connection. What a
  session can change, as its time zone, its `NLS` settings or its current schema, is still read on each call.
- A literal of `@PlsqlBoolean` that is not a number, on a cursor's `NUMBER` column, is refused as the cursor opens,
  before any row, naming the column and its type ([#457](https://github.com/rponte/penitent/issues/457)). Each row
  failed to convert instead, with `cannot convert '1' to boolean`. Every boolean point now resolves how it crosses
  once, by its type, as #457 draws it.
- When a routine's `OUT` fails to be read, as a value too large for its `PlsqlOut<Integer>`, every `PlsqlOut` keeps
  the value it had, as a block's already did ([#550](https://github.com/rponte/penitent/issues/550)). Before, the
  outputs read before the one that failed were already set, though the call threw.
- A `@PlsqlBlock` method refused on its first call by the types it names, with `@PlsqlType` or `resultType`, logs
  no `Calling block` and no `<- failed`, as a routine refused by its checks logs no call
  ([#550](https://github.com/rponte/penitent/issues/550)). Those checks are part of compiling the call, which the log
  of a call's run does not cover. The exception is the same.
- The build runs on Java 25 too ([#448](https://github.com/rponte/penitent/issues/448)), the LTS after 21: the whole
  suite on Oracle AI Database 26ai with `ojdbc17`, on every pull request and on `main`, still compiled for Java 17.
  It passes with no change to the library. Oracle's JDBC Developer's Guide lists `ojdbc17` for JDK 17, 19 and 21, so
  Java 25 is stated as measured.
- A JSON document in Java, a `Map`, a `List` or a `PlsqlJson`, is refused as JSON, not as XML, where a routine has
  no JSON parameter for it ([#437](https://github.com/rponte/penitent/issues/437)): it went to an `XMLTYPE` version or
  parameter, and the refusal said how to send XML, as for `DBMS_AQ.ENQUEUE` with a `Map` payload on Oracle 12.2. It
  says that the document goes to Oracle's JSON type, which a database before 21c has not, or as a `PlsqlJson` to a
  `CLOB` or a `VARCHAR2`.
- `ORA-06502` raised at the call, before the routine ran, says so and names the null arguments
  ([#438](https://github.com/rponte/penitent/issues/438)): a null sent to a parameter of a `NOT NULL` subtype, as
  `NATURALN`, `POSITIVEN`, `SIMPLE_INTEGER` or a `SUBTYPE ... NOT NULL`, failed with `value or conversion error` alone,
  which read as the routine's own error. The message now adds that the routine did not run, which arguments were null
  or `OUT`s, or that none was, and a value was out of the subtype's range. Its code and Oracle's message are kept. An
  `ORA-06502` of the routine's body stays as it is.
- The mocks' `Began mocks` line at `DEBUG` says the edition was created, `edition PENITENT_MOCK_... created in 18
  ms`, as `Ended mocks` says it was dropped ([#480](https://github.com/rponte/penitent/issues/480)).
- `Object` where Oracle has a value is refused by its declaration, everywhere, naming the Oracle type and the Java
  types to declare ([#441](https://github.com/rponte/penitent/issues/441)). An OBJECT in an `Object` is refused as a
  composite type, to declare as its record or JavaBean, where the message read `Object` as a class with no properties
  and suggested `@PlsqlAttr`; a collection parameter in an `Object`, which took a `List` and refused a `String` with a
  message that named no parameter, is refused as a collection, as its return value was.
- A RECORD the database cannot describe to the driver, one with a field of an integer subtype with a `RANGE`, such as
  `NATURAL`, is refused before the call, sent or read, on every version
  ([#478](https://github.com/rponte/penitent/issues/478)). The dictionary names `NATURAL` and `PLS_INTEGER` alike, so
  Penitent asks the driver to describe a RECORD with such a field, once per type while the proxy lives, and logs the
  answer at debug as `Driver describes`; a RECORD without one is asked nothing.
- A collection declared in a package, of an OBJECT type evolved by `ALTER TYPE` or of a schema collection evolved
  with it, is refused before the call, sent or read, on every version
  ([#653](https://github.com/rponte/penitent/issues/653)). The driver describes a package's type through the
  database's `SYS.DBMS_PICKLER`, whose query finds a row for each of the element's versions and fails with
  `ORA-01427`; the dictionary does not list `SYS`'s types' versions to every user, so Penitent asks the driver to
  describe each package collection of a schema's type a method sends or reads, once per collection while the proxy
  lives, and logs the answer at debug as `Driver describes`. It is the description the call would ask for, which the
  connection then keeps: on the connection of the first call it costs no round trip more. A collection of scalars,
  of a RECORD or of a `%ROWTYPE`, a schema collection and a field left out with `@PlsqlIgnoreAttributes` are asked
  nothing. A type evolved after a method's first call fails with the same explanation, from the driver's
  `ORA-01427`.
- No Oracle type is bound as text by default any more ([#490](https://github.com/rponte/penitent/issues/490)). Each
  type Penitent sends has its own JDBC type, the texts, a `ROWID` and a `UROWID` named as `VARCHAR`; a type it does
  not carry, `BFILE`, `REF`, `VECTOR` and those of Oracle's own packages, is refused before the call; and one left
  out of the binding fails as a bug of Penitent's, where it went as text with no error, as `PLS_INTEGER` did
  ([#488](https://github.com/rponte/penitent/issues/488)). A parameter of such a type left out of the call, with
  `DEFAULT`, is not bound, and the call runs. Every type `ALL_ARGUMENTS` gives on 12.2, 19c, 21c, 23ai and 26ai,
  measured, is either sent or refused.

- A `null` in a RECORD's `NOT NULL` field is refused before the call, on every version
  ([#436](https://github.com/rponte/penitent/issues/436)): the driver bound it, and the routine got a NULL that a
  routine may read as not NULL, as Oracle 12.2 and 19c do by default and 21c and later at `PLSQL_OPTIMIZE_LEVEL` 1
  ([#483](https://github.com/rponte/penitent/issues/483)). The refusal tells a NULL field, which PL/SQL itself refuses
  to write, from a NULL record, which PL/SQL accepts, and names `CHECK_NOT_NULL_RECORD_FIELDS` as the way out. No view of the dictionary tells which fields are `NOT NULL`: Penitent asks the compiler,
  with a block per type it never runs, once per type, for every RECORD a method sends, in `validate` or on the
  method's first call: every RECORD of a method, or of an interface in `validate`, in one round trip
  ([#479](https://github.com/rponte/penitent/issues/479)), as a block of its own took two. An `INDEX BY` field, which
  the compiler takes for one, is left out; a `%ROWTYPE`, whose fields do not inherit their columns' `NOT NULL`, is not
  affected.
- A connection to Oracle 11.2 or older is refused before anything runs on it, on its first use, by `validate` and as
  the mocks begin, as a driver older than 19 is ([#450](https://github.com/rponte/penitent/issues/450)): its
  dictionary has none of the views a package's types are read from, `ALL_PLSQL_TYPES`, `ALL_PLSQL_TYPE_ATTRS` and
  `ALL_PLSQL_COLL_TYPES`, new in 12.1. Read from the connection's metadata, with no round trip. Oracle 12.1, which has
  them, is not refused, and not measured.
- A value longer than an attribute, a field or a column declares is refused before the call, the same on every
  character set ([#431](https://github.com/rponte/penitent/issues/431)). It is counted as Oracle counts it: characters
  for `CHAR` semantics, an emoji one; bytes in the database's character set for `BYTE` semantics; characters of UTF-16
  for `NVARCHAR2` and `NCHAR`, an emoji two; bytes for a `RAW`. The driver counted bytes only, so that a
  `VARCHAR2(10 CHAR)` took 18 characters in `AL32UTF8` and refused them in `WE8DEC` with `ORA-17072`, naming nothing.
- A collection's element longer than its type declares is refused before the call too, as a parameter or an attribute,
  `IN` and `IN OUT`, at any depth, named by its position and its collection
  ([#458](https://github.com/rponte/penitent/issues/458)), counted as an attribute is. The driver let a
  `VARCHAR2(n CHAR)`'s longer element in, in `AL32UTF8`, and refused the others with `ORA-17072`, naming neither the
  collection nor the length.
- A text with a character the database's character set cannot hold, as an emoji in `WE8DEC`, is refused before the
  call, naming the point, the character, the set and what Oracle would put instead
  ([#460](https://github.com/rponte/penitent/issues/460)). Measured on 12.2 in `WE8DEC`: at every point a text goes in
  the database's character set, a parameter, an attribute, a field, a column, an element and a block's bind, such a
  character arrived as `¿`, silently. An `NVARCHAR2`, an `NCHAR` and an `NCLOB` hold it, and a stub follows the same
  rule.
- The driver's `ORA-17072`, where it still refuses a value, keeps its code and says what it means and what to do.
- The README and the documentation's home show the same short summary of compatibility, the drivers against the
  databases, and leave each case that differs by version to the [compatibility page](docs/compatibility.md). The home
  had drifted from it, without Oracle 12.2 and with drivers before 19 as not measured; a test now keeps the two
  summaries the same.

### Fixed

- A stub of `penitent-test` matches by value, before Oracle 23ai, a package RECORD with a `BOOLEAN` field and a package
  collection of `BOOLEAN`, a `TABLE OF`, an `INDEX BY PLS_INTEGER` and an `INDEX BY VARCHAR2`, `TRUE`, `FALSE` and
  `NULL` each apart ([#649](https://github.com/rponte/penitent/issues/649)). Before, the dictionary names their type
  `PL/SQL BOOLEAN`, which the mocks did not write as JSON, so such an argument could be matched only with `any()`;
  and below 18c an `INDEX BY` of `BOOLEAN` matched by value wrote its elements as `1` and `0`, which the mocked body
  did not compile. Measured on 12.2, 19c and 21c.

- **`NaN` and the infinities, to a `NUMBER` attribute or element, or to a text type** ([#570](https://github.com/rponte/penitent/issues/570)).
  - An attribute of an object type and an element of a collection of `NUMBER` are refused as a `NUMBER` parameter is, naming the value. Before, they reached the driver, which failed with `Invalid Input Number`.
  - To a `VARCHAR2` or another text type, the refusal says the number is not finite. Before, it said the value had a fraction.

- A literal of `@PlsqlBoolean` that is not a number, on a collection of collections of `NUMBER`, is refused by
  `validate` and before the call, checked against the innermost element
  ([#559](https://github.com/rponte/penitent/issues/559)). It passed `validate` and failed only after the routine ran,
  while reading.
- A stub that returns a package `TABLE OF BOOLEAN` writes its elements as `TRUE`, `NULL` and `FALSE`, with every
  driver ([#558](https://github.com/rponte/penitent/issues/558)). With driver 23 they were written as `1` and `0`, and
  the mocked body failed to compile; drivers 19 and 21 refused the stub, as if its value were sent, which it is not.
- A `NULL` element of a collection attribute of flags is read through the attribute's `nullAs`, as a parameter's or a
  return value's is ([#623](https://github.com/rponte/penitent/issues/623)): an OBJECT's or a RECORD's `List<Boolean>`
  declared with `@PlsqlBoolean(nullAs = NullAs.FALSE)` reads it as `false`. It was read as `null`, whatever `nullAs`
  said.
- A stub that returns a package RECORD with a `TABLE OF BOOLEAN` field works with drivers 19 and 21
  ([#615](https://github.com/rponte/penitent/issues/615)). Those drivers refused it with the message of
  [#224](https://github.com/rponte/penitent/issues/224), as if its value were sent, which it is not. A RECORD with such
  a field sent to a routine is still refused with them.
- A `SQLException` the driver reports while reading a nested object's attributes or a collection attribute's
  elements is kept as the cause of the `PlsqlMappingException` that names the attribute
  ([#628](https://github.com/rponte/penitent/issues/628)), with its error code and its trace. Only its message was
  kept.
- A stub of `penitent-test` refuses a text or bytes beyond the 32,767 bytes PL/SQL holds, as a call does
  ([#605](https://github.com/rponte/penitent/issues/605)): a `VARCHAR2` or an `NVARCHAR2` returned, set as an `OUT` or
  matched, and a `RAW` set as an `OUT`, naming the parameter or the return value. It took the text: the mocked routine
  then failed when called, with an `ORA-06502` reported as the routine's own error, and such a matcher could never
  match, since a call refuses to send it. It refused the bytes only as a literal too long to write. A return value's
  refusal names the LOB the function should return.
- A `@PlsqlBlock`'s `JSON` parameter that the driver refuses while binding, at a limit of its binary form, is a
  `PlsqlMappingException` naming the parameter and the JSON type, as a routine's is
  ([#600](https://github.com/rponte/penitent/issues/600)): a key above 65,535 bytes with driver 23, above 256 with
  driver 21, or 10,000 levels of nesting with driver 21. Driver 23's `ORA-26338` and driver 21's `ORA-17001` went up as
  the call's failure, as if the database had refused the text, and a runtime exception as the generic refusal of a
  bind.
- A stub that returns a package RECORD with a `BOOLEAN` field writes the field as `TRUE`, `FALSE` or `NULL`
  ([#557](https://github.com/rponte/penitent/issues/557)). It was written as `1` or `0`, as the value the core binds,
  and the mocked body failed to compile with `PLS-00306`.
- A package `TABLE OF BOOLEAN` read with `@PlsqlBoolean` literals declared reads its elements as a `BOOLEAN`'s, with
  `nullAs` applied, as a scalar's and an attribute's ([#556](https://github.com/rponte/penitent/issues/556)). They
  were compared with the literals, and the read failed with `cannot convert '1' to boolean`.
- A literal of `@PlsqlBoolean` that a routine's `BINARY_FLOAT` or `BINARY_DOUBLE` parameter or return value does not
  hold, as `"1.123456789"` for a `BINARY_FLOAT`, is refused by `validate` and before the first call, as an element's
  and an attribute's are ([#555](https://github.com/rponte/penitent/issues/555)). The value sent was rounded without
  a word.
- A literal of `@PlsqlBoolean` with blanks around it, as `"TRUE "` or `" 1 "`, or of blanks only, as `" "`, is
  refused by `validate` and before the first call, on every point that takes one
  ([#554](https://github.com/rponte/penitent/issues/554)). `" 1 "` on a `NUMBER` passed `validate` and failed on the
  call, `"TRUE "` was sent but never read back, and `" "` was taken as no literal, written as `N`. A `CHAR` needs no
  blank: Oracle pads it. A flag stored as blanks takes a converter.
- A `@PlsqlBlock`'s `Boolean`, `:result` or bind, with `@PlsqlBoolean(nullAs = ...)` and no literals is PL/SQL's
  `BOOLEAN`, as a routine's is ([#553](https://github.com/rponte/penitent/issues/553)). The annotation's presence
  made it a text, sent as `Y`/`N`, and a block that assigned a `BOOLEAN` to `:result` failed with `PLS-00382`.
- The warning that driver 23 reads a `@PlsqlBlock`'s `null` `BOOLEAN` `:result` as `true` or `false` before 23ai is
  given for such a database even when the method was called first on 23ai or later
  ([#440](https://github.com/rponte/penitent/issues/440)), as an interface used against a 26ai and a 12.2 is. Each
  method was checked once, whatever its database, so the first call decided.
- A temporary LOB that a routine puts in a RECORD or a `%ROWTYPE`, which Oracle frees before the driver can read
  it, fails naming the field and saying why ([#529](https://github.com/rponte/penitent/issues/529)): it said only
  `ORA-22922: LOB value does not exist`, which plain JDBC gets too, on every version and driver. The message says to
  declare an OBJECT type instead, or to hand the LOB back in an `OUT` of its own. Reading it is
  [#532](https://github.com/rponte/penitent/issues/532). An element of a collection attribute that fails to convert
  is named by its attribute, as a scalar attribute is.
- A `CLOB` or an `NCLOB` read into a number, a `Character`, an enum, a `UUID` or a `Boolean` is read from its text,
  as a `VARCHAR2` is ([#523](https://github.com/rponte/penitent/issues/523)): `validate` took it, and the read failed
  after the routine had run, with `cannot convert jdk.proxy2.$Proxy... to BigDecimal`, the driver's `Clob` converted
  as an object. On every path but a RECORD's field, which fails even into a `String`
  ([#529](https://github.com/rponte/penitent/issues/529)).
- A whole `BINARY_DOUBLE` or `BINARY_FLOAT` read into an integer type is the value the type holds
  ([#520](https://github.com/rponte/penitent/issues/520)): beyond 2⁵³, or 2²⁴ for a `BINARY_FLOAT`, it was read
  through its shortest decimal, and arrived with other last digits without an error, 2⁶⁰ as `1152921504606847000`
  and 2⁴⁰ as `1099511600000`. A `Long`, an `Integer`, a `Short`, a `Byte` and a `BigInteger` read the double by its
  exact value, on every path; a `BigDecimal` keeps its shortest decimal.
- The end of a test that mocks no longer fails now and then on Oracle 21c XE with `ORA-38802`, "edition does not
  exist" ([#480](https://github.com/rponte/penitent/issues/480)): the drop of the test's edition removed it and then
  answered the error, in the same session, with no other session dropping it. When the edition was there before the
  drop and is gone after it, the drop is done, and logged as `Dropped despite`; an edition another session dropped
  first still fails, saying so.
- A collection of `CLOB`, `NCLOB` or `BLOB` is sent ([#509](https://github.com/rponte/penitent/issues/509)): each
  element failed in the driver with `ORA-17059`, whatever its value, as an `IN`, an `IN OUT`, an attribute, a field
  and a block's bind. Each element goes in a temporary LOB, as an attribute of the same type does.
- A `TIMESTAMP WITH LOCAL TIME ZONE` `IN OUT` is sent, with each Java type it takes
  ([#510](https://github.com/rponte/penitent/issues/510)): it was bound as a `TIMESTAMP WITH TIME ZONE` and registered
  as the local one, and the driver failed with `ORA-17012` before the call. It is bound as the type it is registered
  with, the instant's local time in the database's time zone, as an element of a collection is.
- A `Boolean` sent to a `CLOB` or an `NCLOB` `IN OUT` goes as its literal
  ([#511](https://github.com/rponte/penitent/issues/511)): the literal was bound as a `VARCHAR2`, the parameter
  registered as the LOB, and the driver failed with `ORA-17012` before the call. It goes in a temporary LOB, as a
  `String` does.
- A `BINARY_DOUBLE` beyond the range of a `NUMBER` is told apart by the mocks
  ([#357](https://github.com/rponte/penitent/issues/357)): as a stub's value or an argument matched by value, `1E+200`
  made the mocked body fail to compile, with `PLS-00569`; as an attribute of a composite matched by `eq`
  or `eqIgnoringFields`, it was written as a `NUMBER`, so that `1E+200` matched `1E+308` and `1E-200` matched `0`. It
  goes as a `BINARY_DOUBLE`, and a composite's attribute as its own digits.
- A `BINARY_DOUBLE` or `BINARY_FLOAT` attribute of an object type, field of a RECORD or element of a collection
  takes any number a parameter takes ([#508](https://github.com/rponte/penitent/issues/508)): it took only the type's
  own `Double` or `Float`, and any other, `42` as a `Long`, an `Integer` or a `BigDecimal`, a numeric `String` or a
  `Boolean`, failed in the driver with `ORA-17059` or `ORA-17068`. The value goes as the type's `Double` or `Float`.
- An `Instant`, or an `OffsetDateTime` at `Z`, reaches a routine at the offset `+00:00` with every driver
  ([#501](https://github.com/rponte/penitent/issues/501)): driver 19 stored it in the region `UTC`, and drivers 21 and 23 at `+00:00`, so the same instant was shown
  and extracted otherwise by PL/SQL, and a routine changed what it stored or decided with the driver. It goes as a
  `ZonedDateTime` at `ZoneOffset.UTC`, which every driver stores at `+00:00`, in every path.
- A `Character` sent to a `RAW` no longer reaches the routine as another byte
  ([#496](https://github.com/rponte/penitent/issues/496)): the driver sent it as text, which Oracle read as
  hexadecimal, `'b'` as `0x0B`. It is refused, sent and read, in every path, as a `String` is.
- An enum or a `Boolean` sent to a `RAW` no longer reaches the routine as other bytes ([#503](https://github.com/rponte/penitent/issues/503)): it went as its text,
  which Oracle read as hexadecimal, `CAFE` as `0xCAFE`, and `@PlsqlBoolean("1", "0")`'s `true` as `0x01`. A `RAW` and
  a `LONG RAW` take only a `byte[]`, or a converter to one, and every other type is refused before the call.
- A Java type its Oracle type does not take no longer reaches the driver
  ([#507](https://github.com/rponte/penitent/issues/507)): a `Period` arrived in an `INTERVAL DAY TO SECOND`
  attribute as another value on each call, a `Duration` of 26 hours in an `INTERVAL YEAR TO MONTH` attribute as a year
  and two months, a `byte[]` in a `BINARY_DOUBLE` attribute as `-1.776E+106`, and an `Integer` 42 in a `BOOLEAN`
  `IN OUT` as `FALSE`. Each Oracle type takes the Java types of its family only, and refuses the others before the
  call, naming the types to declare ([#497](https://github.com/rponte/penitent/issues/497),
  [#498](https://github.com/rponte/penitent/issues/498), [#499](https://github.com/rponte/penitent/issues/499)).
- A `PLS_INTEGER` or `BINARY_INTEGER` argument, or one of a subtype of theirs, is bound and registered as a number,
  no longer as text ([#488](https://github.com/rponte/penitent/issues/488)). As text, an `IN OUT` failed with
  `ORA-17012` for any value but `null`, the driver refusing an output registered as text for an input bound as a
  number. And a `null` `IN` ran another version of an overload: the `VARCHAR2` one, with no error, or none, with
  `ORA-06550` (`PLS-00307`) beside a `DATE` one. Return values and `OUT`s read the same as before, measured on 12.2,
  19c, 21c, 23ai and 26ai with drivers 19, 21 and 23.
- An `IN OUT` of a subtype of `PLS_INTEGER` checks the subtype's constraints
  ([#484](https://github.com/rponte/penitent/issues/484)): a `null` in a `NATURALN`, `POSITIVEN` or `SIMPLE_INTEGER`,
  and a value out of a `NATURAL`'s, a `POSITIVEN`'s or a `RANGE`'s range, went in with no error. Bound directly,
  Oracle converts the `NUMBER` it gets and checks none of them; the routine now takes a `PLS_INTEGER` variable, which
  is checked, and fails with `ORA-06502` before the routine runs, as an `IN` does. Measured on 12.2, 19c, 21c, 23ai
  and 26ai with drivers 19, 21 and 23. A subtype of `NUMBER` declared `NOT NULL` was already checked.
- `verify` of a `DATE`, a `TIMESTAMP`, a `TIMESTAMP WITH TIME ZONE` or `WITH LOCAL TIME ZONE`, an interval or a
  `BINARY_DOUBLE` argument no longer fails with an Oracle conversion error, as `ORA-01840` or `ORA-01858`, when other
  routines were called in the same test ([#472](https://github.com/rponte/penitent/issues/472)). Oracle promises no
  order for the conditions of a query, and by the statistics of the table of the calls it may convert before it keeps
  the routine's calls: it then converted another routine's argument, as a number's `24.9` read as a date, which was
  seen once on the 19c Autonomous Database. Each conversion now runs inside a `CASE` on the routine and the edition,
  which Oracle documents as evaluated in order, so another routine's call is never converted, whatever the plan.
- When the end of a test with mocks fails to drop its edition, the failure says what `ALL_EDITIONS` then held: the
  edition's row and whether it is usable, or that it had none, and the other editions of the mocks
  ([#480](https://github.com/rponte/penitent/issues/480)). An edition already gone, `ORA-38802`, which the CI saw once
  on 21c, no longer blames a connection left open in the test.
- An `INDEX BY` of `DATE` or `TIMESTAMP` read into a `LocalDateTime` or a `LocalDate` came back with its elements
  `null`, without an error, and into a `String` or a `java.sql.Date` through the JVM's time zone, which shifted a wall
  time that zone skipped ([#639](https://github.com/rponte/penitent/issues/639)): the driver gives an `INDEX BY`'s
  elements as `null` through its own types, which these are read from. Refused by `validate` and before the call, as a
  return value, an `OUT`, a RECORD's field and a block's value, as a `ZonedDateTime` already was; declare
  `java.sql.Timestamp`.
- Below Oracle 18c, a stub of `penitent-test` of a RECORD or an `INDEX BY` of a package that also declares an
  `INDEX BY` of a table's `%ROWTYPE` failed: the builders of the package's types, which 18c's qualified expressions
  stand for, wrote that element's type as one quoted identifier, `PLS-00201`, so none of them compiled
  ([#227](https://github.com/rponte/penitent/issues/227)). The table alone is quoted now.
- On Oracle 12.2, an `INDEX BY` holding a LOB, a `CLOB`, an `NCLOB`, a `BLOB` or an OBJECT's LOB attribute, read as a
  return value or an `OUT`, failed with the driver's `ORA-22922`, which said nothing of why
  ([#643](https://github.com/rponte/penitent/issues/643)): 12.2 frees the LOB as it hands the `INDEX BY` back, before any driver
  reads it. The failure now says so, and points to a `TABLE OF` or the LOB in an `OUT` of its own. 26ai reads it.
- A RECORD's `INDEX BY` field sent `null` went as one the driver held uninitialized, which failed in PL/SQL with
  `ORA-06531` on its `COUNT`, where PL/SQL itself never makes one ([#227](https://github.com/rponte/penitent/issues/227)). It goes as an empty one now, as a
  parameter's `null` does.

### Known issues

- A region whose rules changed after the database's time zone file is seen by PL/SQL with the old rules
  ([#500](https://github.com/rponte/penitent/issues/500)): on Oracle 12.2, whose file is version 26, a `ZonedDateTime`
  of `10:30` in `America/Sao_Paulo` after 2019 is `11:30` to the routine, as the file still has Brazil's daylight
  saving time. The instant is kept both ways, and an offset is not affected. Keep the database's file current, with
  `DBMS_DST`; [Compatibility](docs/compatibility.md#time-zone-files) lists the file of each version the build runs.

## [0.37.0]

Penitent runs on Oracle Database 12.2, the core and `penitent-test` alike, measured on every pull request with drivers
19 and 23, in `AL32UTF8` and in `WE8DEC`, and on demand with drivers 19, 21 and 23; a driver older than 19 is refused.
A cursor's column that is itself a cursor, `CURSOR(...)`, is read into a `List`, at any depth, and a `@PlsqlBlock`
gives back `PlsqlOut` outputs besides `:result`, `IN OUT` ones included. A package RECORD with a field of a table's
`%ROWTYPE` is read and sent. What never worked is refused before the call, with a way out: a block's parameter that no
placeholder uses, unless `@PlsqlTransient` says so, a block that writes into an input or into a field of an output, a
routine's cursor parameter, an `XMLTYPE`, and a cursor's column that is a collection. `PlsqlFeature` turns a behavior
on or off, the first one following the synonyms of a name that is not found, and a mock describes the routine with the
settings of the application's proxy.

### Upgrading from 0.36.0

1. A `@PlsqlBlock` method whose parameter no placeholder uses is refused, by `validate` and before its first call,
   where its value was dropped without a word. Use the parameter in the block as `:name`, remove it, or mark it
   `@PlsqlTransient` if the block is meant to leave it out.
2. A method mapped to a routine that takes a cursor, `IN` or `IN OUT`, is refused by `validate` and before its first
   call. It could never be called: the call failed in the driver. Open the cursor in a `@PlsqlBlock` and hand it to the
   routine, over a query or over rows sent as a `TABLE OF` collection.
3. A RECORD or `%ROWTYPE` field, or a RECORD element of a collection, sent `null` and handed back by the routine,
   now reads as a RECORD of null fields, not `null`, as any RECORD built in PL/SQL does. A test that expects `null`
   there expects the empty RECORD; a record's compact constructor can turn it back into `null`.
4. A `@PlsqlBlock` that reaches into a `PlsqlOut` or `:result` with a field or an element, as in `:v.origin := 'SP'`
   or `:v(1)`, is refused by `validate` and before its first call. Oracle never carried it back: assign the output
   whole, as in `:v := pkg.leg_t('SP', null)`, or hand it to a routine that fills it, as in `pkg.fill(:v)`.
5. A `@PlsqlBlock` that writes into an input, as in `:x := :x + 1` or `select ... into :x`, is refused by `validate`
   and before its first call. The write never reached anything: declare the parameter a `PlsqlOut` if the value
   should come back, or write into a variable of the block, as in `declare v number := :x; begin v := v + 1; ...`.
6. A method whose routine takes or returns an `XMLTYPE`, or a composite or a collection that holds one, is refused by
   `validate` and before its first call. It never worked: the call failed in the database or in the driver, or a
   cursor's column came back as an object's `toString()`. Declare a `CLOB` or a `VARCHAR2` in the routine, or call it
   from a `@PlsqlBlock` that converts the text, with `XMLTYPE(:doc)` and `getClobVal()`.
7. A cursor's column that is itself a cursor, from a `CURSOR(...)` expression, is read only into a `List` property,
   and refused before any row is read when a property of any other type maps it. An `Object` or a `ResultSet` there
   got the driver's `ResultSet`, already closed. Declare it a `List` of the child rows' type, or leave it out of the
   row type.
8. A mock describes the routine with the settings of the application's proxy, not with the defaults. A test that wrote
   its stubs in the routine's order where the application binds by name, to have them match, writes them as the
   application calls the method; and `mocks.mock(Class)` with `@EnablePlsqlMocks`, where the context has two beans of
   the interface with different settings, is refused: mock the bean the test stubs, `mocks.mock(bean)`, or give its
   settings, `mocks.mock(Type.class, settings)`.
9. A cursor's column that is a collection, a nested table or a `VARRAY`, is refused before any row whatever the
   property's type. An `Object` there got the driver's `oracle.sql.ARRAY`. Select its elements as rows of their own,
   with `TABLE()` and their parent's key, or leave the column out of the row type.
10. An Oracle JDBC driver older than 19 is refused when a proxy is created, and on each connection, by a call,
   `validate` and `PlsqlMocks.begin`, with a message that names the version found and the drivers to use
   ([#400](https://github.com/rponte/penitent/issues/400)). It was never supported, and measured with `ojdbc8`
   12.2.0.1 it failed on every cursor, every JSON value and the mocks' `verify`, and read an `INDEX BY` and a `CHAR`
   output back as nulls, without an error. Use driver 19 or 21 on Oracle 12.2 or 18c, and any of 19, 21 or 23 from 19c
   on.

### Added

- Oracle Database 12.2, the core and `penitent-test` alike ([#256](https://github.com/rponte/penitent/issues/256)). Each
  pull request runs the whole suite there, on images built from Oracle's own binaries (`docker/oracle-12.2`): in
  `AL32UTF8` with `ojdbc8` of driver 19, which Oracle lists for 12.2, and with `ojdbc17` of driver 23, which passes it
  without Oracle's support; and in `WE8DEC`, a character set that is not Unicode. On demand, as before a release,
  CI-legacy runs it with every artifact of drivers 19, 21 and 23, in both
  ([#445](https://github.com/rponte/penitent/issues/445)). What it took is under Fixed, in the entries "On Oracle 12.2";
  what differs there is in [Database versions](docs/compatibility.md#database-versions), and one more under Known
  issues. Oracle 18c and 12.1 are not measured.
- A cursor's column that is itself a cursor, from a `CURSOR(...)` expression, is read into a `List` property of a
  record or a JavaBean, each child row mapped as a cursor's rows are, at any depth, of a routine's return value, an
  `OUT` or a block's ([#121](https://github.com/rponte/penitent/issues/121)). Each child is read while its row is
  current and closed once read, and the cursor's fetch size is bounded as for a cursor column no property reads, so
  1200 rows read with `OPEN_CURSORS` at 50. A row without children has an empty list. Each child costs about a round
  trip: [A column that is a cursor](docs/types.md#a-column-that-is-a-cursor) says when to prefer a cursor of its own
  or `JSON_ARRAYAGG`.
- `PlsqlFeature` and `PlsqlSettings.withFeature(feature, enabled)`, for behaviors an application turns on or off with a
  boolean, each with its own default; `penitent.features.*` in the starter. The first one,
  `FOLLOW_SYNONYMS_ON_ERROR`, on by default, follows the synonyms of a name that is not found to say where they point.
  Off, a name that is not found fails with the generic message and a hint, with no query of `ALL_SYNONYMS`, which costs
  about 60 ms per failing name on 21c; by calls, `validate` and stubs alike
  ([#394](https://github.com/rponte/penitent/issues/394)).
- A `@PlsqlBlock` method takes `PlsqlOut` parameters, for outputs besides `:result`, or instead of it in a `void`
  method. Each one has a single bind position: an empty `PlsqlOut` is an `OUT`, and one made with `PlsqlOut.of(value)`
  an `IN OUT`, which sends its value at the same placeholder. It takes every type `:result` does, with `@PlsqlType` for
  a composite or a collection: a cursor that the block opens with `OPEN :name FOR`, or that
  `@PlsqlType("SYS_REFCURSOR")` names, and an `INDEX BY` are read only. A placeholder of a `PlsqlOut` used more than
  once is refused, by `validate` and before the first call: the driver cannot bind one name twice. If the call fails,
  every `PlsqlOut` keeps its value. Before, a block refused every `PlsqlOut`
  ([#356](https://github.com/rponte/penitent/issues/356)).

### Changed

- The refusal of a cursor whose nested cursor columns, `CURSOR(...)`, ran the session out of cursors, `ORA-01000`,
  says how many rows the cursor fetches at a time and so about how many nested cursors were open at once, and adds
  fetching fewer rows, a lower `oracle.jdbc.defaultRowPrefetch`, as a way out. Before, it said only how many rows were
  read, often 0, since a fetch size large against `OPEN_CURSORS` fails at the first fetch
  ([#407](https://github.com/rponte/penitent/issues/407)).
- A routine's cursor parameter, `IN` or `IN OUT`, weak or strong, is refused by `validate` and before the first call,
  whatever the Java type, a stub of `penitent-test` included: Penitent reads a cursor whole and never sends one. The
  message points to a `@PlsqlBlock` that opens the cursor, over a query or over rows sent as a `TABLE OF` collection.
  Before, it passed `validate` and failed at the call with the driver's error (`ORA-17004`, `ORA-17012`,
  `ORA-17018`). A block's parameter named `@PlsqlType("SYS_REFCURSOR")` is refused as a cursor, rather than as a
  composite type ([#358](https://github.com/rponte/penitent/issues/358)). Sending rows by value is
  [#364](https://github.com/rponte/penitent/issues/364).
- A `@PlsqlBlock` parameter that no placeholder uses, outside comments and string literals, is refused, by `validate`
  and before the first call, as a placeholder that matches no parameter is: its value was left out of the call without
  a word. `@PlsqlTransient` on the parameter says the block is meant to leave it out, as one it does not use yet; its
  type is then not checked. `@PlsqlTransient` on a parameter the block uses, with another of the library's
  annotations, or on a routine's parameter is refused ([#352](https://github.com/rponte/penitent/issues/352)).
- Describing a package, or standalone routines, reads their arguments by the object's number, which resolving the
  name already gave, instead of by the owner and the name ([#378](https://github.com/rponte/penitent/issues/378)). In
  a PDB, `ALL_ARGUMENTS` by the owner and the name read every object of the owner and the whole of `ARGUMENT$`
  whenever Oracle's result cache did not hold the answer: about 7,800 buffer gets and 50 ms per package against a
  dictionary of an ERP's size. By the number, it reads only that object's rows, about 70 buffer gets, whatever the
  result cache holds. Validating 500 interfaces one after another, on 23ai, went from about 24 s to 3.2 s, and from
  28–37 s to 9 s with the result cache empty, as after the database starts. Same queries, same round trips.

### Fixed

- A cursor's column that is a collection, a nested table or a `VARRAY`, is refused before any row, whatever the
  property's type, in every place a cursor is read, naming the property, the column and the collection's type, with
  `TABLE()` as the way out ([#409](https://github.com/rponte/penitent/issues/409)). An `Object` got the driver's
  `oracle.sql.ARRAY`, a JDBC resource, another type was refused naming a JDK proxy, and a `List` was refused only at
  the first row, so a cursor of no rows passed. Reading it into a `List` is
  [#408](https://github.com/rponte/penitent/issues/408).
- A stub that gives rows to a cursor, returned or set as an `OUT`, with `thenReturn` or `out(...)`, is refused at the
  stub naming the routine and the parameter, saying that a stub cannot write a cursor yet
  ([#63](https://github.com/rponte/penitent/issues/63)) and what it can do instead: leave it `NULL`, read as an empty
  list, or raise an error. It failed with an internal `IllegalStateException` naming a JDK class,
  `ImmutableCollections$List12` ([#421](https://github.com/rponte/penitent/issues/421)).
- A cursor with a nested cursor column, `CURSOR(...)`, that no property maps no longer fails with `ORA-01000` past
  about `OPEN_CURSORS` rows, 30 with Oracle's default of 50. The database opens each row's nested cursor, read or not,
  and holds it until it is closed: Penitent now closes each one as the row is read, and turns driver 23's fetch size
  tuning off for that cursor alone, which held them even closed against 21c, 23ai and 26ai. An `ORA-01000` while
  reading such a cursor all the same is refused naming the columns and the way out
  ([#401](https://github.com/rponte/penitent/issues/401)). Such a cursor's rows come at the connection's fetch size,
  10 by default, rather than the driver's tuned 250: what that costs is in
  [A column that is a cursor](docs/types.md#a-column-that-is-a-cursor)
  ([#403](https://github.com/rponte/penitent/issues/403)).
- A mock binds and converts as the application's proxy does, with the bind and the converters of the
  `PlsqlSettings` it was created with: `mocks.mock(instance)` takes the instance's, the new
  `mocks.mock(Class, settings)` the ones given, and `mocks.mock(Class)` with `@EnablePlsqlMocks` those of the context's
  bean of the interface, or of its `PlsqlSettings` bean. A mock took the defaults, so a call bound by name matched no
  stub, or answered with the stub of another call, and a converter of the settings was missing
  ([#395](https://github.com/rponte/penitent/issues/395)).
- `penitent-test`: a stub writes the national text of a composite, an `NVARCHAR2`, `NCHAR` or `NCLOB` attribute of an
  object type, field of a RECORD or `%ROWTYPE`, or element of a collection, as a national literal
  ([#397](https://github.com/rponte/penitent/issues/397)). Written as a plain one, it went through the database's
  character set first, which, if not Unicode, turned what it cannot hold into a replacement character: in WE8DEC,
  `'日本'` became `'¿¿'`, so that no stub matched it, `verify` counted two such values as one, and a stub returned
  it altered. A national parameter alone already went as a national literal.
- Oracle's `XMLTYPE`, which Penitent does not carry yet ([#122](https://github.com/rponte/penitent/issues/122)), is
  refused clearly in every place, naming where it is and how to get the document's text
  ([#386](https://github.com/rponte/penitent/issues/386)):
  - a routine's parameter, `IN`, `OUT` or `IN OUT`, or its return value, by `validate` and before the first call. It
    passed `validate`, and failed in the database with `PLS-00306` or `PLS-00382`;
  - an OBJECT's attribute, a RECORD's field and a collection's element, by `validate` and before the first call, where
    they were refused as a type of `SYS` that does not exist;
  - a cursor's column, of a routine or a block, before any row is read. It failed with `NoClassDefFoundError`, a JVM
    `Error`, or, with Oracle's XML jars on the classpath, came back as the `toString()` of an `oracle.xdb.XMLType`,
    without a word;
  - an `XMLTYPE` attribute left out with `@PlsqlIgnoreAttributes`, read without Oracle's XML jars, where the driver
    failed with `ORA-17001`: it reads every attribute, the ignored ones too. Sent, it goes `NULL`, as before.
- A name behind a database link, a synonym of an object of another database or a name with `@link` in
  `@PlsqlPackage` or `@PlsqlRoutine`, is refused before the call and by `validate`, saying where it points and that
  Penitent does not follow a link, with a `@PlsqlBlock` as the way out
  ([#75](https://github.com/rponte/penitent/issues/75)). It failed as if the name were not there. A block's
  `@PlsqlType` through such a synonym too. Calling through the link is
  [#391](https://github.com/rponte/penitent/issues/391).
- A synonym of this database that leads to nothing a call can use, to a name that is not there, to another kind of
  object, to an object not granted, or into a cycle of synonyms, is refused saying where it leads, by the call,
  `validate` and a stub ([#75](https://github.com/rponte/penitent/issues/75)). It failed as if the synonym were not
  there, "does not exist or is not visible to this user", naming the synonym. A name that is not a synonym fails as
  before.
- A cursor's column that is itself a cursor, from a `CURSOR(...)` expression, into any other type than a `List`, is
  refused before any row is read, naming the column, in a record, a JavaBean or a one-column cursor, of a routine or a
  block
  ([#389](https://github.com/rponte/penitent/issues/389)). An `Object` or a `ResultSet` got the driver's `ResultSet`,
  closed by the time the call returned, without a word, and any other type was refused naming a JDK proxy.
- A `@PlsqlBlock` that writes into an input's placeholder, one that is not a `PlsqlOut`, is refused by `validate` and
  before the first call. An input is bound `IN` only, and each occurrence is a bind of its own: an assignment, as in
  `:x := :x + 1`, an `INTO` target and an `OUT` bind of `EXECUTE IMMEDIATE` reached neither the caller nor a later
  `:x`, without a word, and a field or an element written failed with `ORA-06530` or `ORA-06531`. The refusal points
  to a `PlsqlOut` or a variable of the block. An input handed to a routine, which it may only feed, is not refused
  ([#372](https://github.com/rponte/penitent/issues/372)).
- A `@PlsqlBlock` that reaches into an output's placeholder, a `PlsqlOut` or `:result`, with a field, an attribute or
  an element, as in `:v.origin := 'SP'`, is refused by `validate` and before the first call: Oracle does not carry it
  back. A RECORD's or a `%ROWTYPE`'s field written, assigned, selected into or handed to a routine's `OUT`, came back
  `null` without a word; an OBJECT's attribute and an element failed in the database, with `ORA-06530` and
  `ORA-06531`, and a read with `ORA-17021`. The refusal points to the output assigned whole or handed to a routine.
  What Oracle does carry back is not refused: a method called as a statement of its own, as `:v.extend;` or a member
  procedure, and a field of an element, as `:v(1).street := 'x'`
  ([#370](https://github.com/rponte/penitent/issues/370)).
- A RECORD or `%ROWTYPE` field, or a RECORD element of a collection, sent `null` lost whatever the routine wrote
  into it field by field, without an error: sent as a `null` attribute, it reached PL/SQL marked null in a way the
  code cannot see, and Java read the field back `null`. It goes as a RECORD of `NULL` fields, at any depth, which is
  what PL/SQL makes of `NULL` assigned to a record, in a routine, a block and a stub of `penitent-test`; an OBJECT and
  a collection field stay `NULL`. A RECORD sent `null` at the top did not have it, and goes as before
  ([#368](https://github.com/rponte/penitent/issues/368)).
- A package RECORD with a field of a table's or a view's `%ROWTYPE` is read and sent, in a routine, a block and a stub
  of `penitent-test`, its field as the table's columns. Before, `validate` and every call refused it with "could not
  find type `TABLE%ROWTYPE`", as if the table did not exist. A field of a cursor's `%ROWTYPE`, which the driver cannot
  describe, is refused by `validate` and before the first call, naming the field; before, it passed `validate` and the
  call failed with `ORA-17060` ([#349](https://github.com/rponte/penitent/issues/349)).
- A `@PlsqlBlock` that names an `INDEX BY` with `@PlsqlType` on a parameter is refused, by `validate` and before the
  first call, as a routine's `INDEX BY` parameter is: the driver writes it starting at index 0, and its values arrived
  shifted, without a word. The refusal, and a routine's, point to a `TABLE OF` that the block copies into the
  `INDEX BY`. A block also refuses, as a routine does, an `INDEX BY VARCHAR2` read or sent, whose keys JDBC does not
  carry, and an `INDEX BY` read into `List<ZonedDateTime>`, which the driver read as `null`: before, both were read
  without a word ([#359](https://github.com/rponte/penitent/issues/359)).
- `validate` checks the Oracle types a `@PlsqlBlock` names, in `resultType` and in `@PlsqlType` on a parameter or on a
  class, as the block's first call does, and refuses with the same message a type that does not exist or does not fit
  the Java type. Before, they surfaced only on the first call, and some not even then while the value was `null`: a
  composite read into an `Optional` was not checked all the way down; a composite type on a `String`, a collection type
  on a record, and a collection of scalars on a `List` of records passed. A `PlsqlJson` in a block without Oracle's
  `JSON` type, a `List` without `@PlsqlType` and a converter of a collection's elements are refused by `validate` too
  ([#338](https://github.com/rponte/penitent/issues/338)).
- On Oracle 12.2, every call and every `validate` failed with `ORA-00904: "A"."TYPE_OBJECT_TYPE": invalid
  identifier`: the query of a routine's signature read a column that `ALL_ARGUMENTS` has only from 18c on, to tell a
  type named through a synonym. Before 18c, the name is looked up among the synonyms in `ALL_OBJECTS` instead; from
  18c on, the query is the same as before ([#339](https://github.com/rponte/penitent/issues/339)).
- On Oracle 12.2, a `%ROWTYPE` parameter, return value, `OUT` or `IN OUT` failed with a `NullPointerException`: before
  18c, `ALL_ARGUMENTS` does not record of which table, view or cursor it is, only its fields. It is now bound as the
  `%ROWTYPE` of a table or view the package depends on whose columns are those fields, which makes the same call, since
  Oracle binds a RECORD by its shape; of two or more such tables, the first by owner and name, which makes the same call
  too, so that `penitent-test` gives them one `%ROWTYPE` package there, and logs and messages name that table; this
  costs two more dictionary queries, once per proxy, on such a database only. Without such a table, as for a cursor's
  `%ROWTYPE`, the call and `validate` refuse it with a `PlsqlMappingException` that says to declare a RECORD or an
  OBJECT type instead ([#340](https://github.com/rponte/penitent/issues/340),
  [#351](https://github.com/rponte/penitent/issues/351)).
- A cursor's `%ROWTYPE` (`pkg.cursor_name%ROWTYPE`) as a parameter, a return value, an `OUT` or an `IN OUT` failed on
  every version, naming a RECORD `PKG.CURSOR_NAME` that does not exist, and a RECORD's field of one was refused
  ([#349](https://github.com/rponte/penitent/issues/349)). It is bound as `"SCHEMA".PKG.CURSOR_NAME%ROWTYPE`, the name
  the dictionary lists its row by, which drivers 19, 21 and 23 take both ways, and read as the cursor's columns, in a
  routine and a stub of `penitent-test`, which returns one, sets one as `OUT` and matches one by value. On Oracle 12.2,
  whose dictionary names neither the cursor of such an argument nor its columns (`ATTR_1`, `ATTR_2`...), it is found by
  its shape among the package's own cursors, after the tables of [#351](https://github.com/rponte/penitent/issues/351),
  its columns named as `ALL_ARGUMENTS` lists the fields of the arguments of its shape, an argument or a RECORD's field
  at any depth, so that a RECORD's field of one is taken too when a routine of its package takes or returns the RECORD;
  one of another package is found as [#382](https://github.com/rponte/penitent/issues/382) says, and a RECORD that only
  a block names is refused there with a clear error, by `validate` and before the call. On 12.2, these reads of
  `ALL_ARGUMENTS`, and [#351](https://github.com/rponte/penitent/issues/351)'s, go by the package's object id, as the
  signatures' do since [#354](https://github.com/rponte/penitent/issues/354), in a fifth of the buffer gets or less,
  measured on a small schema, and the tables are read for them only when two arguments of the cursor's shape name its
  columns otherwise ([#350](https://github.com/rponte/penitent/issues/350)).
- `penitent-test` on Oracle 12.2: a `%ROWTYPE` argument matched by value, with `eq()`, `eqIgnoringFields()` or a
  plain value, was refused as matchable with `any()` only, and `isNull()` for one was not refused as a record's is:
  the mocks tell a `%ROWTYPE` by the `PLS_TYPE` that the dictionary gives it from 18c on, empty on 12.2. The table of
  the same columns that the core names for it is now described as 18c's, so it is matched as there, through a table
  of the same columns too ([#351](https://github.com/rponte/penitent/issues/351)).
- `penitent-test` on Oracle 12.2: every mocked body failed to compile with `ORA-40449`, since `JSON_ARRAY ... RETURNING
  CLOB` exists from 18c on. The recorded calls, and the JSON of an object type, a record or a collection matched by
  value, are now written by the library itself, in PL/SQL, the same text `JSON_ARRAY` writes from 19c on, whatever the
  session's NLS, so nothing changes on 19c and later. On every version, this also writes a `CLOB` over 32,767 characters
  in a composite, where `JSON_OBJECT_T` failed with `ORA-06502` before 19c, and keeps a date from 1 to 99 BC away from
  the database's JSON functions, which on 12.2 and 18c kill the session's server process
  ([#343](https://github.com/rponte/penitent/issues/343)).
- `penitent-test` on Oracle 12.2 and 18c: `verify` failed to read the recorded calls, with `ORA-00907`, `ORA-40449` or
  `ORA-40444`, since `JSON_VALUE ... RETURNING` lacks a date with its time, the intervals, `BINARY_DOUBLE` and, on 12.2,
  `CLOB`; and on 12.2 it read a negative offset as positive, so a time zone could match the wrong calls. Each argument
  is now read as text and converted with `TO_DATE`, `TO_TIMESTAMP_TZ`, `TO_DSINTERVAL` and the like, in the formats the
  recording writes; text, bytes and booleans are compared in Java, at any length, where on 12.2 `JSON_VALUE` gave `NULL`
  for one over 4,000 bytes. The same on every version ([#348](https://github.com/rponte/penitent/issues/348)).
- `penitent-test` on Oracle 12.2: `verify` of an object type, a record or a collection matched by value failed with
  `ORA-00920`, and that of a `PlsqlJson` in a `VARCHAR2` or a `CLOB` with `ORA-40449`, and a stub matching such a
  `PlsqlJson` did not compile, since `JSON_EQUAL` exists from 18c on. Documents are now compared by a function of the
  library, in a stub and in `verify` alike, on every version, as `JSON_EQUAL` compares them, lax syntax included; a
  composite in `verify` is compared as the stub compares it, as the text its writer wrote. On a database whose character
  set is not Unicode, `eqIgnoringFields` failed on 12.2 with `ORA-40441` for a text beyond ASCII: the JSON is now read
  and written as its AL32UTF8 bytes ([#345](https://github.com/rponte/penitent/issues/345)). Before 18c, a document's
  strings are compared by their UTF-8 bytes: on 12.2 in `AL32UTF8`, Oracle read a string past 512 characters whose start
  is ASCII as empty, without an error, so that any two such strings were the same
  ([#381](https://github.com/rponte/penitent/issues/381)).
- On Oracle 12.2, a method's first call took over a second with a dictionary of an ERP's size, in a session that
  compares in binary: Oracle did not push the list of routine names into the container database's view `ALL_ARGUMENTS`,
  and read every argument of the database through parallel servers, to keep a few. Before 18c, the names now go as one
  collection, and the dictionary queries read the views serially. With the object's number that `NAME_RESOLVE` gives
  ([#378](https://github.com/rponte/penitent/issues/378)), 12.2 reads a package, or a single standalone routine, alone;
  several standalone routines are read by their names there, as 12.2 does not push a list of numbers either. Measured
  with `DictionaryReport` on 12.2, the first call of a scalar went from 1,186 to 3.8 ms in binary, and from 281 to 4.5
  ms linguistically; `validate` of 30 methods of a package takes 20 to 27 ms, and of 30 standalone routines 115 to 120
  ms, where it took up to 4 s ([#354](https://github.com/rponte/penitent/issues/354)).
- On Oracle 12.2, the first call of a routine that takes a `RECORD` or a `%ROWTYPE`, and `validate`, read the tables
  its package depends on through `ALL_SYNONYMS`, which 12.2 builds whole before it filters: about 42,000 buffer gets in
  a session that compares in binary, and about 660,000 in one that compares linguistically, 41 s on an emulated
  database, whether the package depends on a synonym or not. The synonyms are now resolved by `NAME_RESOLVE`, under
  1,000 buffer gets in all, and a table's `%ROWTYPE` through a synonym of a synonym, which was refused there, is bound
  ([#414](https://github.com/rponte/penitent/issues/414)).
- On Oracle 12.2, in a session that compares linguistically, a name that was not found, followed through its synonyms
  with `FOLLOW_SYNONYMS_ON_ERROR`, read about 660,000 blocks of `ALL_SYNONYMS` per synonym, 1.3 million for a synonym
  of a name that is not there, on every call. Before 19c, that query is now read with `NLS_COMP` and `NLS_SORT` in
  binary, about 42,000 blocks, in one round trip that puts the session's own values back, after the read and when it
  fails; `ALTER SESSION` commits nothing ([#415](https://github.com/rponte/penitent/issues/415)).
- On Oracle 12.2, in a session that compares linguistically, the first call of a routine taking a `%ROWTYPE` whose table
  the dictionary does not name read the tables its spec depends on in about 25 ms with an ERP's dictionary, where a
  session in binary took 13. Before 19c, that query is now read in binary, as
  [#415](https://github.com/rponte/penitent/issues/415) reads `ALL_SYNONYMS`. It runs in one round trip that puts the
  session's own `NLS_COMP` and `NLS_SORT` back once the cursor is open, and when opening it fails. Measured on 12.2, the
  cursor keeps comparing in binary while its rows are read after that, with the same rows; the first call there takes
  about 12 ms less. It costs one round trip more, in a session that compares in binary too, as a block's cursor brings
  no rows with it; its rows come 100 at a time, as a query's do ([#430](https://github.com/rponte/penitent/issues/430)).
- On Oracle 12.2, the first call of a routine whose package takes a table's `%ROWTYPE` read the package's cursors too,
  about 32,000 buffer gets, even when a table fit every such argument or the package had no cursor. The cursors are now
  read only for an argument that no table fits: one query less for a `%ROWTYPE` or a RECORD of such a package
  ([#393](https://github.com/rponte/penitent/issues/393)).
- On Oracle 12.2, reading a package's types, a `RECORD`'s fields, a collection's element, a type's typecode and a
  cursor's `%ROWTYPE`, read the whole of the dictionary's `TYPE$` or `COLLECTION$`, which no index reaches by package:
  5,000 to 7,900 buffer gets a query on the test image, growing with every type of the database. Before 18c, these
  queries now read them through the indexes that hold the package's number, with the same rows: under 250 buffer gets
  a query, in a session that compares in binary and in one that compares linguistically. Measured with
  `DictionaryReport` on 12.2, with a dictionary of an ERP's size, a RECORD's fields went from 7,900 to 320 buffer gets
  in binary and from 14,400 to 340 linguistically; the first call of a routine with a RECORD from 15.3 to 5.5 ms and
  from 23.0 to 8.2 ms at the median, and `validate` of 30 methods of a package from 16.0 to 5.7 ms and from 24.2 to
  9.1 ms ([#360](https://github.com/rponte/penitent/issues/360)).
- On Oracle 12.2, a `%ROWTYPE` argument whose table or cursor the dictionary does not name was bound as the first table
  or cursor of the same bare types, without their precision, scale or length
  ([#350](https://github.com/rponte/penitent/issues/350), [#351](https://github.com/rponte/penitent/issues/351)). The
  driver passes a RECORD by position, in the precision of the type it is bound as, so one of another precision read
  first changed values without an error. Measured on 12.2, in a routine and a stub of `penitent-test`:
  - a `NUMBER(10,2)` came back as an integer;
  - a `TIMESTAMP(6)` and an `INTERVAL DAY TO SECOND(6)` lost their fraction of a second;
  - a `CHAR(5)` came back padded to 10;
  - values the routine takes were refused, as 1.55 for a `NUMBER(10)` or 150 years for a `YEAR(2)`.

  A `TIMESTAMP WITH TIME ZONE` or `WITH LOCAL TIME ZONE` was never found, as `ALL_PLSQL_TYPE_ATTRS` spells it
  otherwise. The types now compare in full, as each view of the dictionary spells them, and only a table or a cursor
  of exactly the argument's types is taken.
  - **A `NUMBER` without a precision:** a cursor's column of an expression or of a table's `INTEGER` is one, and holds
    any number in the cursor's `%ROWTYPE`, measured on 12.2, as the dictionary says.
  - **A cursor's `FLOAT`:** the dictionary does not give its precision, and one of another precision would lose
    digits, so it is refused, by `validate` and before the call, rather than possibly bound as the wrong one.

  From 18c on, the dictionary names the argument's table or cursor, and nothing changes
  ([#429](https://github.com/rponte/penitent/issues/429)).
- On Oracle 12.2, a cursor's `%ROWTYPE` of another package (`other_pkg.cursor_name%ROWTYPE`) as a parameter, a return
  value, an `OUT` or an `IN OUT` was refused, as the dictionary names neither that package nor its cursor there. It is
  now found among the cursors of the packages the spec depends on, which `ALL_DEPENDENCIES` lists, directly or through a
  synonym, of another schema too, with exactly the argument's types
  ([#429](https://github.com/rponte/penitent/issues/429)). Its columns are named as the argument's fields, which
  `ALL_ARGUMENTS` lists, in a routine and in a stub of `penitent-test`, which returns one, sets one as `OUT` and matches
  one by value. A cursor of a package the user cannot see is still refused, by `validate` and before the call.
  - **Cost:** only for an argument that no table and no cursor of its own package fits, which was refused before. One
    query lists the packages the spec depends on, by its object id in `PUBLIC_DEPENDENCY`, about 55 buffer gets. Another
    reads the cursors of all of them, through [#360](https://github.com/rponte/penitent/issues/360)'s indexes, about 670
    a package. Measured on 12.2 with an ERP's dictionary, the first call of such a routine took 25, 32 and 64 ms with 1,
    5 and 20 packages in binary, and 42, 81 and 193 ms in a session that compares linguistically. `SYS`'s packages, as
    `STANDARD`, are left out. The other `%ROWTYPE` arguments read the dictionary as before.
  - From 18c on, the dictionary names the package and the cursor, and nothing changes
    ([#382](https://github.com/rponte/penitent/issues/382)).
- `penitent-test` on Oracle 12.2: a stub that returned a `RECORD` of a package, a `%ROWTYPE` or an `INDEX BY`, set one
  as an `OUT`, or matched one by value, did not compile, with `PLS-00222` or `PLS-00306`, since their qualified
  expressions exist from 18c on. Below 18c, such a value is now written by builders named as the types, in a package the
  mocks compile in the test's edition for each package of types, as Oracle documents giving a record its value before
  18c; a `NULL` field, a `NULL` element and an empty `INDEX BY` as from 18c on. From 18c on, the PL/SQL written is the
  same as before ([#344](https://github.com/rponte/penitent/issues/344)).
- `penitent-test` on Oracle 12.2: a session the pool kept from one test to the next, which had called a package that
  keeps state, failed its next call of it with `ORA-04068`, in the next test's edition or in the default one, the
  stubs made before the test acted. Before 18c, the session's package state is now reset whenever the mocks change its
  edition, as Oracle documents that the change discards it ([#388](https://github.com/rponte/penitent/issues/388)).
- On Oracle 12.2, an `@PlsqlSchema` interface with a routine this user sees, through `DEBUG`, but may not execute
  failed every call of every method with `ORA-01031`: 12.2's `NAME_RESOLVE` gives it where 18c and later give
  `ORA-06564`, and it was read as a failure of the dictionary. It is now that routine's own `PlsqlMappingException`,
  "does not exist or is not visible to this user", and the interface's other routines are called, as on every other
  version. Measured never to come for a routine the user may execute; an `ORA-01031` a routine raises stays its own
  ([#341](https://github.com/rponte/penitent/issues/341)).
- On Oracle 12.2, a RECORD's `LONG` field past 100 bytes, read, failed with `ORA-00600` on the server, which closed the
  connection, and sent, with `ORA-17072` in the driver. Before 18c it is refused, by `validate` and before the call,
  naming a `VARCHAR2(32767)` or a `CLOB`; a collection of `LONG` works there
  ([#341](https://github.com/rponte/penitent/issues/341)).

### Known issues

- A RECORD's field declared `NOT NULL`, sent `null` from Java, goes in without an error on every version: neither the
  driver nor the database checks it. On Oracle 12.2, a routine compiled at the default `PLSQL_OPTIMIZE_LEVEL` then
  reads it as not null: `IS NULL` is false and `NVL` gives NULL. Fill the field, or recompile the unit that reads it
  with `PLSQL_OPTIMIZE_LEVEL = 0`, as
  [Compatibility](docs/compatibility.md#a-null-in-a-records-not-null-field-refused) shows. Penitent
  will refuse it in 0.38.0 ([#436](https://github.com/rponte/penitent/issues/436)).

## [0.36.0]

`PlsqlJson` holds a JSON document as a value, equal by the document and not by its text, and binds to Oracle's `JSON`,
a `VARCHAR2` or a `CLOB`. In `penitent-test`, an object type, a record, a `%ROWTYPE` or a collection is matched by value
in a stub and in `verify`, as a scalar is, and `eqIgnoringFields` leaves out what a test cannot predict, such as an ID
from a sequence. The mocks say more when something goes wrong: a call no stub matches lists the stubs it was compared
with, an `ORA-04068` after a stub made too late says which stub recompiled the package, and a stub refused leaves the
package as it was. `@PlsqlType` on a parameter chooses between overloads that differ only in a collection or a
composite, and every annotation is checked, never ignored. `SpringPlsqlTransactions` keeps the blocks of an application
that moves to Spring. The build measures Oracle AI Database 26ai on the Autonomous Database, over TLS.

### Upgrading from 0.35.0

1. `@PlsqlParam` on a routine bound by position, which had no effect, must name the parameter at its position, or the
   method is refused at its first call and in `validate`. `@PlsqlType` on a routine's parameter must name the
   argument's type. Fix the name, or remove the annotation.
2. With `penitent.validation.enabled`, the starter also validates the interfaces created by hand as beans, with
   `SpringPlsqlPackages.create`. One that does not match the database now stops the application at startup, where it
   failed on its first call.
3. A block's composite `:result` takes its type from `@PlsqlType` on its class; with `resultType` too, the two must
   agree. A `Map` in a `@PlsqlBlock` is refused before the call unless a converter says what it is: send a `String`
   with the JSON text, or a `PlsqlJson`. Both failed in the database before.
4. `penitent-test`: the message of a call no stub matches changed: it lists the stubs, and shows the arguments as
   written. A test that checks its text needs the new one. The mocks' schema stays at version 2, and
   `penitent-mock-admin.sql` did not change, so there is nothing to apply again.

### Added

- `PlsqlJson`, in `io.github.rponte.penitent.json`, a JSON document as a value, read as `text()`, `map()`, `list()`,
  `value()` or `value(type)`, a number converted exactly, and equal by the document, not by its text. In a routine,
  it binds to Oracle's `JSON`, with every driver, and to a `VARCHAR2` or a `CLOB`, as JSON lives on 19c, whose text
  read back is checked as JSON; given versions for `JSON` and `VARCHAR2`, it picks `JSON`. In a `@PlsqlBlock`, it is
  always Oracle's `JSON` type, refused before the call on 19c and with driver 19
  ([#136](https://github.com/rponte/penitent/issues/136)).
- In `penitent-test`, an argument of an object type, a record of a package, a `%ROWTYPE`, or a nested table or a
  `VARRAY` of the schema or of a package is matched by value, with `eq` and `isNull()`, in a stub and in `verify`, from
  the application's own classes, as a scalar is: every attribute, nested ones included, `NULL` matching `NULL`, a
  collection element by element and in order, an empty one apart from a `NULL` one. The mocks write each type as JSON,
  by a function they compile in the test's edition, the same for the argument and the value given, so two values the
  database holds as equal match, `5.5` and `5.50`, an instant at two offsets. A failed `verify` shows each recorded
  value by its attributes, where it showed `(not recorded)`. `isNull()` for a record, never `NULL` in PL/SQL, is
  refused. A class with `@PlsqlIgnoreAttributes` is compared but for the attributes it ignores, at any depth; an
  `IN OUT` of a composite, an object type that is not
  `FINAL` and a type with an attribute the mocks do not write are still matched with `any()` only
  ([#259](https://github.com/rponte/penitent/issues/259), [#322](https://github.com/rponte/penitent/issues/322)).
- In `penitent-test`, `eqIgnoringFields(value, fields...)` matches an object type, a record, a `%ROWTYPE` or a
  collection of them by value but for the Java fields named, in a stub and in `verify`: what the PL/SQL under test
  fills and a test cannot predict, as an ID from a sequence or the moment of the call. Fields are named as AssertJ's
  recursive comparison names them, nested with a dot and through a collection to each element; one that does not
  exist is refused, not ignored as Mockito's `refEq` does ([#322](https://github.com/rponte/penitent/issues/322)).
- In `penitent-test`, a `PlsqlJson` as a stub's value, an `OUT` and an `IN OUT`, and as an argument matched by
  document, in a stub and in `verify`: in Oracle's `JSON`, as a `String` or a `Map` is, and in a `VARCHAR2` or a
  `CLOB`, where a `String` matches by text, as does a value whose converter's database type is `PlsqlJson`. `verify` refuses a `PlsqlJson` in an `NVARCHAR2` or an `NCLOB`
  ([#325](https://github.com/rponte/penitent/issues/325)).
- `SpringPlsqlTransactions.of(dataSource[, settings])` in `penitent-spring`, and a `PlsqlTransactions` bean in the
  starter, for the blocks of an application that moves to Spring's transactions a piece at a time: the core's block,
  with every refusal, whose failed commit or unobtainable connection arrives as Spring's `DataAccessException`, as from
  the interfaces next to it. The starter's bean uses their `DataSource` and `PlsqlSettings`; one of the application
  replaces it ([#245](https://github.com/rponte/penitent/issues/245)).
- For development, `DictionaryReport`, in `penitent-core`'s integration tests, measures describing routines against a
  dictionary of an ERP's size, which it builds first, and which the test database's is not: the first call of a
  method and `validate`, in a session that compares in binary and in one that compares linguistically, and each
  dictionary query's plan hash, time and buffer gets from the shared pool. Given an earlier run's table, such as
  `main`'s, it also compares the two, with what changed in bold. It runs only when asked, on any database of the
  matrix, and `CONTRIBUTING.md` says when ([#262](https://github.com/rponte/penitent/issues/262)).
- For development, `ValidationAtScaleReport`, in `penitent-core`'s integration tests, validates hundreds of
  interfaces at once against `DictionaryReport`'s dictionary, as validation at startup does: one after another, as
  `PlsqlPackagesValidator` does, and on threads, with each dictionary query's buffer gets and disk reads. It runs only
  when asked, and `CONTRIBUTING.md` says when ([#377](https://github.com/rponte/penitent/issues/377)).
- `@PlsqlType` on a routine's parameter, or on a `PlsqlOut`'s, names its argument's Oracle type, as on a block, and
  so chooses between versions that differ only in a collection or a composite, as `DBMS_OUTPUT.GET_LINES`'s package
  `TABLE` and SQL `VARRAY`. On a routine that is not overloaded, a type that is not the argument's is refused
  ([#285](https://github.com/rponte/penitent/issues/285)).

### Changed

- In `penitent-test`, the `ORA-04068` of a call after a stub was made, or a script applied, in a session that had
  already used the package says so: which stub or script recompiled it, that Oracle discarded the package's state in
  that session, and to make the stubs before the test acts. Its code, SQL state and original, as the cause, are kept,
  through Penitent, plain JDBC and `JdbcTemplate`, and any other `ORA-04068` goes through as it was. The call is not
  run again, which would hide the state lost; only a package with state is affected
  ([#57](https://github.com/rponte/penitent/issues/57)).
- In `penitent-test`, a call no stub matches shows, in its `ORA-20999`, the stubs it was compared with, the last
  first, as Mockito's strict stubs do: a value as an argument is shown, beside `any()`, `isNull()` and
  `eqIgnoringFields(...)`. The arguments are shown as written, an object type or a JSON document as itself rather than
  as `{"v": ...}`, the form `verify` records, and national text as text rather than as the hexadecimal of its bytes; a
  long argument is cut at 1,000 bytes, where it was cut at 1,500 characters
  ([#320](https://github.com/rponte/penitent/issues/320)).
- In `penitent-test`, a stub whose value is too large for Oracle to compile, as a collection of 20,000 object types,
  which goes beyond the instance's `PGA_AGGREGATE_LIMIT` (`ORA-04036`), is refused saying so, and pointing to a smaller
  value or to a script, `@PlsqlMockScript`. Before, it said only that the mocked body does not compile, followed by the
  body, megabytes of the values written out ([#130](https://github.com/rponte/penitent/issues/130)).
- A `Map` in a `@PlsqlBlock`, as a parameter or as `:result`, is refused in `validate` and before the first call,
  unless a converter says what it is: it could be JSON text, Oracle's `JSON` type or something else, and a block has
  no dictionary to say which. The message points at a `String` with the JSON text, converted in the block. Before, a
  parameter failed in the driver with `ORA-17004`, and a `:result` failed to convert after the block had run
  ([#286](https://github.com/rponte/penitent/issues/286)).
- A block's composite `:result` without `resultType` takes its Oracle type from `@PlsqlType` on its class, as a
  parameter does; with `resultType` too, the two must agree. One that nothing types is refused in `validate` and before
  the first call, saying what to declare. Before, the class's annotation was ignored, and either way the block reached
  the database and failed with `PLS-00382` ([#312](https://github.com/rponte/penitent/issues/312)).
- The message for an overload more than one version fits says what tells its versions apart: `@PlsqlType` on the
  parameter only when they differ in collections or composites, naming one of their types; binding by name, with
  `PlsqlBind.BY_NAME` and `@PlsqlParam`, when the routine is bound by position and the versions name their parameters
  differently; and `@PlsqlBlock`, always. Before, it suggested `@PlsqlType` for any overload
  ([#285](https://github.com/rponte/penitent/issues/285)).
- `@PlsqlParam` on a routine bound by position, which had no effect, is checked: it must name the parameter at its
  position, in the version of an overload the types chose, or the method is refused at its first call and in
  `validate`, naming both. An interface with a wrong or stale name there, which worked, is now refused; fix the name,
  or bind by name. `routines.md` says when to use `@PlsqlParam` and when `@PlsqlType`: an annotation is never
  ignored, it decides or it is checked ([#292](https://github.com/rponte/penitent/issues/292)).
- The starter's `penitent.validation.enabled` validates every interface of the context at startup, as its name says:
  besides those the starter's scan or an `@EnablePlsqlPackages` registered, one created by hand as a bean, with
  `SpringPlsqlPackages.create`, wrapped by `@Transactional` or `@Validated` or not, each once. A lazy bean not yet
  created, and a bean of another scope than singleton, are left out, since validating them would create them.
  `@EnablePlsqlPackages(validateOnStartup = true)` still validates the interfaces it found only. **Upgrading:** an
  application with that property on, whose interface created by hand does not match the database, started and failed
  on its first call; now it does not start, naming the interface and method
  ([#231](https://github.com/rponte/penitent/issues/231)).

- Measured on Oracle AI Database 26ai on the Autonomous Database, `ghcr.io/oracle/adb-free:26.11.3.1-26ai`: the
  whole suite and the mocks, with every driver, over TLS, in one job of the CI with `ojdbc17`; the Autonomous
  Database's 19c over TLS too. The compatibility page has a Cloud section, with what is measured, what the Autonomous
  Database Free stands for, the jars a wallet needs, and what is only expected, the Base Database Service.
  `SESSION_EXIT_ON_PACKAGE_STATE_ERROR`, which the Autonomous Database refuses with `ORA-01031`, has a test
  ([#265](https://github.com/rponte/penitent/issues/265)).

### Fixed

- In `penitent-test`, a stub refused because its body does not compile, as one raising an exception the package does
  not declare, left that body in the test's edition, so every later call of the package failed with `ORA-04063`, the
  earlier stubs and the real routines alike, until another stub; and a refused stub that replaced another removed it.
  The package is now left as it was before the refused stub ([#330](https://github.com/rponte/penitent/issues/330)).
- `@PlsqlType` on a class naming its type through a synonym, private or public, or with its schema, as
  `OTHER.ADDRESS_T`, `OTHER.PKG.RECORD_T` or `OTHER.TABLE%ROWTYPE`, is resolved as on a block's parameter, and agrees
  with the type it names, in a routine and in a block alike. Before, it was compared as text with the type's bare
  name and refused. One that names another type, or none, is still refused, now naming what each side is
  ([#313](https://github.com/rponte/penitent/issues/313)).
- A routine overloaded with a version for a type Penitent does not send, such as a `BFILE` or an `XMLTYPE`, is no
  longer refused as ambiguous: the version of a type it sends wins. `DBMS_LOB.GETLENGTH` and `SUBSTR` take a `String`
  and a `byte[]`, and `DBMS_AQ.ENQUEUE` a `byte[]` or a `Map` payload, in a call, in `validate` and in a stub
  ([#281](https://github.com/rponte/penitent/issues/281)).
- A routine whose type is named through a synonym, public or private, as `dbms_aq.message_properties_t`, is mapped:
  the dictionary records the synonym's owner and name, and Penitent looked for the type there, as
  `type DBMS_AQ.MESSAGE_PROPERTIES_T (PLSQL_RECORD) in PUBLIC does not exist`. Now the type behind the synonym is
  used, for a parameter, a return value, an attribute, a field and an element, in a call, in `validate` and in a stub
  ([#287](https://github.com/rponte/penitent/issues/287)).
- In `penitent-test`, a stub of an overload whose versions have the same parameter names, and differ only in their
  types, as `size_of(p_value CLOB)` and `size_of(p_value BLOB)`, no longer fails to find its definition in the body:
  the types written in the body tell them apart, and each version's calls are recorded apart
  ([#288](https://github.com/rponte/penitent/issues/288)).
- A routine with a `BOOLEAN` `IN OUT` and a `JSON` `OUT`, called with driver 23 on Oracle 21c, no longer fails with
  `ORA-00600 [kollAdjustDuration - compile time VBL, run time RBL]`. The block that reads a null `BOOLEAN` right there
  set the `IN OUT`'s value with a `CASE` before the call, and 21c (21.3) fails on any branch that depends on a
  run-time value before a `JSON` `OUT` bind; the value is now set with a comparison, `(? = 1)`, with the same results
  for `true`, `false` and `null`. Routines that mix `JSON` and `BOOLEAN` are tested on every combination of driver and
  database ([#315](https://github.com/rponte/penitent/issues/315)).

## [0.35.0]

With driver 19, Oracle's `JSON` type comes back from an `OUT` and an `IN OUT` too, and with driver 23 before Oracle
23ai a `NULL` PL/SQL `BOOLEAN` that a routine hands back reads as `null`, each through a block around the call that the
call log shows. A call costs the library about a fifth of the time it did, and a fourteenth of what it allocated: its
types are checked without a regex, and its plan is built once. Describing a routine on Oracle 21c works in a session
that compares linguistically. In `penitent-test`, a mock is made from the
application's own instance, such as the bean a test injects, and `PlsqlMocks.prepare` editions a schema whose private
synonyms point to its packages, naming whatever else stands in the way. The build measures Oracle AI Database 26ai,
the successor of 23ai, and 23ai's last release update, 23.9, besides 21c and 19c. The Spring Boot demo covers most of
Penitent's features, from stand-alone routines and anonymous blocks to transactions, errors, Bean Validation and the
mocks.

### Upgrading from 0.34.0

1. With driver 23 or later before Oracle 23ai, a `NULL` `BOOLEAN` that a routine hands back, as a return value, an `OUT`
   or an `IN OUT`, reads as `null`, where it read as `false` with a warning. Read into a primitive `boolean`, it is a
   `PlsqlMappingException`: declare `Boolean`, or `Optional<Boolean>` for a return value.
2. Sending a package `TABLE OF BOOLEAN` with drivers 19 and 21 is refused by `validate`, so at startup when
   `penitent.validation.enabled` is on, and on the method's first call, whatever the values: take `SYS.ODCINUMBERLIST`
   in the routine, or call it from a `@PlsqlBlock`, as Types shows.
3. A routine with a `JSON` `OUT` or `IN OUT` called with driver 19, refused until now, is called inside an anonymous
   block, which the call log shows in place of the routine's call.
4. `penitent-test`: the mocks' schema stays at version 2, so there is nothing to apply again. `penitent-mock-admin.sql`
   changed, for a schema whose private synonyms point to its packages; a schema it prepared before needs nothing.

### Added

- `mocks.mock(instance)`, in `penitent-test`, makes a mock from the application's own instance of an interface, such
  as the bean a test injects, finding the interface behind it, through the wrappers Spring puts around a bean and in
  a view; and `mocks.mock(type)` takes the class of such a proxy, as `bean.getClass()`, for the one interface of
  Penitent it implements, which was refused as `must be an interface`. A mock, an object that is not Penitent's, or a
  class neither an interface nor such a proxy is refused, saying what to pass
  ([#252](https://github.com/rponte/penitent/issues/252)).
- An `OUT` and an `IN OUT` of Oracle's `JSON` type with driver 19, which does not know the type, as a `String`, a
  `Map` or a `List`, of any size, `null` included ([#238](https://github.com/rponte/penitent/issues/238)). The routine
  is called inside an anonymous block, with a `JSON` variable that `JSON(?)` sets and
  `JSON_SERIALIZE(... RETURNING CLOB)` hands back; the call log shows the block. They were refused before the call,
  and by `validate`. The stubs of `penitent-test` set them the same way. The block costs the library about 0.2 µs and
  1.2 KB more per call than driver 23's own bind, 2.3 µs against 2.1 µs on a driver that does nothing
  ([#243](https://github.com/rponte/penitent/issues/243)), against a round trip of some 400 µs.

### Changed

- The compatibility page names Oracle AI Database 26ai as the database the build measures, as the image it runs,
  `23.26.x`, always was: the successor of Oracle Database 23ai, the same release, 23, under a new name. The image moves
  to `23.26.4`. Oracle Database 23ai's last release update, 23.9, joins the build's matrix, with every driver, after
  19c, and has a row of its own. The one difference is `SESSION_EXIT_ON_PACKAGE_STATE_ERROR`: 23.9 fails the call
  with `ORA-04068`, not `ORA-00028`, and the session ends all the same, HikariCP's `close()` throwing the driver's
  lost connection, `ORA-03113` or `ORA-17410`, as it evicts the connection; the test of it now checks the new session
  and the transaction undone on both ([#258](https://github.com/rponte/penitent/issues/258)).
- A method's call plan, the SQL and where each value is bound and read, is built once for its description and the
  connection's driver, not on every call ([#160](https://github.com/rponte/penitent/issues/160)): on a driver that
  does nothing, a scalar call takes 1.4 µs from 2.0 µs and allocates 5.0 KB from 7.9 KB. A routine described again,
  as after a deploy that changed it, gets a new plan.
- A call checks its Oracle types without compiling a regex on each check, which was most of what it allocated: on a
  driver that does nothing, a scalar call takes about a third of the time it did and allocates a tenth, 2.1 µs and
  7.9 KB from 6.7 µs and 72 KB ([#236](https://github.com/rponte/penitent/issues/236), measured with
  [#160](https://github.com/rponte/penitent/issues/160)'s benchmark).
- Sending a package `TABLE OF BOOLEAN` with drivers 19 and 21 is refused by `validate` and on the method's first call,
  whatever the values, as a parameter, a RECORD's field, an OBJECT's attribute and a block's parameter, where it was
  refused only when a value was sent; and the message names the ways around it, which Types documents with tested
  examples: a routine that takes `SYS.ODCINUMBERLIST`, or a `@PlsqlBlock`
  ([#224](https://github.com/rponte/penitent/issues/224)). **Upgrading:** `validate` fails for such a method with
  those drivers, at startup when it is on.

### Fixed

- `PlsqlMocks.prepare`, and `penitent-mock-admin.sql`, work on a schema whose private synonyms point to its packages,
  routines or views, which failed with `ORA-38819`: editions are enabled for the synonyms too, with every type in one
  statement, and they stay valid, a stub answering through them. Anything else that depends on them without editions,
  such as a public synonym, a type body or another schema's package, stops the script with `ORA-20998`, before it
  changes the type, naming each object and what to do, instead of Oracle's bare `ORA-38819`. `FORCE` is never used:
  it would leave those objects `INVALID` for good ([#247](https://github.com/rponte/penitent/issues/247)).
- Describing a routine on Oracle 21c, in a session with `NLS_COMP = LINGUISTIC` and a linguistic `NLS_SORT`, which
  `NLS_LANGUAGE` sets of its own, failed with `ORA-00600 [kkqcscpopnWithMap]`, an error inside Oracle's optimizer, and
  closed the connection: every call of the routine failed, and so did `validate`
  ([#253](https://github.com/rponte/penitent/issues/253)). The query that reads a routine's arguments keeps the
  optimizer from OR-expansion, the step that failed, with the documented hint `NO_EXPAND`, and takes as long as before.
- A `null` PL/SQL `BOOLEAN` that a routine hands back, as a return value, an `OUT` or an `IN OUT`, is read as `null`
  with driver 23 or later before Oracle 23ai, where it read as `false` with a warning
  ([#138](https://github.com/rponte/penitent/issues/138)). With that driver and database only, the routine is called
  inside an anonymous block that hands the `BOOLEAN` back as a number, documented PL/SQL that runs the routine once;
  the call log shows the block. A `@PlsqlBlock`'s `:result` keeps the warning, its PL/SQL being the user's. The
  stubs of `penitent-test` are read the same way.
- The call log lays out the SQL from the parts the call was built from, so it shows the SQL that was sent: from three
  parameters on, a routine with a `JSON` parameter with driver 19 was logged with `?` for `JSON(?)` and without the
  return value's conversion, as the layout cut the text at its first parenthesis
  ([#138](https://github.com/rponte/penitent/issues/138)).
- Spring and Spring Boot said that `penitent.validation.enabled` validates every interface in the context; it
  validates those the starter's scan or an `@EnablePlsqlPackages` registered, not one created by hand as a bean,
  which the page now shows how to validate in its bean method
  ([#231](https://github.com/rponte/penitent/issues/231)).

## [0.34.0]

A `NULL` is told apart wherever Oracle tells it: a `NULL` collection is `null`, not an empty list, and `Optional` or
`PlsqlOut`'s new helpers read it as one; a legacy flag's `NULL` reads as declared with `@PlsqlBoolean(nullAs = ...)`.
A flag works in every text and number type, with the type's literals by default. A value sent or read as another kind
than its Oracle type is converted in Java where there is one conversion, and refused before the call otherwise. Text
and bytes are held to the 32,767 bytes PL/SQL holds, `NCHAR` and `NCLOB` go in the national character set, an `OUT`
`CHAR` comes without PL/SQL's padding, and `LONG` and `LONG RAW` are covered with their limits. A Spring Boot demo
application starts in `examples/spring-boot-demo`.

### Upgrading from 0.33.0

1. A collection a routine returns as `NULL` is `null` on every path, where a return value, an `OUT`, an `IN OUT` and a
   block's `:result` read an empty list: declare `Optional<List<T>>` and take `.orElse(List.of())`, or read the
   `PlsqlOut` with `orElse(List.of())`. `PlsqlOut<Optional<...>>` is refused.
2. On a number, an `@PlsqlBoolean` without literals reads and writes `1` and `0`; a literal that is not a number is
   refused by `validate` and before the call. Sending a package `TABLE OF BOOLEAN` with drivers 19 and 21 is refused.
3. A value sent as another kind than its Oracle type, with no single conversion (a text with a comma for a number, a
   decimal for an integer, a date for a text, a text for a date, a `RAW` or a `BOOLEAN`, an interval's text in neither
   of Oracle's forms), fails on the call or with `validate`: send the Java type of the Oracle type, a `String`
   formatted in Java, or use a converter. A date read into a `String` reads `2026-11-28T13:45:00`, and a small
   `NUMBER` `0.0000001`.
4. A text read into a date or a time is refused: read it as a `String` and parse it in Java, or declare a converter.
5. An `OUT` or `IN OUT` `CHAR` comes without PL/SQL's trailing blanks: declare the parameter a `VARCHAR2` to keep them.
6. A text or bytes value above the 32,767 bytes PL/SQL holds fails with a `PlsqlMappingException` before the call,
   where it was an `ORA-06502`; an `NCHAR` `IN` of 16,384 to 32,767 one-byte characters is refused.
7. A `RAW` or a `LONG RAW` declared as a `String` is refused: declare a `byte[]`, and
   `HexFormat.of().formatHex(bytes)` for the same text.
8. A `Duration` with more precision than its `INTERVAL` keeps fails on the call: round it in Java, as
   `value.truncatedTo(ChronoUnit.MICROS)` for a `SECOND(6)`.
9. A Java type Penitent does not carry, declared for a scalar without a converter, fails on the first call or with
   `validate`, and so does a block that binds or returns a time of day: declare a converter.
10. `penitent-test`: the mocks' schema stays at version 2, so there is nothing to apply again.

### Added

- `PlsqlOut.isPresent()`, `orElse(other)`, `orElseGet(supplier)` and `toOptional()`, for an `OUT` that is SQL `NULL`,
  named as `Optional` names them ([#221](https://github.com/rponte/penitent/issues/221)). No `isEmpty()`: on a
  `PlsqlOut<List<T>>` it would mix "no value" with "an empty list".

- `@PlsqlBoolean(nullAs = NullAs.FALSE)`, or `TRUE`, for a legacy flag whose `NULL` means one of them
  ([#197](https://github.com/rponte/penitent/issues/197)): read so on every path, into a `Boolean` and a primitive
  `boolean`, where `NULL` was `null` and an error into a primitive. Writing is unchanged, and an unknown literal stays
  refused. Types documents the literals of each type, and that reading ignores case and the blanks around.

- A Spring Boot demo application, in `examples/spring-boot-demo`, that shows Penitent at work, each feature in an
  example with the tests that prove it, against Oracle 23ai in a container
  ([#207](https://github.com/rponte/penitent/issues/207)). The examples are added one by one, as the issue lists
  them.
- A JavaBean with both `isX()` and `getX()` for one property is mapped when one of them is marked `@PlsqlTransient`,
  which leaves that reader out, as Hibernate does with `@Transient`
  ([#198](https://github.com/rponte/penitent/issues/198)): the other one maps the property, with the field's and the
  setter's annotations. Both marked, or the mark on the field or on the setter, the whole property is the
  application's own. Neither marked, the class is still refused, and the message says to mark one. The reader left
  out with another annotation of Penitent's, or marked as well as the field or the setter, is refused as a
  contradiction.

- `LONG` and `LONG RAW`, Oracle's legacy types, are covered by tests and documented with their limits
  ([#124](https://github.com/rponte/penitent/issues/124)): a cursor's column of any size, a parameter, a return value
  and an `OUT` up to the 32,767 bytes PL/SQL holds, and the stubs of `penitent-test`.

### Changed

- A `NULL` collection is `null` on every path, as Oracle holds it apart from an empty one
  ([#213](https://github.com/rponte/penitent/issues/213)): a return value, an `OUT`, an `IN OUT` and a block's
  `:result` read it as an empty list, where an attribute, a field, a `%ROWTYPE`'s column and an element read it as
  `null`, and an `IN OUT` sent `null` came back empty, so that a routine's `IS NULL` and `COUNT = 0` were one to
  Java. `Optional<List<T>>`, as a return value or a `:result`, is empty for `NULL`, where it held an empty list; inside
  a `PlsqlOut` it is refused as any `Optional` parameter, where its message spoke of a collection of collections.
  Types has how to read an empty list instead. **Upgrading:** a caller that iterates over a collection a routine may
  return as `NULL` gets `null`: declare `Optional<List<T>>` and take `.orElse(List.of())`.

- A literal left out of `@PlsqlBoolean` is the type's: `Y` or `N` for a text, `1` or `0` for a number
  ([#197](https://github.com/rponte/penitent/issues/197)). **Upgrading:** on a number, an `@PlsqlBoolean` without
  literals, as `@PlsqlBoolean(nullAs = NullAs.FALSE)`, reads and writes `1` and `0`, where `Y` and `N` were refused as
  not numbers; on a text, nothing changes.

- A JavaBean whose setter takes another type than its getter, as `setActive(boolean)` next to `Boolean getActive()`,
  is refused on read naming that setter, where the message said the property had none
  ([#198](https://github.com/rponte/penitent/issues/198)).

- A value sent as another kind than its Oracle type is converted in Java where there is one conversion, the same on
  every machine, or refused before the call, saying how to state the format, where only the developer knows it
  ([#199](https://github.com/rponte/penitent/issues/199)). Oracle converted it itself, by the session's NLS
  settings, which the driver takes from the JVM's locale and time zone: the same call answered differently by where
  the JVM ran. Now, as a parameter, an `IN OUT`, an attribute, a field, an element or a stub's value: a numeric text
  to a number is read as `BigDecimal` reads it, `"1.5"` on every session, an empty text as `NULL`; any other text to a
  number, as `"1,5"` or `"NaN"`, is refused; a decimal to an integer type, `PLS_INTEGER`, `INTEGER`, `NUMBER(p,0)`, is
  refused, rather than rounded silently; an integer to a text type is written as its digits, a `CLOB` included; a
  decimal to a text, a date or a time to a text, a text to a date, a `RAW` or a `BOOLEAN` are refused, a pair refused
  whatever the value by `validate` too. An `IN OUT` `String` for a `NUMBER` works, which the driver refused with
  `ORA-17012`. A text to an `INTERVAL` is read in Java, Oracle's literal and ISO 8601 as Oracle reads them, by the
  target's precision from the dictionary; refused, what Oracle refused as the routine's error, in the session's
  language, and what it lost without a word: `"P1Y2M3D"` to an `INTERVAL YEAR TO MONTH`, which it read as a year and
  two months, `"PT1H"` as zero, a fraction beyond the precision, which it rounded. An ISO 8601 text in an attribute,
  a field or an element works, which failed in the driver.
- A value read into a `String` is written in one form, whatever its path and its session. A date or a time in ISO
  8601: the time of a `DATE` returned kept, which it lost; a `TIMESTAMP` returned or `OUT`, and a `DATE` or a
  `TIMESTAMP` in a cursor or an element, no longer moved by the JVM's time zone, `02:30` read as `03:30` on the day
  the clocks jump, nor stripped of the era of a year before Christ; a `TIMESTAMP WITH LOCAL TIME ZONE` in UTC, which
  an attribute, a field or an element gave in the JVM's zone; an element's region kept. A `NUMBER` as its digits,
  `0.0000001`, which read `1E-7`. A block's `:result`, whose bind has no type in the dictionary, is the text Oracle
  writes by the session, as before, now shown with examples in Anonymous blocks.
- **Upgrading:** a text with a comma for a number, a decimal for an integer or a text type, a date for a text, a text
  for a date, a `RAW` or a `BOOLEAN`, an interval's text in neither of Oracle's forms or beyond its type, fail on the
  call, or with `validate`, naming the parameter or the attribute and how to state the format: the Java type of the
  Oracle type, a `String` formatted in Java, or a converter with `@PlsqlConvert`. A date read into a `String` reads
  `2026-11-28T13:45:00`, where a return value read `2026-11-28` and a cursor `2026-11-28 13:45:00.0`; a small
  `NUMBER` reads `0.0000001`, where it read `1E-7`.
- A text read into a date or a time is refused, as a date sent to a text is: a `VARCHAR2`, a `CHAR`, an
  `NVARCHAR2`, an `NCHAR`, a `CLOB` or an `NCLOB` read into a `LocalDate`, a `LocalDateTime`, an `OffsetDateTime`, a
  `ZonedDateTime`, an `Instant`, a `Date` or a `Timestamp`, by the type, whatever the text, `NULL` included: before the
  call and by `validate` for a return value, an `OUT`, an `IN OUT`, an attribute, a field and an element, as a cursor
  opens for its column, with rows or none. A return value or an `OUT` read into a `LocalDate` or a `LocalDateTime` was
  read by the driver, which dropped a time and an offset without a word. **Upgrading:** read such a value as a
  `String` and parse it in Java with its format, or declare a `PlsqlConverter<LocalDate, String>` with
  `@PlsqlConvert`.


### Fixed

- A flag in a `PLS_INTEGER` or a `BINARY_INTEGER` is read with `1` and `0`, as it is written, where `1` was refused
  as neither `Y` nor `N`; one in a `CLOB` or an `NCLOB` by its text, where the driver's object's name was compared
  ([#197](https://github.com/rponte/penitent/issues/197)).

- A collection of flags is sent by its element's type: a package `TABLE OF BOOLEAN` with booleans, a collection of
  numbers with `1` and `0` or the declared numeric literals; each element was sent as the text `Y` or `N`, and refused
  as not a number, on every database and driver; inside a RECORD or an OBJECT too. Drivers 19 and 21 send each
  element of a `TABLE OF BOOLEAN` that is not null as `TRUE`, whatever the Java value, so sending one is refused with
  them, with a clear error
  ([#197](https://github.com/rponte/penitent/issues/197), measured in
  [#138](https://github.com/rponte/penitent/issues/138)).

- A numeric literal of `@PlsqlBoolean` is compared as a number: `"1.0"` reads `1`, where it was refused; one that is
  not a number, such as `"S"` on a `NUMBER`, is refused by `validate` and before the call, on a parameter, a return
  value, an attribute and a collection's element, rather than when a value fails to convert
  ([#197](https://github.com/rponte/penitent/issues/197)).

- A routine's `OUT` or `IN OUT` `CHAR` or `NCHAR` came back padded with blanks to 32,767 characters, 16,383 for an
  `NCHAR`, whatever its value, and failed to read as a `Character`
  ([#216](https://github.com/rponte/penitent/issues/216)). A formal `CHAR` parameter takes the bind's length, and PL/SQL
  pads the value to it as the routine assigns it, so that a routine's own trailing blanks and the padding are the same
  bytes. The trailing blanks, U+0020 only, are taken off: a tab, a line break or any other character stays, and a
  value is never cut, as registering the output with a length would cut it. A return value, an attribute, a field, an
  element and a cursor's column, whose length Oracle declares, stay as they are. **Upgrading:** an `OUT` or `IN OUT`
  `CHAR` that an application trimmed comes trimmed; one it compared padded, or whose trailing blanks it kept, comes
  without them: declare the parameter a `VARCHAR2` to keep them.

- A routine's text or bytes parameter is sent up to the 32,767 bytes PL/SQL holds, and refused above
  ([#215](https://github.com/rponte/penitent/issues/215)). An `IN OUT` `VARCHAR2`, `CHAR`, `LONG`, `RAW` or `LONG RAW`
  failed with `ORA-17012` from 32,767 bytes, one below PL/SQL's limit, where the driver sends the value as a LOB: its
  output is registered as one. An `IN` or `IN OUT` above the limit, counted in the database's character set, failed
  with `ORA-06502` as if the routine had raised it: refused before the call, naming the parameter, the size, and a
  `CLOB` or a `BLOB`. An `NVARCHAR2` is sent and read in the national character set, which PL/SQL holds it in: sent
  in the database's, a text of more than 10,922 characters of three bytes failed, though the parameter holds 16,383,
  and a return value or an `OUT` of 16,383 failed with `ORA-06502`; above 16,383 characters in `AL16UTF16`, refused
  naming an `NCLOB`. **Upgrading:** a call that sent too large a value fails with a `PlsqlMappingException`, before
  the call, where it was a `PlsqlRoutineRaisedException` with `ORA-06502`.
- An `NCHAR` and an `NCLOB` are sent in the national character set, as an `NVARCHAR2` is, as Oracle recommends
  ([#215](https://github.com/rponte/penitent/issues/215)): an `NCHAR` was sent and read in the database's character
  set, and an `NCLOB` in a temporary `CLOB`, so that a database of a character set other than Unicode lost the
  characters it cannot hold, without an error, and an `NCHAR` `IN` of more than 10,922 characters of three bytes, or
  an `IN OUT` from 10,922, failed. Up to 16,383 characters in `AL16UTF16`, of any width, both ways; above, refused
  before the call naming an `NCLOB`. **Upgrading:** an `NCHAR` `IN` of 16,384 to 32,767 one-byte characters, which went
  past PL/SQL's documented limit of 32,767 bytes through the database's character set, is refused.
- `penitent-test`: a stub of an `NVARCHAR2`, an `NCHAR` or an `NCLOB` writes its text as a national literal, and
  records it as its own `AL16UTF16` bytes: written as a plain literal, a text of 16,383 characters of three bytes in
  the database's character set failed the stub's `RETURN` with `ORA-06502`; recorded as text, it went through the
  database's character set, which gained four characters on the way, and would turn, in a database other than
  Unicode, two arguments into one ([#215](https://github.com/rponte/penitent/issues/215)).

- A `LONG RAW` return value, `OUT` and `IN OUT` failed whatever the value, read as text: `cannot convert
  java.lang.String to byte[]`, and `ORA-17012` for an `IN OUT` ([#124](https://github.com/rponte/penitent/issues/124)).
  They are read as a `byte[]`, as a `RAW`.
- A `RAW` or a `LONG RAW` declared as a `String` is refused on every path, sent and read, before the call and by
  `validate` ([#124](https://github.com/rponte/penitent/issues/124)): a `RAW` read, as a return value, an `OUT`, a
  cursor's column, an element, an attribute or a field, was refused only after the routine ran, `cannot convert [B to
  String`, and a `LONG RAW` return value came back as hexadecimal text. Oracle reads a text as hexadecimal and gives the bytes back the same way, where
  the developer may mean the text's own bytes: declare a `byte[]`. **Upgrading:** a method that read a `LONG RAW`
  into a `String` gets the bytes as a `byte[]`, `HexFormat.of().formatHex(bytes)` for the same text.
- A `LONG RAW` field of a RECORD, read or sent, and a collection of `LONG RAW` sent fail in Oracle, `ORA-00600`, or in
  the driver, `ORA-17072`, whatever the value: refused before the call and by `validate`, naming `RAW(32767)` or `BLOB`
  ([#124](https://github.com/rponte/penitent/issues/124)). A collection of `LONG RAW` read works.
- A RECORD's `LONG` field and a collection's `LONG` element, which the dictionary names `PL/SQL LONG`, are checked as
  texts, as a `VARCHAR2` is: read into a date, refused before the call
  ([#124](https://github.com/rponte/penitent/issues/124)).

- A `Duration` or a `Period` sent to an `INTERVAL` is checked by the type's precision, read from the dictionary, in
  every path: a parameter, an `IN OUT`, an attribute, a field, an element, a stub's value
  ([#203](https://github.com/rponte/penitent/issues/203)). More digits of a second's fraction than the type keeps,
  which Oracle rounded silently, and more days or years than it holds, which Oracle refused as the routine's error,
  failed with `ORA-00600` in an attribute and closed the connection in an element, are refused before the call,
  naming the precision. A `Period` of 12 months or more goes as a year and the months left, as Oracle reads the text
  `P14M`, where it was stored with 14 in the months, and 1200 months as `+00-55`. **Upgrading:** a `Duration` with
  more precision than its `INTERVAL` keeps fails on the call; round it in Java, as `value.truncatedTo(ChronoUnit.MICROS)`
  for a `SECOND(6)`.

- A Java type Penitent does not carry, declared for a scalar value without a converter, as a record or a class of the
  application's, is refused by its type, before the call and by `validate`, in every path, naming the converter to
  declare ([#206](https://github.com/rponte/penitent/issues/206)): a value sent failed with the driver's
  `ORA-17004`, one read was refused after the routine ran, and an attribute or an element sent was written as its
  `toString()`, as `TaxId[value=x]`, without a word. A converter whose `D` Penitent does not carry is refused when it
  is registered; one that returns another type than its `D` or its `J` is refused on the call; two converters for
  the same Java type are refused with a message that says how to replace one, and a `null` converter with one of its
  own. **Upgrading:** a method that declares such a type fails on its first call, or with `validate`: declare a
  converter, with `@PlsqlConvert` or in a registry.

- `java.sql.Date` is a built-in scalar, by its date, in every path
  ([#204](https://github.com/rponte/penitent/issues/204)): sent as a `DATE` at midnight without the JVM's time zone,
  where `2018-11-04`, made in São Paulo, which has no midnight that day, went as `01:00`; read as an element, a
  cursor's column, a single-column cursor and from a `TIMESTAMP`, as a `LocalDate` is, where it was refused after the
  call. `LocalTime`, `OffsetTime` and `java.sql.Time`, which have no Oracle type, are refused in every path, a block's
  binds and `:result` and a single-column cursor included, where a block sent one with a date the driver made up,
  `1970-01-01`, and a cursor read one as a bean. An `IN OUT` `DATE` or `TIMESTAMP` takes any Java date type, built as
  the parameter's type, where the driver refused the other one with `ORA-17012`. An element of a `java.util.Date`, a
  `java.sql.Date` or a `Timestamp` to a type with a time zone is refused, as a parameter is. **Upgrading:** a block
  that binds or returns a time of day fails on its first call: declare a converter.

## [0.33.0]

Composite types are covered both ways, and checked all the way down on a method's first call, whatever the values:
`@PlsqlIgnoreAttributes` names the attributes a class does not map, and `@PlsqlTransient` the properties the database
does not have. Describing routines and types reads the dictionary in far fewer queries, the names resolved by Oracle
itself. Calls are sent in named notation, and a routine named through a synonym is called through it, so a
blue/green switch is followed. A deploy under a running application is told for what it is: a package left invalid,
a type replaced, a value of an old shape; and Deploying has a guide to changing a type without downtime.

### Upgrading from 0.32.0

1. A property of a record or a JavaBean that no attribute of its type has, or no column of its cursor, fails on the
   first call and with `validate`, naming it: map it with `@PlsqlAttr`, or mark it `@PlsqlTransient` if it is the
   application's own, as a derived getter.
2. A method that worked only because a nested value was always `null`, its class not fitting the nested type, fails
   on its first call: map the attribute, or declare it in `@PlsqlIgnoreAttributes`.
3. An annotation of Penitent's in two places of a JavaBean's property, the field and the getter, is an error, even
   when they agree; and so is an annotated field that no getter reads by its name: keep it in one place, the field
   preferably.
4. An attribute that is an object-relational `REF` is refused, even when `null`: pass the object itself, follow the
   `REF` in PL/SQL, or declare the attribute in `@PlsqlIgnoreAttributes`.
5. `ORA-21700` is a `PlsqlExecutionException`, no longer a `PlsqlRoutineRaisedException`.
6. A routine named through a synonym is called through it: a synonym with no schema declared resolves in the
   session's schema, as PL/SQL's does.
7. Calls are sent in named notation: a parameter renamed while the application runs fails one call without running,
   and the next uses the new name; a tool that reads the logged SQL sees the names.
8. A proxy resolves its package once, where its first describe found it; a routine this user sees but may not execute,
   through a synonym, is refused naming the synonym.
9. `penitent-test`: the mocks' schema stays at version 2, so there is nothing to apply again.

### Added

- `@PlsqlIgnoreAttributes`, on a record or a JavaBean, names attributes of its OBJECT, RECORD or `%ROWTYPE` that the
  class does not map, as Oracle names them ([#178](https://github.com/rponte/penitent/issues/178)): a wide legacy type,
  or one with an attribute Penitent does not map, as a `REF`, without a property declared only to pass `null`.
  Reading, they are skipped, and their types neither described nor checked. Writing, an `IN`, an `IN OUT`, an
  element or a nested value sent, the class is refused, by the call and by `validate`, since Penitent would send
  `NULL` in them, which a routine that writes from the value, as `UPDATE ... SET ROW`, would store; `writesNull = true`
  allows it. A name the type does not have is tolerated, with a warning once per class and type, as a release ready for
  an attribute before the schema adds it declares it; an attribute both ignored and mapped is refused. The message of
  an attribute no property covers names it.
  In `penitent-test`, a stub that returns such a class, or sets it in an `OUT`, is not refused: its value is the
  routine's output, which the caller reads, and the attributes ignored go `NULL` in it; the application's call that
  sends the class is refused all the same.

### Changed

- What a method maps is checked all the way down on its first call, whatever the values
  ([#178](https://github.com/rponte/penitent/issues/178)): each nested type and each collection's element, as
  `validate` checks it, so the two always agree. A nested type was bound the first time a value went through it, so a
  class that did not fit it worked by chance while the value was `null`, and failed on the first row that was not, in
  production, while `validate` refused the method. A block's `resultType` and `@PlsqlType` are checked on its first
  call the same way. **Upgrading:** a method that works today only because a nested value is always `null` fails on its
  first call, saying which class does not cover which attribute: map it, or declare the attribute in
  `@PlsqlIgnoreAttributes`.

- A property of a record or a JavaBean that no attribute of its type has, or no column of its cursor, is an error
  ([#189](https://github.com/rponte/penitent/issues/189)): coverage holds both ways now. It was ignored, without a word:
  reading, it came back `null` as if the database had sent one, and writing, its value was dropped, as after the
  attribute was dropped or renamed while the application still maps it. `@PlsqlTransient`, new, marks a property of
  the application's own, a derived getter or a field it keeps for itself, which Penitent neither reads nor writes; a
  record's primitive component it leaves out gets the primitive's default. **Upgrading:** a property with no attribute
  fails on the first call, and with `validate`, naming it: map it with `@PlsqlAttr`, or mark it `@PlsqlTransient`.

- A JavaBean's property declares itself in one place, with no ambiguity
  ([#189](https://github.com/rponte/penitent/issues/189)). An annotation of Penitent's, as `@PlsqlAttr`, in two places
  of the same property, the field, the getter or the setter, is an error naming them, even when they agree: the
  getter's won, without a word, so a field and a getter that disagreed mapped the property against the field. A field
  that carries one, but that no getter reads by its name, as a field `rua` behind `getStreet()`, is an error: its
  annotation was ignored. And a field of a superclass is now found, so its `@PlsqlAttr` is honored: it was ignored,
  and the class refused as not covering the attribute it named. **Upgrading:** keep each annotation in one place, the
  field preferably, and put an annotation on the getter when its field has another name.

- A routine named through a synonym is called through the synonym, as PL/SQL calls it, not at its target
  ([#184](https://github.com/rponte/penitent/issues/184), A4). A synonym pointed to another package, as a blue/green
  deploy does, now takes the proxy's next call there, and keeps it working once the old package is dropped; it went on
  calling the old package, and once that was dropped failed with `PLS-00201` on every call until a restart. The
  routine is still described, and its types bound, at its target. A call that fails as a changed signature, with
  the synonym pointed elsewhere, says where it points now.

- `ORA-21700: object does not exist or is marked for deletion` is a `PlsqlExecutionException`, not a
  `PlsqlRoutineRaisedException`, and says that a type the call uses was most likely replaced in the database, as
  `CREATE OR REPLACE TYPE ... FORCE` does; the proxy reads its types again on the next call, which works
  ([#184](https://github.com/rponte/penitent/issues/184), A3). It was taken for the routine's own error. **Upgrading:**
  a routine that itself follows a `REF` to an object deleted, which raises the same code, now gives a
  `PlsqlExecutionException` too: the object-relational `REF` is not mapped by Penitent (#125).

- A block's `@PlsqlType` and `resultType` are resolved by Oracle itself, with `DBMS_UTILITY.NAME_RESOLVE`, as the
  routines' names are ([#174](https://github.com/rponte/penitent/issues/174)), instead of a loop of `ALL_OBJECTS`
  and `ALL_SYNONYMS`. A type through a synonym goes from 6 dictionary queries to 4 on the block's first call, and
  through a synonym of a synonym from 8 to 4; on 21c, where `ALL_SYNONYMS` costs about 50 ms a query, from about 50
  ms and 100 ms to under a millisecond. Penitent no longer reads `ALL_SYNONYMS`.

- Each type a proxy uses is described once, whole, and the validation of a method, the collections of its
  parameters and the bindings of their values read that description, instead of each asking the dictionary again
  ([#169](https://github.com/rponte/penitent/issues/169)). The first call of a routine that takes a collection of
  OBJECT goes from 9 dictionary queries to 6, a collection of collections from 11 to 7, and validating an interface
  of 38 methods from 8 to 4.

- The types a type refers to, through its attributes or its element, are read ahead, a level at a time, each kind in
  a query per owner and package, and a collection's element, its element's type name and its `INDEX BY` in one query
  ([#169](https://github.com/rponte/penitent/issues/169)). The first call of a routine that takes a nested OBJECT
  goes from 11 dictionary queries to 6, a RECORD with a RECORD, an OBJECT and collections from 14 to 9, and a
  collection of OBJECT from 6 to 5. Reading ahead raises nothing: a type read ahead that is not there, or a failure
  reading ahead, shows when the type is asked for, which is a method's first call, since that checks its types all the
  way down (#178).

- An attribute that is an object-relational `REF`, a pointer to a row of an object table, and a collection of `REF`s,
  are refused with a `PlsqlMappingException` that names them, by `validate` and by the call alike
  ([#125](https://github.com/rponte/penitent/issues/125)). They were read as the object they point to: `validate`
  refused them for not covering its attributes, while a call whose `REF` was `null` ran. **Upgrading:** such a call
  now fails; pass the object itself, or follow the `REF` in PL/SQL.

- Oracle resolves the names of an interface's routines itself, with `DBMS_UTILITY.NAME_RESOLVE`, every name in one
  round trip ([#174](https://github.com/rponte/penitent/issues/174)), instead of Penitent following Oracle's order
  through `ALL_OBJECTS` and `ALL_SYNONYMS`, a query per owner each round of synonyms. The order is Oracle's by
  definition, and `ALL_SYNONYMS`, which costs about 50 ms a query on 21c, is no longer read. The first call of a
  scalar routine goes from 3 dictionary queries to 2, and validating an `@PlsqlSchema` interface of 30 standalone
  routines, 10 of them through synonyms, from 9 to 3: on 21c, from about 107 ms to about 5 ms. **Upgrading:** a
  routine this user sees but may not execute, reached through a synonym, is refused as before, and the message now
  names the synonym rather than what it points to, which Oracle does not reveal. On Oracle 19c, a connection holding
  an object type a deploy changed was measured to drop it after a new proxy described a routine on it; do not rely on
  it, and replace the connections, as [Deploying](docs/deploying.md#when-a-type-changed) says.

- Describing routines reads the dictionary in fewer queries and round trips
  ([#169](https://github.com/rponte/penitent/issues/169)). A proxy resolves the current schema and its package,
  through synonyms, once instead of for every method; resolving a name asks once whether it exists; a routine's
  versions are counted in the query of its parameters; dictionary queries fetch 100 rows per round trip; and a package
  interface reads the signatures of all the routines it maps in one query, on the first call of any of its methods,
  each method still described and checked on its own first call. An `@PlsqlSchema` interface resolves its routines'
  names together, in Oracle's order, and reads their signatures in a query per owner: validating one of 30 standalone
  routines, 10 of them through synonyms, goes from 85 queries to 9. The first call of a scalar routine goes from 5
  queries to 3, and validating an interface of 38 methods from 196 queries and round trips to 9: at 1 ms per round
  trip, from about 240 ms to about 13 ms. **Upgrading:** a proxy's methods resolve the package to where its first
  describe found it, even if they are first called on sessions with different `current_schema`s; a name not found is
  resolved again on the next call. A spec changed while the application runs, which a method not yet called used to
  read as it is now, fails that method's first call once, without running, saying the routine changed, and the next
  call uses the new signature.

- A call that fails after its routine changed, while the method still fits the new signature, as a parameter renamed
  binding by position, says so ([#165](https://github.com/rponte/penitent/issues/165)): the routine changed since
  the proxy described it, was described again, the call did not run, and the next one uses the new signature, with
  the parameters before and now. It reached the application as Oracle's raw `PLS-00306`. The exception is still a
  `PlsqlExecutionException`, with Oracle's error as its cause and its code. A `PLS-00306` the routine raises itself,
  its signature the same, stays as Oracle says it, and no longer reads the dictionary again on every call that fails
  so: at most once a second.

- Every routine call is sent in named notation, `F(P_A => ?, P_B => ?)`, binding by position too
  ([#159](https://github.com/rponte/penitent/issues/159)). By position, each Java parameter still goes to the
  parameter at its position, as the proxy described the routine on the method's first call, and the call names it.
  A call by position, `F(?, ?)`, matched the order of the routine at each execution instead, so a deploy made while the
  application ran sent values to other parameters with no error: a parameter with `DEFAULT` inserted in the middle,
  or two that swap places. Those now get the values meant for them. After a restart, a new description matches the
  new order, as before: [By position or by name](docs/routines.md#by-position-or-by-name) shows each case, and when to
  bind by name, as Oracle recommends for a subprogram maintained by someone else. The call log names each value of a
  call by position too. **Upgrading:** a parameter renamed while the application runs, which a call by position
  used to accept, fails one call without running, with `PLS-00306`, and the next call uses the new name. A tool that
  reads the logged SQL sees the names.

### Fixed

- [Deploying](docs/deploying.md#without-downtime) has a guide to changing an object type without downtime, while two
  releases of the application run ([#184](https://github.com/rponte/penitent/issues/184), C1): the readers first,
  with `@PlsqlIgnoreAttributes`, then the schema, the pool's connections renewed, then a release that maps the change;
  measured, adding an attribute and dropping one. It says why a default value does not protect a composite sent from
  Java, measured, and the rules of evolving a contract: at the end and nullable, no type changed in place, a rename as
  an addition and a removal, a contract versioned when a routine must not receive a `NULL`.

- [Deploying](docs/deploying.md) said what the measures of [#184](https://github.com/rponte/penitent/issues/184)
  contradict or add to. A column added to the table of a `%ROWTYPE` did not only close the connection that read it
  again: that read can break the `%ROWTYPE` for every session after it, until the shared pool is cleared, or, with
  driver 19, have new sessions read its old shape without an error (B1). A package spec that changed fails every call
  until its body is compiled again, even without state, and the DDL that replaces a package waits for the calls in
  progress while the calls after it wait behind it (C2). It now says so, with what to do, and how to compile at the end
  of a migration what it left invalid (A2); Troubleshooting points there.

- A package, or a standalone routine, left INVALID by a compilation that failed, which then lists none of its routines,
  is refused saying it is INVALID and how to compile it, `ALTER PACKAGE ... COMPILE`, not that it does not exist
  ([#184](https://github.com/rponte/penitent/issues/184), A2). A new proxy, not calling it, never made Oracle compile
  it: an application started after such a migration refused it on every call, sending whoever read the message looking
  for a package that exists. On 19c, Penitent's lookup of the name compiles it, and the call works.

- A value of a composite that comes back with fewer attributes than the proxy described its type with, or more while
  of that type itself, is refused with a `PlsqlExecutionException` that names the type and both counts
  ([#183](https://github.com/rponte/penitent/issues/183)), and the proxy reads its types again on the next call. With
  fewer, it threw a raw `ArrayIndexOutOfBoundsException`; with more, it was read by the old positions, its other
  attributes lost, with no error. A subtype returned as its supertype is read as before, by the supertype's
  attributes. It happens after a type changed while the application ran, and when the database
  or the driver hands back a type's old shape, as after a `%ROWTYPE`'s table gained a column that an old session read
  ([#184](https://github.com/rponte/penitent/issues/184)): with driver 19, the old shape comes back with no error.

## [0.32.0]

Oracle's `JSON` type, as its text or as a `Map` or a `List`, checked the same way on every driver and database, in a
call and in the mocks. The driver's own failures are caught wherever it throws them, the routine's errors are told
from the driver's, and a number or a date Oracle would store wrong is refused before the call. The mocks match an
`IN OUT` by the value that came in, and a failed `verify` lists the calls the routine actually got.

### Upgrading from 0.31.0

1. A `catch (PlsqlRoutineRaisedException e)` no longer catches an error the driver raises itself, in the client, nor a
   failure of the driver itself: catch `PlsqlExecutionException`, its parent.
2. A number beyond `NUMBER`'s range fails with a `PlsqlMappingException`, no longer a `PlsqlExecutionException`; a
   date beyond Oracle's range, which went in and was stored wrong, now fails before the call.
3. A runtime exception of the driver, which escaped bare, is a `PlsqlMappingException` while binding a value, and a
   `PlsqlExecutionException` anywhere else, after which the connection is discarded.
4. `penitent-test`: a stub or a `verify` that gives a value for an `IN OUT` now checks it: give `any()` where any
   value was meant. `out(value)` in `verify`, and a `PlsqlOut` with a value or `inOut` on a pure `OUT`, are refused.
5. `penitent-test`: the mocks' schema stays at version 2, so there is nothing to apply again.

### Added

- `penitent-test`: a failed `verify` lists the calls the routine actually got in the test
  ([#148](https://github.com/rponte/penitent/issues/148)), in their order, each value as the expected side shows it,
  so that `'CE'` stands beside `'ce'`: the first 10 and how many more, a value beyond 100 characters cut with its
  length. A routine not called at all says so. The mocks' schema does not change.
- Oracle's `JSON` type, from 21c on, as a `String` holding the JSON text: an `IN`, `OUT` or `IN OUT` parameter, a
  return value and a cursor column, with driver 21 or later. It failed with `PLS-00306` or `PLS-00382`, and a cursor
  column with `ORA-18722`. The text that comes back is the database's, which keeps a number's value but not its
  written form. A collection of `JSON`, a RECORD with a `JSON` field and a `%ROWTYPE` of a table with a `JSON`
  column, which no driver can describe, are refused with a clear message. With driver 19, which does not know the
  type, the call converts the text in the database: a `JSON` parameter goes as `JSON(?)`, and a `JSON` return value
  comes back through `JSON_SERIALIZE`; an `OUT` or an `IN OUT` is refused, with the way around it, a `@PlsqlBlock`
  with a `JSON` variable, which the Types page shows. A cursor with a `JSON` column fails inside driver 19, before
  the library sees any column: its message, for a driver before 21 and a database of 21c or later, now names the
  likely type and the way around it, `JSON_SERIALIZE` in the query. To map the text to your own classes, use a
  converter with the application's JSON library.
- Oracle's `JSON` type as the document itself, with no JSON library: a `Map<String, Object>` for an object, a
  `List<Object>` for an array, and a number or a `Boolean` for a scalar at the top, in every place a `String` goes,
  with every driver. The library parses and writes the text with the driver's own JSON API, `oracle.sql.json`. Inside
  a `Map` or a `List`, every number is a `BigDecimal`, as the type stores it. A value JSON has no form for, such as a
  `LocalDate`, a document that does not fit the declared type, and a `Map` or a `List` with narrower type arguments,
  such as `Map<String, String>`, are refused with a clear message.
- A JSON text sent to a `JSON` parameter is checked before the call, the same way with every driver and database
  ([#140](https://github.com/rponte/penitent/issues/140)): the JSON specification's syntax, strictly, an empty text,
  a key twice in an object, a number beyond `NUMBER`'s range and a lone surrogate are refused with a
  `PlsqlMappingException` that says what and where, as in `$.big is 1E+200`. A `Map`'s numbers and strings follow the
  same rules. Drivers 21 and 23 parsed the text themselves while binding, each with errors of its own, and with
  driver 19 the database took "almost JSON" and corrected it silently, such as `{'a':1}` and `NaN`, and stored an
  empty string as `NULL`. The limits of the binary form, a key's length and the depth of nesting, stay the driver's
  and the database's, which set them by version: a driver's refusal while binding, even a bare
  `ArrayIndexOutOfBoundsException` of driver 21, becomes a `PlsqlMappingException` with the driver's message. The
  Types page's "Moving between drivers and databases" shows what is the same everywhere and what is not.
- `penitent-test`: stubs and `verify` with Oracle's `JSON` type
  ([#133](https://github.com/rponte/penitent/issues/133)). A stub returns, or sets as an `OUT`, a `String`, a `Map`,
  a `List` or a scalar, as a call takes them, checked as a call's value is. Matching by value, in a stub and in
  `verify`, compares documents with Oracle's `JSON_EQUAL`: an object's member order, the spacing and a number's form
  do not count; an array's order does. A call's `JSON` argument is recorded as `{"v": document}`, so that `verify`
  tells SQL `NULL` from the JSON `null`, and compares a scalar at the top on 21c too. The mocked body did not compile
  for a `JSON` parameter or return value.

### Fixed

- A runtime exception or an `AssertionError` the Oracle driver throws of its own escaped bare outside the call's
  `execute()` ([#147](https://github.com/rponte/penitent/issues/147)): while binding, reading the results, a cursor,
  an object type, a collection or a LOB, preparing or closing the statement, or reading the dictionary. It passed
  through any `catch (PlsqlException e)`, and a connection the driver may have left in the middle of the protocol went
  back to the pool. Penitent now catches it wherever the driver throws it, at a boundary around the driver's objects,
  so that a failure of the application's own code is never taken for the driver's: while binding a value, it is a
  `PlsqlMappingException` naming the parameter, and the connection is kept; anywhere else, a
  `PlsqlExecutionException` naming the call, as in `SCHEMA.PKG.ROUTINE: the Oracle driver failed itself in ...`, and
  the connection is discarded. The original is the cause. A failure inside `execute()`, which #137 handled, now names
  the call too. The errors page says when calling again is safe. Building an object type or a
  collection kept its message, now for any runtime exception of the driver, not only an `IllegalArgumentException`.
- `penitent-test`: an `IN OUT` parameter is matched by the value that came in, in a stub and in `verify`
  ([#150](https://github.com/rponte/penitent/issues/150)). A `PlsqlOut` given for it counted as `any()`, so
  `verify(mock).stamp(PlsqlOut.of("raw"))` passed whatever came in, and a stub with it matched any call. It now matches
  by the value it holds, `new PlsqlOut<>()` matching SQL `NULL`; `verify` compares the value recorded at the call,
  not what the `PlsqlOut` holds afterwards. `inOut(cameIn, goesOut)` stubs both ends; `out(value)` still sets it
  whatever came in; `isNull()` and a plain `null` match SQL `NULL` coming in, as `new PlsqlOut<>()` does. On a pure
  `OUT`, which nothing comes in through, a `PlsqlOut` with a value or `inOut` is refused, and `out(value)` is refused
  in `verify`, where it counted as `any()`.
  **Upgrading:** such a stub or `verify` now checks the value: give `any()` where any value was meant.
- A date beyond Oracle's range, from January 1, 4712 BC to December 31, 9999, is refused before the call, with a
  `PlsqlMappingException` that names the value and where it is: a parameter, an attribute, an element or a block's
  parameter ([#142](https://github.com/rponte/penitent/issues/142)). It went in, and Oracle stored it: the year 10000
  as a date Oracle cannot format (`ORA-01801`), and, from the year 15600 on, another, valid date, such as the year 20
  for 25620, since the century goes in one byte. This came from the library's own encoding of `DATE` and `TIMESTAMP`
  since 0.23.0 with drivers 21 and 19, and from driver 23's own, which the library's matches; drivers 21 and later
  also stored a `TIMESTAMP WITH TIME ZONE` beyond the range invalid. `java.util.Date` and `java.sql.Timestamp`, which
  the drivers already refused, now fail the same way on every driver. **Upgrading:** a call that sent such a date
  failed silently; it now fails. A value already stored is read as it is.
- `penitent-test`: a stub's date before Christ is the day the core sends for the same value
  ([#142](https://github.com/rponte/penitent/issues/142)). A `DATE` literal was a year later, the year 0 (1 BC) did not
  compile, and a `TIMESTAMP` literal lost its era, so a BC year became a year after Christ.
- A parameter's value that its Oracle type does not hold, such as a `Period` with days for an
  `INTERVAL YEAR TO MONTH`, now names the parameter in its message, as `NaN` for a `NUMBER` already did:
  `P_VALUE is INTERVAL YEAR TO MONTH: Period P1Y2M3D has days, ...`.
- An error the driver raises itself, in the client, or a failure of the driver itself, is a `PlsqlExecutionException`,
  never a `PlsqlRoutineRaisedException` ([#141](https://github.com/rponte/penitent/issues/141)). Only an error the
  database sent can be the routine's: the driver keeps Oracle's report of it, an `OracleDatabaseException`, as its
  cause. Before, a code outside the driver's old range, such as driver 23's `ORA-18722`, and a failure of the driver
  itself, which Penitent wraps with code 0 after discarding the connection, such as driver 19 reading a `JSON`
  column, were reported as the routine's. **Upgrading:** a `catch (PlsqlRoutineRaisedException e)` no longer catches
  them; catch `PlsqlExecutionException`, its parent.
- A number beyond `NUMBER`'s range, too large or too small, is refused before the call with a `PlsqlMappingException`
  that names the value and where it is, the same on every driver
  ([#141](https://github.com/rponte/penitent/issues/141)). The driver refused it while binding, with a message and a
  SQLState of each driver's own, and a `Double` escaped as a bare `IllegalArgumentException`. A `BINARY_DOUBLE` or a
  `BINARY_FLOAT` takes it. **Upgrading:** such a call failed with a `PlsqlExecutionException`; it now fails with a
  `PlsqlMappingException`, which is not one.

## [0.31.0]

Changing PL/SQL under a running application, and stubs of everything a call sends. A routine or a type that changed
since a proxy described it now says so, and a new page explains what a deploy does to the calls, and how a pool
recovers. A block's types resolve as PL/SQL resolves them. The mocks stub standalone routines, records, `%ROWTYPE` and
`INDEX BY`, write and match every scalar type, and are measured on Oracle 21c and 19c, besides 23ai.

### Upgrading from 0.30.0

1. `penitent-test`: apply `penitent-mock-schema.sql` again, now version 2, or call `PlsqlMocks.prepare`. Until then,
   `begin()` refuses the schema, saying so.
2. `penitent-test`: to stub a standalone function or procedure, a DBA runs `ALTER USER <schema> ENABLE EDITIONS FOR
   FUNCTION` and `FOR PROCEDURE`, as `penitent-mock-admin.sql` now does. Stubs of packages need nothing.
3. `penitent-test`: `thenRaise("NO_DATA_FOUND")` becomes `thenRaise(PredefinedError.NO_DATA_FOUND)`, and
   `when(() -> m.p(...))` becomes `doNothing().when(m).p(...)`.
4. A JavaBean with both `isX()` and `getX()` for one property is refused: keep one of them.
5. With `penitent-spring`, a routine that changed since the proxy described it fails with a `PlsqlMappingException`,
   no longer a `BadSqlGrammarException`.

### Added

- A block's `@PlsqlType` and `resultType` resolve a type as PL/SQL does: of another schema, as `OTHER.TYPE_T`,
  `OTHER.PKG.RECORD_T` or `OTHER.TABLE%ROWTYPE`, and through a private or public synonym of a type, a package or a
  table. They were looked up in the session's schema only, and `OTHER.TYPE_T` was read as a type of a package `OTHER`.
- `penitent-test`: a stub matches, and `verify` counts, an argument by value for every scalar type a stub writes:
  text of any length and LOBs, compared with `DBMS_LOB.COMPARE`, bytes, time zones, intervals and the binary
  numbers, and an enum, a `UUID`, a `@PlsqlBoolean`, a `java.util.Date` and a converter, through the parameter's
  mapping. `verify` binds the value matched, rather than writing it in the query.
- `penitent-test`: a stub returns, and sets as an `OUT`, time zones, intervals, a `RAW`, a `BLOB` up to 16 KB and a
  `CLOB` above 32 KB, which were refused or did not compile. They are written as `TIMESTAMP` literals with an offset
  or a region, `TO_DSINTERVAL` and `TO_YMINTERVAL`, `HEXTORAW`, and `TO_CLOB` pieces joined with `||`.
- `penitent-test`: a stub's value, returned or set as an `OUT`, goes through the application's mapping, as a call
  would send it: an enum, a `UUID`, a `java.util.Date`, a `java.sql.Timestamp`, an `Optional` and a converter on the
  method or the parameter, which were refused or not applied, now work.
- `penitent-test`: a stub can return a `RECORD` of a package, a `%ROWTYPE` and an `INDEX BY PLS_INTEGER`, and set
  one as an `OUT`, which were refused for having no constructor in PL/SQL. They are written as qualified expressions:
  an `INDEX BY` with named indexes, and a `%ROWTYPE` as a `RECORD` of the table's columns that the mocks declare in
  the test's edition, which Oracle assigns to it. A collection of records, which was refused too, works as well.
- `penitent-test`: the mocks are measured on Oracle 21c and 19c, besides 23ai. On 19c, the Autonomous Database Free
  needs no change: its `ADMIN` runs `penitent-mock-admin.sql`. The module's tests, skipped on both until now, pass
  there.
- `penitent-test`: stubs of standalone functions and procedures, outside any package, from an interface with
  `@PlsqlSchema`, with the same API as a routine of a package. The whole routine is rewritten in the test's edition.
- `penitent-test`: `PlsqlError`, the exception a stub raises: an Oracle predefined exception, from the enum
  `PredefinedError`, with its code, or an exception a package declares in its spec, from `PlsqlError.declared`, which
  the PL/SQL that calls the routine catches by name. A name that does not exist is reported as the likely mistake.
- `penitent-test`: the `doXxx()` family, as in Mockito, for stubs of procedures: `doNothing()`, `doThrow(code,
  message)` and `doRaise(error)`, as in `doNothing().when(freights).quote(eq("CE"), out(value))`; and
  `doReturn(value)` for functions. The answer comes before the call, so a stub that raises compiles the package once.
- `penitent-test`: `anyInt()`, `anyLong()`, `anyShort()`, `anyByte()`, `anyDouble()`, `anyFloat()` and `anyBoolean()`
  match any value of a parameter of a primitive type, in a stub and in `verify`. `any()` returns `null`, which Java
  unboxes before the call reaches the mock, and failed with a `NullPointerException`.

### Changed

- A routine or a type that changed in the database after a proxy described it, as a deploy under a running
  application does, is described again when a call fails because of it. A call that failed with `PLS-00306`,
  `PLS-00222` or `PLS-00302`, or with `ORA-03101` or 21c's `ORA-00600` for a composite, now throws a
  `PlsqlMappingException` that says the routine or the type changed since the proxy described it, and what no longer
  fits, as a new proxy would, rather than Oracle's raw error until a restart. `ORA-17049` stays a
  `PlsqlExecutionException`, with its code, and says that the driver keeps the old type in each connection until it is
  renewed. The call is never repeated. With `penitent-spring`, such a failure was a `BadSqlGrammarException`, from
  Oracle's `ORA-06550`; it is now a `PlsqlMappingException`, which no `PlsqlExceptionTranslator` sees, as every
  mapping error, and as a new proxy would throw.
- A JavaBean with both `isX()` and `getX()` for one property is refused, naming both, where the library used one of
  them without saying which: they may answer differently, as a `boolean` and a `Boolean` that is `null`.
- `penitent-test`: a script that replaces a package spec without its body compiles the body in the test's edition at
  its end, and is refused, with the body's errors, when the body no longer fits the spec, which would otherwise fail
  with `ORA-04063` at the first call.
- `penitent-test`: a script refused because the schema does not edition its type, as a synonym in a schema prepared by
  `penitent-mock-admin.sql`, also warns that the `ALTER USER` it asks for fails with `ORA-38819` when an object without
  editions depends on one of them, and that `FORCE` would leave that object `INVALID`.
- `penitent-test`: `penitent-mock-schema.sql` is version 2: `PENITENT_MOCK_CALLS.ARGS` and the argument of
  `PENITENT_MOCK.record` are `CLOB`s. A schema prepared by version 1 is refused by `begin()`, asking for the script to
  be applied again, which `PlsqlMocks.prepare` does; the script drops the table of version 1, which holds only the
  calls of tests, and creates it again. It finds that table in the session's current schema, so another user may
  apply it with the current schema set to the owner, as a migration tool such as Flyway does.
- `penitent-test`: `penitent-mock-admin.sql` also enables editions for functions and procedures, each in a statement
  of its own, for stubs of standalone routines. A schema prepared before keeps working for stubs of packages; a stub of
  a standalone routine there is refused, saying what a DBA has to run.

### Removed

- The call log's `Type names from` line, which named the internal class that gives types other names in a test with
  mocks. It showed up once, at the first call that built a composite value, as if it were about that call; each call
  that binds a type by another name still shows it, with `-> type name`.
- `penitent-test`: `thenRaise(String)`, replaced by `thenRaise(PlsqlError)`: `thenRaise("NO_DATA_FOUND")` becomes
  `thenRaise(PredefinedError.NO_DATA_FOUND)`.
- `penitent-test`: `when(Runnable)`, the lambda that stubbed a procedure, replaced by the `doXxx()` family:
  `when(() -> m.p(...))` becomes `doNothing().when(m).p(...)`, and `when(() -> m.p(...)).thenThrow(code, message)`
  becomes `doThrow(code, message).when(m).p(...)`.

### Fixed

- `NaN` and the infinities sent to a `BINARY_DOUBLE` or a `BINARY_FLOAT` parameter failed in the driver, with a
  `NumberFormatException` or an overflow, since the value was bound as a `NUMBER`. Such a parameter is bound with its
  type now, and a block binds a `NaN` or an infinity as a `BINARY_DOUBLE`. Sent to a `NUMBER`, which holds neither,
  the value is refused before the call, naming the parameter.
- A `%ROWTYPE` of a table with an invisible column failed to bind, asking the Java type to cover that column, which
  PL/SQL leaves out of a `%ROWTYPE`. It is left out now.
- A `%ROWTYPE` with a column of an object type or a collection failed to bind, with `ORA-17059` when sending it and a
  conversion error when reading it: its columns were all taken as scalars. Such a column now binds as the attribute
  of an object type does.
- An OBJECT, a package RECORD, a `%ROWTYPE` or a collection whose name needs quotes for more than its case, such as
  `CREATE TYPE "Two Words_T"`, failed with `ORA-17060` or `ORA-17074`: on driver 23 for every form, and on drivers 21
  and 19 for a `%ROWTYPE`. Such a name is now bound with every part in quotes, the owner included, which every driver
  resolves. A mixed-case name, such as `"Mixed"`, already bound, since the driver reads a name with its exact case.
- `penitent-test`: a stub that returns an object type with a `TIMESTAMP WITH TIME ZONE` or `WITH LOCAL TIME ZONE`
  attribute, refused as "a oracle.sql.TIMESTAMPTZ cannot be written as PL/SQL", and one with a `BOOLEAN` attribute on
  Oracle 23ai, whose body did not compile with `PLS-00306`, since the driver gives the attribute as a number.
- `penitent-test`: a stub of a composite type whose quoted name holds a dot, such as `"Dot.T"`, or of a type of a
  package whose name holds one, did not compile: the driver gives such a name without its quotes, and the mocks cut it
  at every dot. They now read it in the dictionary, and refuse, naming both, the rare name the driver gives two types.
- `penitent-test`: dropping the test's edition at `end()` failed now and then on Oracle 19c, on the Autonomous
  Database, with `ORA-00060`, a deadlock, or `ORA-00604` over `ORA-04043`. The drop is tried again on those errors, up
  to 3 times, with a warning in the log each time; any other error still fails at once.
- `penitent-test`: a call to a stubbed routine failed with `ORA-40478` when its arguments, recorded for `verify`,
  went above 4,000 bytes, such as a `VARCHAR2` of 5,000 characters or a large `CLOB`. The arguments are recorded in a
  `CLOB` now, and the message of a call no stub matches shows their first 1,500 characters.
- `penitent-test`: a stub that returned a `Boolean` for a routine mapped with `@PlsqlBoolean`, or as `1` or `0`,
  generated a body that did not compile, writing `TRUE` where a `VARCHAR2` or a `NUMBER` was due. A stub that
  returned `NaN` or an infinity failed with a `NumberFormatException`. Both are written as a call would send them now.
- `penitent-test`: a routine stubbed in one test through two interfaces that bind it differently, by position and by
  name or in another order, lost the stubs of the first interface without a word. It is now refused with a clear
  message, and the stubs made before it still answer.
- `penitent-test`: a stub of a routine bound by name failed to find the routine in the body, when the Java method
  declared its parameters in another order than the routine, or left out one with a `DEFAULT`.
- `penitent-test`: on Oracle 21c, a stub of a routine with a `BOOLEAN` parameter failed to compile, with
  `PLS-00382`: the call was recorded through SQL, which takes a `BOOLEAN` only from 23ai on. It is now recorded as
  `'true'` or `'false'`, and `verify` compares it as that text, on every version.

## [0.30.0]

The mocks reach further. A stub answers with object types and collections, a routine that takes or returns a
`%ROWTYPE` works in a test with mocks, and a script replaces a view, a package, a standalone routine or a synonym in
the test's edition, with `applyScript` or `@PlsqlMockScript`. Measured on Oracle 23ai.

### Added

- `penitent-test`: `applyScript` and `applyScriptText` apply a script in the test's edition, to replace a view, a
  package, its body, a function, a procedure or a synonym that only the test sees. The script is read as SQL*Plus
  reads it, and every statement is checked before any runs: anything that would reach the database outside the
  edition is refused. The admin script now enables editions for views too, in a statement of its own.
  `@PlsqlMockScript` applies them from the test class and method, with the JUnit 5 extension and with
  `@EnablePlsqlMocks`.
- `penitent-test`: a stub can return an object type or a collection, and set one as an `OUT`, with `thenReturn` and
  `out(value)`, mapped as the application maps them. The value is written as a PL/SQL constructor, which Java and
  PL/SQL calling the routine both get. A `RECORD`, a `%ROWTYPE` and an `INDEX BY` have no constructor, and are
  refused before compiling.

### Changed

- `penitent-test`: `penitent-mock-admin.sql` enables editions for views too, in a statement apart from the packages'.
  A schema prepared with 0.29.0 keeps working for stubs; to replace a view with a script, a DBA runs
  `ALTER USER <schema> ENABLE EDITIONS FOR VIEW`, which cannot be undone.

### Fixed

- `penitent-test`: a stub of a routine that takes an object type, a collection or a record no longer fails to
  compile with `ORA-00939`. Such a parameter is matched with `any()`, and another matcher on it is refused with a
  clear message.
- `penitent-test`: a routine that takes or returns a `%ROWTYPE`, or a collection of them, can be called in a test with
  mocks, stubbed or not. It failed with `ORA-17060`, since Oracle cannot describe `TABLE%ROWTYPE` to the driver in the
  test's edition; the record now binds there by a subtype of it, compiled into the edition. The call log shows the
  name, at `DEBUG`.

## [0.29.0]

Mocking PL/SQL in tests. A new module, `penitent-test`, stubs a routine of a package in an integration test, in the
style of Mockito, from the same interface the application calls it through, and a new Testing page shows how to test
code that calls PL/SQL, with and without mocks. Measured on Oracle 23ai.

### Added

- `penitent-test`, a new module that stubs a routine of a package in an integration test, in the style of Mockito,
  from the same interface the application calls it through: the stub is real PL/SQL, compiled into an edition of the
  test's own, so Java and other PL/SQL calling the routine see it, while the rest of the package stays real. It works
  with JUnit 5 (`PlsqlMockExtension`), with Spring (`@EnablePlsqlMocks`) and on its own. Measured on Oracle 23ai; the new Testing page
  shows how to test code that calls PL/SQL, with and without mocks, and architecture decision 0001 has the design.
  The mocks log what they do under `io.github.rponte.penitent.mock`.

## [0.28.0]

Interfaces Spring wraps. An interface with `@Transactional`, `@Validated`, Resilience4j or advice of the application
now works with validation at startup, `validate` and the views of `using`, and the Spring page shows Bean Validation,
Resilience4j and `@Transactional` on interfaces, all measured.

### Fixed

- An interface that Spring wraps in a proxy of its own, for `@Transactional`, `@Validated`, Resilience4j or advice of
  the application, no longer breaks validation at startup, `PlsqlPackages.validate`, `tx.using` or
  `PlsqlPackages.using` with "is not a proxy created by PlsqlPackages". A view keeps every layer Spring put around the
  bean, in the same order, and runs on its connection; inside a `PlsqlTransactions` block, a `@Transactional` method of
  the view is refused, as any Spring transaction there is.

### Added

- The Spring page shows `@Transactional` on an interface's methods, measured: alone, inside another transaction,
  with `REQUIRES_NEW`, and refused inside a `PlsqlTransactions` block.
- The Spring page shows Bean Validation and Resilience4j on interfaces, both measured: constraints on parameters are
  checked before the call reaches the database, `@Valid` cascades into records, and constraints on the return value
  are checked after the call; `@Retry` and `@CircuitBreaker` work as on any bean, with advice on what to retry and
  where, inside a transaction.

## [0.27.0]

One transaction model per application. In a Spring application, `PlsqlTransactions` and Spring's transactions
refuse to overlap, instead of splitting the work in two, and the transactions page shows how to move to Spring's.

### Changed

- In a Spring application, `PlsqlTransactions` and Spring's transactions no longer split the work in two without a
  word. With `penitent-spring`, a block inside a Spring transaction, a Spring transaction inside a block, and an
  interface of `penitent-spring` called inside a block without `tx.using` each fail with an `IllegalStateException`
  that says what to do, before anything runs. A block outside Spring's transactions keeps working as before. The
  transactions page shows how to move from `PlsqlTransactions` to Spring's transactions, one construct at a time.

## [0.26.0]

Oracle 19c. The whole suite runs against Oracle 19c as well as 21c and 23ai, with every driver from 19 to 23,
covering every Oracle Database release Oracle still supports.

### Changed

- Oracle 19c is supported: every build also runs the whole suite against it, with every driver from 19 to 23, on
  Oracle's Autonomous Database Free, the 19c image Oracle publishes for anyone to pull. It behaves as Oracle 21c, with
  no change in the library: `BOOLEAN` exists only in PL/SQL, and driver 23 reads a `null` `BOOLEAN` that comes back as
  `true` or `false`, with the same warning and the same ways around it.

## [0.25.0]

Oracle 21c. The whole suite runs against Oracle 21c as well as 23ai, with every driver from 19 to 23, and the
compatibility page has a new section on database versions.

### Changed

- Oracle 21c is supported: every build also runs the whole suite against it, with every driver from 19 to 23. Before
  23ai, `BOOLEAN` exists only in PL/SQL, where it works as on 23ai. Driver 23 reads a `null` `BOOLEAN` that comes back
  from such a database as `true` or `false`; Penitent cannot read it right, so it logs a warning, once per method, and
  the compatibility page lists the ways around it, such as the driver of the database's version or the value handed
  back as `VARCHAR2`, which still reads into a `Boolean`.

## [0.24.0]

Driver 19. Every Oracle JDBC driver from 19 to 23 now gives the same results against Oracle 23ai: where driver 19
lacks the `java.time` conversions of the two types with a time zone, or gets one of them wrong, the library reads and
builds their bytes itself. The README and the documentation's home page are rewritten to show what Penitent saves over
plain JDBC and Spring's `SimpleJdbcCall`.

### Changed

- Driver 19 is supported: every build also runs the whole suite with `ojdbc10` and `ojdbc8` 19.33.0.0, against Oracle
  23ai. Driver 19 has no `java.time` methods for the two types with a time zone, and stores a `TIMESTAMP WITH LOCAL
  TIME ZONE` attribute or collection element at the value's local time without its offset, three hours off for
  10:30-03:00; the library reads and builds those bytes itself. As with driver 21, the one thing it cannot do is read
  a `BOOLEAN` column in a cursor.
- The README, the documentation's home page and the comparison with JDBC are rewritten: type-safe calls checked
  against the database, a quick start with a package, its interface and the log of a call, and what plain JDBC and
  Spring's `SimpleJdbcCall` each leave to you.

## [0.23.0]

Java 17, and the drivers before 23. The library is compiled for Java 17 and tested on it and on Java 21, with every
artifact of driver 23, `ojdbc17`, `ojdbc11` and `ojdbc8`, and with driver 21, against Oracle 23ai. Where driver 21
behaves differently, the library works around it, with the same result on both; the
[compatibility table](https://rponte.github.io/penitent/compatibility/#driver-versions) lists each difference, and
the one it cannot work around. On the way, a negative `Duration` of whole seconds now reaches the database as itself,
which driver 23 got wrong.

### Fixed

- Reading a `TIMESTAMP WITH LOCAL TIME ZONE` no longer depends on the driver unwrapping the pool's connection by
  itself: before driver 23, it failed with a `ClassCastException` behind a pool such as Hikari's.
- A `LocalDateTime` or `LocalDate` no longer depends on the driver version to cross a `DATE` or `TIMESTAMP` without
  the JVM's time zone: the library builds and reads the bytes itself. Before driver 23, a local time that zone skips,
  such as 02:30 on the day daylight saving time starts, became 03:30 without any error, and a day without midnight
  got 01:00.
- A negative `Duration` of whole seconds, such as -1 second, reaches the database as itself. Driver 23 wrote it
  with one second less and -1,000,000,000 nanoseconds, which `to_char` and `extract` read as written: -1 second
  became `-0 00:00:00`, and the seconds of -1 minute became -60.
- A native `BOOLEAN` binds on every driver version: it goes as `OracleTypes.PLSQL_BOOLEAN` instead of
  `Types.BOOLEAN`, which drivers before 23 refuse with "Invalid column type: 16". A `null` that comes back is `null`
  on every version too: driver 21 reads it as `false`.
- A `%ROWTYPE` binds on every driver version, with the owner in quotes: before driver 23, the driver put the whole
  name in quotes, and `SCHEMA.TABLE%ROWTYPE` failed with "Unable to resolve type".
- Before driver 23, a cursor with a `BOOLEAN` column made the driver fail with an `AssertionError` and left the
  connection unusable in the pool, so the next call on it failed with "Protocol violation". The call now fails with a
  `PlsqlExecutionException` that explains the cause and the way around it, and the connection is discarded.

### Changed

- Java 17 is the minimum version, instead of 21: the library is compiled for Java 17, and every build runs the tests
  on Java 17 and on Java 21.
- The `ojdbc11` and `ojdbc8` flavors of the Oracle driver are tested too, not only `ojdbc17`: every build runs the
  whole suite with each of them, at the driver version of the Spring Boot BOM.
- Driver 21 is supported: every build also runs the whole suite with `ojdbc11` and `ojdbc8` 21.24.0.0, against Oracle
  23ai. The one thing it cannot do is read a `BOOLEAN` column in a cursor; the compatibility table lists what differs
  and what the library does about it.
- A `Period` with days, which `INTERVAL YEAR TO MONTH` does not store, is refused with `PlsqlMappingException`
  before the call, instead of the driver's `IllegalArgumentException`.

## [0.22.0]

Transactions without Spring, and error messages with one shape. `PlsqlTransactions` runs a block in one transaction
in the core alone, `PlsqlPackages.using` binds an interface to a connection you manage, and every mapping error of a
method now starts with the method and its parameter types. The documentation is published at
[rponte.github.io/penitent](https://rponte.github.io/penitent/), with the Javadoc at
[/api](https://rponte.github.io/penitent/api/).

### Added

- `PlsqlPackages.using(proxy, connection)`: a view of an interface bound to a connection of the application's, so
  that its calls take part in a transaction the application, or its framework, controls. It shares the interface's
  dictionary cache and settings, and never closes, commits or rolls back the connection. See
  [Transactions and connections](https://github.com/rponte/penitent/blob/main/docs/transactions.md).
- `PlsqlTransactions`, a minimal and explicit transaction for the core alone: `run` and `runWithResult` commit when
  the block returns and roll back when it throws, keeping the exception as thrown. Interfaces take part through
  `tx.using`, plain JDBC through a `tx.connection()` that refuses to end the transaction, and every way of leaving the
  transaction unnoticed is refused.
- `PlsqlFailure.Phase.TRANSACTION`, for a failure to begin, commit or roll back a `PlsqlTransactions` block.

### Changed

- Every mapping error of a method has one shape: `method(types): detail`, as in
  `countOrders(long, String): parameter customerId looks for P_CUSTOMER, which …`. The parameter types tell overloads
  apart, and a parameter is named with its routine, as in `P_ORDER_ID of SHOP.ORDERS_PKG.PLACE_ORDER`. Code that
  matches the text of these messages needs to follow.
- The routines listed after `Available:` appear once each, instead of once per overload, and the versions of an
  overloaded routine are shown as `(P_VALUE NUMBER) RETURN VARCHAR2`, without a `null` for the return value.

## [0.21.0]

The first public release, and the first on Maven Central. Penitent maps Oracle PL/SQL packages to Java interfaces,
driven by the database dictionary: see the [README](https://github.com/rponte/penitent#readme) and the [documentation](https://github.com/rponte/penitent/tree/main/docs).

### Fixed

- A `LocalDateTime` or `LocalDate` no longer depends on the JVM's time zone. In a zone with daylight saving time, a
  local time that the zone skips, such as 02:30 on the day the clocks jump, used to move an hour without any error,
  and a day without midnight was stored at 01:00.
- A `TIMESTAMP WITH TIME ZONE` attribute of an OBJECT, read into a `ZonedDateTime`, keeps the region instead of only
  the offset.

### Changed

- Spring Boot 4.1.2 for the versions the library is built and tested with.

[Unreleased]: https://github.com/rponte/penitent/compare/v0.38.0...HEAD
[0.38.0]: https://github.com/rponte/penitent/compare/v0.37.0...v0.38.0
[0.37.0]: https://github.com/rponte/penitent/compare/v0.36.0...v0.37.0
[0.36.0]: https://github.com/rponte/penitent/compare/v0.35.0...v0.36.0
[0.35.0]: https://github.com/rponte/penitent/compare/v0.34.0...v0.35.0
[0.34.0]: https://github.com/rponte/penitent/compare/v0.33.0...v0.34.0
[0.33.0]: https://github.com/rponte/penitent/compare/v0.32.0...v0.33.0
[0.32.0]: https://github.com/rponte/penitent/compare/v0.31.0...v0.32.0
[0.31.0]: https://github.com/rponte/penitent/compare/v0.30.0...v0.31.0
[0.30.0]: https://github.com/rponte/penitent/compare/v0.29.0...v0.30.0
[0.29.0]: https://github.com/rponte/penitent/compare/v0.28.0...v0.29.0
[0.28.0]: https://github.com/rponte/penitent/compare/v0.27.0...v0.28.0
[0.27.0]: https://github.com/rponte/penitent/compare/v0.26.0...v0.27.0
[0.26.0]: https://github.com/rponte/penitent/compare/v0.25.0...v0.26.0
[0.25.0]: https://github.com/rponte/penitent/compare/v0.24.0...v0.25.0
[0.24.0]: https://github.com/rponte/penitent/compare/v0.23.0...v0.24.0
[0.23.0]: https://github.com/rponte/penitent/compare/v0.22.0...v0.23.0
[0.22.0]: https://github.com/rponte/penitent/compare/v0.21.0...v0.22.0
[0.21.0]: https://github.com/rponte/penitent/releases/tag/v0.21.0
