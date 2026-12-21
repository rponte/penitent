# 0002. Each scalar Oracle type as a class of its own

- **Status:** Proposed, 2026-12-20. To discuss in [#513](https://github.com/rponte/penitent/issues/513) before any code.
- **Module:** `penitent-core`, and `penitent-test` through it.

## Context

Penitent converts a scalar value between a Java type and an Oracle type on every path a value takes: a parameter
`IN`, `OUT` and `IN OUT`, a return value, an OBJECT's attribute, a RECORD's field, a collection's element, a block's
bind, a cursor's column, a stub's value. What it does is decided along several axes, each in its own place, not by
the Oracle type:

| Where | Decides |
|---|---|
| `OracleScalar` | which family a type is, from the dictionary's spelling: `NUMBER(10,0)`, `PLS_INTEGER` and `INTEGER` are integers |
| `TextConversions` | what each type takes ([#507](https://github.com/rponte/penitent/issues/507)), the refusals of a pair, a text to a number or an interval, a decimal to an integer |
| `ScalarCodec` and the built-in converters | Java to JDBC and back, by the Java type |
| `ScalarCodec.temporalRefusal` | a time zone where the type has none, or none where it has one |
| `OracleNumberLimits`, `OracleDatetimeLimits`, `IntervalText`, `DeclaredLength`, `DatabaseCharset` | the checks of a value: range, precision, declared length, character set |
| `Jdbc`, `DriverProfile` | the JDBC type to bind and register, and what each driver does differently |
| `RoutineCall`, `TypeBinding`, `BlockCall`, `CursorBinding` | the path, with a type's own cases inside: a `CHAR`'s padding ([#216](https://github.com/rponte/penitent/issues/216)), a `BOOLEAN` with an older driver, a `LONG` |

Two costs follow:

- **Everything about one type is in half a dozen files.** To know what a `BINARY_FLOAT` takes, how its value is
  checked, and how it is bound as a parameter and as an attribute, one reads `OracleScalar`, `TextConversions`,
  `ScalarCodec`, `FloatConverter`, `Jdbc` and `TypeBinding`.
- **A rule of a type kept in one path is missed in another.** The probe of #507, 34 Java types against 19 Oracle
  types on every path, on 23ai, 26ai, 21c and 12.2 with drivers 19, 21 and 23, found four such bugs, the same on every
  combination:

  - [#508](https://github.com/rponte/penitent/issues/508): a `BINARY_DOUBLE` or `BINARY_FLOAT` attribute or element
    takes only the Java type of its own width, where a parameter takes any number;
  - [#509](https://github.com/rponte/penitent/issues/509): a collection of `CLOB`, `NCLOB` or `BLOB` cannot be sent,
    where an attribute of the same type can;
  - [#510](https://github.com/rponte/penitent/issues/510): a `TIMESTAMP WITH LOCAL TIME ZONE` works as an `IN` and an
    `OUT`, and fails as an `IN OUT` with `ORA-17012`;
  - [#511](https://github.com/rponte/penitent/issues/511): a `Boolean` to a `CLOB` works as an `IN`, and fails as an
    `IN OUT` with `ORA-17012`.

Other libraries give each database type its own class. Hibernate 6 splits a basic type into a `JavaType` and a
`JdbcType`, and a `JdbcType` gives the binder and the extractor of its database type. jOOQ's `Binding` has a method
for each context a value crosses: a statement's bind, a `CallableStatement`'s output, a `ResultSet`'s column, and a
user-defined type's `SQLOutput` and `SQLInput`, which are Penitent's attributes. Both are known from their public
documentation.

## Decision

Proposed: a sealed interface, `OracleType`, with a class per family of scalar Oracle type, each owning the rules of
its type on every path. `OracleScalar` stays as what it is, the description the dictionary or a cursor's metadata
gives.

<!-- snippet: untested -->
```java
/** What the dictionary says of a value's type: its name, its precision and scale, its declared length. */
record OracleScalar(String type, String plsType, Integer precision, Integer scale, Integer length, String charUsed) {
}

sealed interface OracleType permits OracleNumber, OracleBinaryFloat, OracleText, OracleClob, OracleRowid,
        OracleDate, OracleTimestamp, OracleTimestampTz, OracleIntervalDs, OracleIntervalYm, OracleRaw,
        OracleBlob, OracleBoolean {

    /** The type a description is, resolved once, as the routine is described, and kept with it. */
    static OracleType of(OracleScalar declared) { ... }

    /** As a message names it: "a NUMBER(10,0)", "an INTERVAL DAY(2) TO SECOND(6)". */
    String shown();

    // the type: what it takes, sent, read or both ways, with the refusals of its own and their messages
    String refusal(Class<?> javaType, Direction direction);

    // the value: its range, precision, declared length, character set, exactness; a text to a number or an interval
    Object toSend(Object value, Where where);

    // the path: how a value goes in and comes out of each context, as jOOQ's Binding does
    void bind(ParameterSlot slot, Object value);             // a CallableStatement's parameter, IN, OUT, IN OUT
    Object toStructOrArray(Object value, Connection connection); // an attribute, a field, an element
    Object read(Object raw, Class<?> target, Where where);   // a return value, an OUT, an attribute, an element, a column
}
```

1. **One class per family,** not per name: `OracleNumber` is a `NUMBER`, a `NUMBER(p,s)`, a `PLS_INTEGER`, an
   `INTEGER` and the other integer subtypes, holding the description to tell them apart where it matters.
2. **Three kinds of rule, three groups of methods.** The type's rules, which hold whatever the value (#507); the
   value's rules, which hold whatever the path (`OracleNumberLimits`, `DeclaredLength`, `IntervalText`, the exactness
   of #508); and the path's, which differ by context (a `CallableStatement`'s bind and registration, a `Struct`'s or
   an `Array`'s conversion). Keeping them apart is what keeps a class small: a rule of the type or of the value is
   written once and holds on every path.
3. **The paths ask the type.** `RoutineCall`, `TypeBinding`, `BlockCall` and `CursorBinding` keep the order of a call,
   and stop testing what a type is: an `if (scalar.isBoolean())` becomes a call on the type.
4. **The Java side stays as it is.** The built-in converters, by Java type, and the application's `PlsqlConverter`,
   whose database type the Oracle type checks, as #503 decided: converting is the application's.
5. **A driver's and a database's differences** are facts a type asks of the connection's profiles, as
   [below](#drivers-and-database-versions): the rule stays in the type.
6. **An OBJECT, a RECORD, a `%ROWTYPE` and a collection** keep the rules of their shape, and hand each value they hold
   to its leaf's type, as [below](#composites-and-collections).

### Why the description and the behavior apart

- **A description is data, and comes from several places:** `ALL_ARGUMENTS`, `ALL_TYPE_ATTRS`, a package type's
  fields, a cursor's `ResultSetMetaData`, a stub's metadata. Each spells a type its own way, `PL/SQL BOOLEAN` before
  23ai, `INTERVALDS` in a cursor. Reading those spellings into one record is a job of its own, tested on its own.
- **A behavior is chosen once from a description,** and the same class serves every description of its family: a
  `NUMBER(10,0)` attribute and a `PLS_INTEGER` parameter are both an `OracleNumber`, which reads the precision and
  scale from the description it holds.
- **A description is cached with the routine's metadata,** which a shared cache may one day hold; a behavior then
  holds no state of its own beyond the description, and a class may be a singleton where its type has no precision.
- **The tests split the same way:** a description by what the dictionary gives on each version, a behavior by what a
  type does with a value on each path.

Merging them, a class per type that is also its description, is the open question below.

### Drivers and database versions

A type varies by version in two ways, and each has its place:

- **How the type is spelled** varies with the database and the source: `PL/SQL BOOLEAN` in `ALL_ARGUMENTS` before
  23ai, `INTERVALDS` in a cursor's metadata. It is resolved once, as a description becomes a type in
  `OracleType.of`, and no rule sees it.
- **What is done with a value of the type** varies with the driver and the database. A type asks the connection's
  profiles, the driver's and the database's dialect, [below](#a-dialect-for-each-oracle-version), which answer
  facts, never rules:

<!-- snippet: untested -->
```java
/** What a connection is: its driver and its database, known as it is first used. */
record Session(DriverProfile driver, OracleDialect dialect) {
}

// DriverProfile: major(), sendsBooleanElements(), readsBooleanColumns(), storesUtcAsRegion(), ...
// OracleDialect: major(), charset(), nationalCharset(), hasSqlBoolean(), timeZoneFileVersion(), ...
```

`Session` reaches a type with the path's context, `Where` and `ParameterSlot`. The differences measured so far, each
a fact of one profile and a rule of one type:

| Measured | The type that owns the rule | The fact it asks |
|---|---|---|
| Drivers before 23 send every element of a collection of `BOOLEAN` as `TRUE` ([#224](https://github.com/rponte/penitent/issues/224)) | `OracleBoolean` | `driver.sendsBooleanElements()` |
| Drivers before 23 do not read a `BOOLEAN` column of a cursor | `OracleBoolean` | `driver.readsBooleanColumns()` |
| Driver 21 reads a `NULL` `BOOLEAN` as `false` | `OracleBoolean` | `driver.major()` |
| Driver 19 stored an offset of zero in the region `UTC` ([#501](https://github.com/rponte/penitent/issues/501)) | `OracleTimestampTz` | `driver.storesUtcAsRegion()` |
| A database in `WE8DEC` puts `¿` for a character it cannot hold ([#460](https://github.com/rponte/penitent/issues/460)) | `OracleText` | `dialect.charset()` |
| A `BOOLEAN` attribute of an OBJECT exists from 23ai on | `OracleBoolean` | `dialect.hasSqlBoolean()` |
| A `LONG` field of a RECORD fails on 12.2 ([#341](https://github.com/rponte/penitent/issues/341)) | `OracleText` | `dialect.carriesLongInRecord()` |
| The 12.2 image's time zone file has old rules ([#500](https://github.com/rponte/penitent/issues/500)) | `OracleTimestampTz` | `dialect.timeZoneFileVersion()` |

- **Not a class per version,** as an `OracleBoolean19` and an `OracleBoolean23`: the differences cross two axes, the
  driver and the database, and a class per pair would multiply four databases by three drivers. The rule stays in one
  class, and its test of a version is a named fact, `sendsBooleanElements()`, rather than an `if (major < 23)`
  repeated where it is needed. When a driver fixes one, one fact changes.
- **Each fact is measured,** as the probe of #507 measured every pair on the eight combinations of database and
  driver, and is tested on its own; the rule is tested with each answer of the fact.
- **Today** the facts are partly in `DriverProfile` and `DatabaseCharset`, and partly in comparisons of a version
  where they are needed. The migration gathers them as the rules move.

### A dialect for each Oracle version

jOOQ's `SQLDialect` and Hibernate's `Dialect` gather what varies between databases: the SQL a library writes, what
a database supports, and which types it has. Both also tell the versions of a database apart, as jOOQ's `ORACLE12C`
to `ORACLE23AI`. Penitent speaks only Oracle, but the same three things vary between its versions, and are decided
today by comparing a version where each is needed:

| Where | What varies | Of a dialect, it is |
|---|---|---|
| `Dictionary`, the hints of a query | before 18 only | the SQL written |
| `Dictionary`, an `IN` list of binds ([#354](https://github.com/rponte/penitent/issues/354)) | before 19 | the SQL written |
| `Dictionary`, another query of the dictionary | before 19 | the SQL written |
| `TypeBinding`, a `LONG` field of a RECORD ([#341](https://github.com/rponte/penitent/issues/341)) | before 18 | what it supports |
| `BlockCall`, the `JSON` type | from 21 on | what it supports, its types |
| `DriverProfile.databaseRefusal`, the oldest version ([#450](https://github.com/rponte/penitent/issues/450)) | before 12 | what it supports |

Oracle 11g, which [0.38.0 prepares](https://github.com/rponte/penitent/issues/450), adds to the three: another
dictionary, fewer features, fewer types. The database's profile above is that dialect:

<!-- snippet: untested -->
```java
sealed interface OracleDialect permits Oracle12, Oracle18, Oracle19, Oracle21, Oracle23 {   // Oracle11 when it comes

    // what the version supports: facts
    boolean hasSqlBoolean();          // 23 on
    boolean hasJsonType();            // 21 on
    boolean carriesLongInRecord();    // 18 on

    // the SQL Penitent writes: a small strategy for each statement that varies, not a method each
    DictionaryQueries dictionary();   // the hints before 18, the IN list before 19 (#354)

    // the types the version has: JSON from 21 on, VECTOR from 23 on
    OracleType typeOf(OracleScalar declared);
}
```

- **One class per major version, each inheriting the one before** and overriding what changed: `Oracle19` is an
  `Oracle18` with another query of the dictionary. A version's differences are then read in one class, where they
  are scattered `if`s today; 11g becomes a class of its own, not a comparison in each place that differs.
- **The driver is not part of it.** jOOQ and Hibernate leave the driver to JDBC; Oracle's is not transparent, as the
  facts above show, and a 23ai database with driver 19 is a combination the probes measure. It stays an axis of its
  own, `DriverProfile`, beside the dialect.
- **Not a god object.** Hibernate's `Dialect` has hundreds of methods. The SQL that varies goes in small strategies,
  as `DictionaryQueries`, which a dialect hands out, and the types in `typeOf`; the dialect itself answers facts.
- **Chosen once per connection**, from the database's version that the driver knows without a round trip, as
  `DriverProfile` is today.

### Composites and collections

A scalar type is a leaf of a tree whose nodes are an OBJECT, a package RECORD, a `%ROWTYPE` and a collection, a
`TABLE OF`, a `VARRAY` or an `INDEX BY`. Their descriptions exist today, from the dictionary, each its own record:

| Node | Description | What it holds |
|---|---|---|
| OBJECT, RECORD, `%ROWTYPE` | `CompositeType`, and `TypeDescription.Composite` with its attributes | its kind, owner, package, name and bind name; each attribute a scalar's `OracleScalar` or another node, by name ([#178](https://github.com/rponte/penitent/issues/178)) |
| a collection | `CollectionType`, and `TypeDescription.Collection` | its bind name and what it holds: an `OracleScalar`, a `CompositeType` or another `CollectionType`; its `INDEX BY` |

No type is common to the three: a collection tells what it holds by which of its fields is not `null`. And the
binding's `Shape` decides, for an attribute, whether it crosses as itself, as a `Struct` or as an `Array`, while the
rules of a leaf inside a `Struct` or an `Array` are applied there again, apart from a parameter's: which is how #508
and #509 happened.

jOOQ and Hibernate, by their public documentation, keep composites and collections in the same system of types as
scalars, and let a node delegate its values to its leaves:

- **jOOQ:** every type is a `DataType`, which tells a UDT or an array apart. An OBJECT, and a package RECORD, becomes a
  generated `UDTRecord`, each attribute a field of its own `DataType`; a `TABLE OF` or a `VARRAY`, an `ArrayRecord`.
  A UDT's `Binding` writes each attribute to an `SQLOutput` and reads it from an `SQLInput` through that attribute's
  own binding. The description comes from a code generator, at build time.
- **Hibernate 6:** a tree of mapping types, a `BasicType` for a leaf, an embeddable for a composite, a plural type for
  a collection. An Oracle OBJECT is an `@Embeddable` with `@Struct`, bound by a struct `JdbcType` that takes each
  attribute through its own `JdbcType`; an `ARRAY` of basics or of structs, by an array `JdbcType`. A PL/SQL RECORD
  and a `%ROWTYPE` have no counterpart: Hibernate maps tables. The description comes from the developer's annotations.

Proposed, on the same lines:

<!-- snippet: untested -->
```java
/** A type as the dictionary describes it: a leaf, or a node of the tree. */
sealed interface OracleTypeDescription permits OracleScalar, CompositeDescription, CollectionDescription {
}

// a node's behavior is its shape only, and each value it holds goes through its leaf's OracleType
final class StructBinder {   // an OBJECT, a RECORD, a %ROWTYPE: each attribute by attribute.type()
}

final class ArrayBinder {    // a collection: each element by element.type(), a nested Array for a collection of them
}
```

- **One sealed family of descriptions,** as `Shape` already is on the binding's side: an attribute has one
  description, and whoever uses it decides by a `switch`, instead of by the fields that are `null`.
- **A node holds no rule of a value.** It walks its attributes or its elements, and hands each value to the leaf's
  `OracleType`, the same one a parameter of that type uses. A `BINARY_FLOAT` attribute (#508) and a `CLOB` element
  (#509) then take what a parameter takes, by construction.
- **A node keeps the rules of its shape,** which are its own: the attributes a class maps, by name
  ([#178](https://github.com/rponte/penitent/issues/178)); a RECORD's `NOT NULL` fields
  ([#436](https://github.com/rponte/penitent/issues/436)); a collection of collections, level by level; an
  `INDEX BY`'s key; a `LONG RAW` that a RECORD does not carry ([#124](https://github.com/rponte/penitent/issues/124)).
- **What is Penitent's own stays:** a description read from the dictionary at run time, with no code generated, and a
  package RECORD and a `%ROWTYPE` as nodes like an OBJECT, which Hibernate does not have.

## Migration

In steps, each changing no behavior, each guarded by the full battery and by the matrix of #507
(`internal.convert.TypeFamiliesTest`, 3,332 cases), and each merged on its own:

1. **The interface and the classes, with `refusal` only.** The table of #507 and the refusals of `TextConversions`
   move into the classes. A structural change: the matrix proves that nothing changes.
2. **`toSend`.** The limits, the declared length, the character set, a text to a number or an interval.
3. **The paths.** `bind`, `toStructOrArray` and `read`, one path at a time. #508 to #511 are the first users, and the
   proof of the design: each becomes a change in one class, which then holds on every path.
4. **The nodes.** `StructBinder` and `ArrayBinder` take what `TypeBinding` does for a value inside a `Struct` or an
   `Array`, delegating it to the leaves; the descriptions become one sealed family.
5. **The dialect.** The comparisons of a version above move into `OracleDialect` and its strategies, as the rules that
   ask them move, and before 11g adds to them.
6. **Measured before and after:** the allocations and the time of a call, as for
   [#236](https://github.com/rponte/penitent/issues/236), where reading a type's name on each check was most of what a
   call allocated. Resolving the type once, as the routine is described, should allocate less than today.

## Alternatives considered

- **Keeping the axes as they are.** Each bug of the kind of #508 to #511 is fixed where it is found, and the next one
  of the kind is found by a probe or by a user. The table of #507 already lives in one function, which helps the type's
  rules, not the value's nor the path's.
- **One central table of rules, by type and path.** All in one place, but one place that every change touches, and a
  type's rules mixed with every other type's: the opposite cost.
- **Classes by Java type only,** as the built-in converters are. The Java side is not where the bugs are: a
  `Double` to a `BINARY_FLOAT` works as a parameter and fails as an attribute, so the rule belongs to the Oracle type
  and the path.
- **A dialect for everything, as Hibernate's.** One object for the SQL, the features, the types and the functions of
  a database grows without bound; here the dialect answers facts and hands out small strategies, and the rules stay
  in the types.
- **An open SPI, for an application's own Oracle types.** A converter already maps an application's type to one
  Penitent carries; a new Oracle type, as `VECTOR`, is Penitent's to add, as one class.

## Consequences

- A type's rules are in one class, and a fix in it holds on every path.
- A new scalar type is one class, its tests, and its entry in `OracleType.of`.
- The paths get shorter, and lose their `if`s on types; they keep what is theirs, the order of a call.
- The migration touches the code every call runs. It is done in steps that change no behavior, and measured.
- `TextConversions` shrinks to what is not a type's: the text of a value read into a `String` (#199).
- A version's differences are read in its dialect, and a new version, 11g or the next, is one class.
- A value inside an OBJECT, a RECORD or a collection follows the rules of its type as a parameter does, by
  construction; a node's own code is its shape.

## Open questions

- **The description and the behavior in one class?** A `record OracleNumber(Integer precision, Integer scale)`
  would be both, with no second object. It costs the separation above: one class per family would parse its own
  spellings from each source.
- **Where the type is resolved and kept:** in `Argument`, in a `TypeBinding`'s attribute, in a cursor's column, once.
- **`JSON` and `XMLTYPE`** keep their own code. Whether `JSON`, which a `String`, a `PlsqlJson`, a `Map` or a `List`
  maps, becomes a leaf, or a node of its own, as a document of objects and arrays is.
- **Minor versions and release updates:** a query of the dictionary costs differently on 12.2 than on 19c
  ([#354](https://github.com/rponte/penitent/issues/354), [#360](https://github.com/rponte/penitent/issues/360)),
  and 19c's release updates add features. Whether a dialect is by major version, with facts that read the minor
  version or the release, or by release.
- **`penitent-test`**, which writes a value as a PL/SQL literal: whether the literal becomes a method of the type too.
