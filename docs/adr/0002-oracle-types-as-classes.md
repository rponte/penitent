# 0002. Each scalar Oracle type as a class of its own

- **Status:** Accepted, 2026-12-22, after the discussion in [#513](https://github.com/rponte/penitent/issues/513).
  Implemented in 0.38.0, after decision 0003's plan, with the dialect brought forward: see
  [Migration](#migration).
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

sealed interface OracleType<D> permits OracleNumber, OracleBinaryFloat, OracleText, OracleClob, OracleRowid,
        OracleDate, OracleTimestamp, OracleTimestampTz, OracleIntervalDs, OracleIntervalYm, OracleRaw,
        OracleBlob, OracleBoolean {

    /** The type a description is, resolved once, as the routine is described, and kept with it. */
    static OracleType<?> of(OracleScalar declared) { ... }

    /** As a message names it: "a NUMBER(10,0)", "an INTERVAL DAY(2) TO SECOND(6)". */
    String shown();

    /** The one Java type its values are, on the database's side: BigDecimal for a NUMBER, String for a VARCHAR2. */
    Class<D> databaseType();

    // the type: what it takes, sent, read or both ways, with the refusals of its own
    Optional<Refusal> refusal(Class<?> javaType, Direction direction);

    // the value, in two hooks, as it is sent and as the path encoded it (#573)
    D sent(Object value, Where where);                        // a text to a number or an interval, a fraction
    Object encoded(Object value, Where where, Session session); // range, exactness, declared length, character set

    // the path: how a value goes in and comes out of each context, as jOOQ's Binding does
    void bind(ParameterSlot slot, D value);                  // a CallableStatement's parameter, IN, OUT, IN OUT
    Object toStructOrArray(D value, Session session);        // an attribute, a field, an element
    D read(Object raw, Where where);                         // a return value, an OUT, an attribute, an element, a column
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

### Typed values and refusals

The methods above are typed: the values a type checks and binds are of its database type `D`, and a refusal is a
value, not a text. Today a rule takes an `Object` and tests what it is, as `hasFraction`, `integral` and `isFinite`
do, and a refusal is a `String`, built whether it is shown or not.

**One database type per family:**

| Family | `D` |
|---|---|
| `OracleNumber` | `Number`, its checks by subtype (#580) |
| `OracleBinaryFloat` | `Float` for a `BINARY_FLOAT`, `Double` for a `BINARY_DOUBLE`, as each carries (#580) |
| `OracleText`, `OracleClob`, `OracleRowid` | `String` |
| `OracleDate`, `OracleTimestamp` | `LocalDateTime` |
| `OracleTimestampTz` | `ZonedDateTime` |
| `OracleIntervalDs`, `OracleIntervalYm` | `Duration`, `Period` |
| `OracleRaw`, `OracleBlob` | `byte[]` |
| `OracleBoolean` | `Boolean` |

A value goes from the application's type to `D` once, by a built-in converter or by the application's
`PlsqlConverter<J, D>`, and from there every rule is written on one type: the exactness of #508 is a method on a
`Double`. Hibernate's `JdbcType` hands out a `ValueBinder<X>` and a `ValueExtractor<X>`, and jOOQ's `Binding<T, U>`
is generic the same way.

**A refusal as a value:**

<!-- snippet: untested -->
```java
sealed interface Refusal permits NotOfFamily, DateToText, TextToDate, TimeZone, NotBytes, ObjectValue {
    /** Built only when it is shown, after "is": "P_ID of SHOP.PKG.F is a NUMBER, which takes a number, ..." */
    String message();
}

record NotOfFamily(OracleScalar oracle, Class<?> javaType, List<String> declare) implements Refusal {
}
```

A test asserts the kind of a refusal and its fields, and the wording once, in one place; `penitent-test` takes the
same refusal; and nothing is built for a pair that is taken, which is every pair of a call that goes.

**Where a value is, as a value too.** A rule and a message need to know where a value is: today a `String` built
before the call, `"P_VALUE of SHOP.PKG.F"`, passed as `what` to `TextConversions.toSend`. `Where` replaces it:

<!-- snippet: untested -->
```java
sealed interface Where permits Parameter, ReturnValue, Attribute, Element, Column {
    String shown();         // "P_VALUE of SHOP.PKG.F", "element 2 of TAGS of SHOP.ORDER_T": built only when shown
}

record Parameter(RoutineName routine, String name, InOut mode) implements Where {}
record ReturnValue(RoutineName routine) implements Where {}
record Attribute(CompositeType owner, String name, Where parent) implements Where {}  // or a field
record Element(CollectionType owner, int position, Where parent) implements Where {}  // from 1
record Column(String cursor, String name) implements Where {}
```

- **A rule that depends on the path** follows the description the path is given, not a test of the `Where`: a declared
  length holds for an attribute and an element, which carry it, not for a parameter, which PL/SQL does not constrain
  and whose description comes without one ([#431](https://github.com/rponte/penitent/issues/431)).
- **A nested value is named by its parents,** as `element 2 of TAGS of SHOP.ORDER_T`, which is joined by hand today.
- **The connection's `Session` does not come with it,** but beside it, as an argument: a parameter's and an
  attribute's `Where` are made once, with the plan and the binding, which every connection shares (#573).
- **Nothing is built** for a value that goes.

**Where `Object` stays,** at the edges that are untyped by nature: a method's arguments, which reach the proxy by
reflection, until their converter gives a `D`; what the driver hands back, `getObject` or a `Struct`'s attributes,
until `read` gives a `D`; and what a `Struct` or an `Array` is built from, an `Object[]`, as JDBC takes it.

**To measure:** a value made a `D` may allocate where today it goes as it is, a `Long` made a `BigDecimal` before the
driver binds it. Either the measure of the migration finds it does not matter, or `OracleNumber` keeps `D` as
`Number`, its checks by subtype in one place.

**As built in step 2 (#580).** `D` types the rules of a value as sent, and only those. What the path encodes and what
the driver gets stay as they were: a `LocalDate` stays a `LocalDate`, which a `TIMESTAMP` attribute gets as a `DATE`;
a `Long` stays a `Long`; a `Duration` goes as the library's `INTERVALDS`, which drivers before 23 need. The rules on a
value as encoded see an interval's bytes, an enum's name or a flag's literal, not the `D`. So `OracleType` takes no
type parameter yet: it comes with step 3, when `bind`, `toStructOrArray` and `read` take the `D` (#568).
`OracleNumber`'s `D` is `Number`, as a `BigDecimal` would be made for each `Long` only to check it. Its range is
decided by the number's exponent, and by the driver's own conversion only near an edge, as tested against it.

**As built in step 3 (#568).** Every path asks the type and no longer tests a type's name. In parts:

0. Each slot and collection keeps its type (#582).
1. An attribute's write (#584).
2. An element's write (#586).
3. A parameter's bind and registration (#588), then its value's checks (#592). `JSON` got a leaf between parts 3
   and 4 (#594).
4. A read: an `OUT`, a return value, an attribute, an element (#596).
5. A cursor's columns, from a plan made as it opens, and `OracleTypes` went (#598).
6. A block's scalar, given the type its Java type maps to (#601).
7. A stub's scalar (#606).
8. The interface (#608).

The interface is what the paths ask, and only that, in 14 methods:

| Group | Methods |
|---|---|
| the type's rules, as a plan is compiled | `declared`, `shown`, `refusal`, `timeZoneRefusal`, `sqlType` |
| a parameter | `bindable`, `bind`, `sentAsLobSqlType` |
| a stub | `writable` |
| an attribute, an element | `toStructOrArray`, in a form for each |
| a read | `read`, from a statement or a cursor, and `received` |

How a value is sent and checked as encoded is the family's, so that no path takes a step of it apart, in another
order. **`OracleType` takes no `D`:** no method of it carries a typed value.

- `bind` takes the value as encoded for the driver;
- `read` gives the driver's;
- `received` gives Java's.

`D` types the rules of a value sent, inside each family, as step 2 built it. Typing the binds and the reads would
change values and allocations, a change of its own.

An element's boolean keeps each path's form, which the path hands its type, as do a parameter's and an attribute's:
making the forms one is a decision of its own. Weighed for after the step:

- the call's context (#575);
- the dictionary's checks at the plan's compile (#589);
- the order of the checks by their cost (#590);
- a block's `JSON` refused as a routine's (#600);
- a block's scalar of a declared type (#602);
- a type added as its class alone, and the interface an extension would get (#603, #100);
- a stub's 32,767 (#605).

**As built in step 4 (#610).** A node walks its values, and hands each to its leaf's `OracleType`. In parts:

1. **One sealed family of descriptions** (#611): `OracleTypeDescription`, permitting `OracleScalar`, `CompositeType`
   and `CollectionType`, which keep their names. A `CollectionType` holds one `element`, a description, in place of
   a field for each kind; the binding's `Shape` went, and an attribute keeps its description. The dictionary's
   rows, `TypeDescription`, stay what they read.
2. **An `ArrayBinder`, writing** (#614): one walk of a collection for every path, a parameter's, a return value's, a
   stub's, a block's and an attribute's, in place of one in `ValueEncoder` and one in `TypeBinding`. How an element
   is written, a scalar, a composite or a nested collection, is picked once, as the binder is made. Writing a stub's
   RECORD with a `TABLE OF BOOLEAN` field, drivers 19 and 21 refused it as if it were sent: the driver's check of
   `BOOLEAN` elements now holds for a value sent only (#615).
3. **The `ArrayBinder`, reading** (#624): the same binder reads, into a `List` or an array. A parameter's and a return
   value's is kept in the plan's slot, made again only if the collection's description changed; an attribute's, in
   its composite's binder. A `NULL` element of an attribute's collection of flags now goes through the attribute's
   `nullAs`, as a parameter's does (#623).
4. **A `StructBinder`** (#627): the walk of a composite's value, `toStruct` and `fromStruct`, out of `TypeBinding`,
   which keeps the joining of a Java class to the type and the rules of its shape. Each attribute's writer and reader,
   a converter's, a nested composite's, a collection's or a scalar's, is picked once, as the binder is made, instead
   of asking the attribute's kind for each value.
5. This paragraph (#630).

No allocation was added, with escape analysis off, and the time and the bytes are the same within the noise with it
on, against `main` before each part; where the benchmarks' bytes moved in steps between runs, a deterministic probe
compared them at the same step. A collection of collections stays refused as an attribute: enabling it is its own
issue. A `SQLException` reading a composite's or a collection's attribute is still reported without its cause
(#628).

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
/** What a connection is: its driver and its database, known as it is first used, kept per physical connection. */
final class Session {
    DriverProfile driver();
    OracleDialect dialect();
    int charset(Connection c);           // the database's, not the version's: read once, kept
    int nationalCharset(Connection c);   // a round trip, once per physical connection
}

// DriverProfile: major(), sendsBooleanElements(), knowsJson(), misreadsNullBooleanOutputs(), ...
// OracleDialect: major(), hasJsonType(), hasSqlBoolean(), carriesLongInRecord(), dictionary(), ...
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
- **Since [#562](https://github.com/rponte/penitent/issues/562)** the facts are in `DriverProfile`, `OracleDialect`
  and the `Session`, which keeps them per physical connection; no comparison of a version is left outside them. The
  character sets are the database's, not its version's, so the `Session` holds them, not the dialect. The rules that
  ask the facts move into the types with the steps below.

### A dialect for each Oracle version

jOOQ's `SQLDialect` and Hibernate's `Dialect` gather what varies between databases: the SQL a library writes, what
a database supports, and which types it has. Both also tell the versions of a database apart, as jOOQ's `ORACLE12C`
to `ORACLE23AI`. Penitent speaks only Oracle, but the same three things vary between its versions, and are decided
today by comparing a version where each is needed:

| Where | What varies | Of a dialect, it is |
|---|---|---|
| `Dictionary`, the hints of a query | before 18 only | the SQL written |
| `Dictionary`, an `IN` list of binds ([#354](https://github.com/rponte/penitent/issues/354)) | before 18 | the SQL written |
| `Dictionary`, a session that compares linguistically, read in binary ([#393](https://github.com/rponte/penitent/issues/393), [#430](https://github.com/rponte/penitent/issues/430)) | before 19 | the SQL written |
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
    DictionaryQueries dictionary();   // the hints and the IN list before 18 (#354), the binary reads before 19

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
  description, and whoever uses it tells it by its class, instead of by the fields that are `null`. The library
  targets Java 17, which has no pattern matching in a `switch`: it is an `instanceof` with a pattern.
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
(`internal.convert.TypeFamiliesTest`, 3,332 cases), each measured against the budget
[below](#cost-and-how-it-is-measured), and each merged on its own:

0. **The baseline** ([#516](https://github.com/rponte/penitent/issues/516)): benchmarks of the paths the migration
   touches, and their numbers and noise on `main`, before any code of it.
1. **The interface and the classes, with `refusal` only.** The table of #507 and the refusals of `TextConversions`
   move into the classes. A structural change: the matrix proves that nothing changes.
2. **`checked`, and the way to `D`.** The limits, the declared length and the character set move into `checked`;
   a text to a number or an interval becomes the conversion of a `String` to the type's `D`, and the refusals become
   `Refusal` values. As built (#572, #573), `checked` is two hooks: `sent`, on the value as sent, before the path
   encodes it, and `encoded`, on the value as encoded, an enum's name or a flag's literal, which a declared length,
   a character set and a `BINARY_*`'s exactness measure; the path encodes between them, a boolean differently on
   each path. A parameter's, a stub's and a block's own order of checks stays theirs, until one order is decided.
3. **The paths.** `bind`, `toStructOrArray` and `read`, one path at a time. #508 to #511 are the first users, and the
   proof of the design: each becomes a change in one class, which then holds on every path.
4. **The nodes.** `StructBinder` and `ArrayBinder` take what `TypeBinding` does for a value inside a `Struct` or an
   `Array`, delegating it to the leaves; the descriptions become one sealed family. As built: see
   [As built in step 4](#typed-values-and-refusals).
5. **The dialect.** The comparisons of a version above move into `OracleDialect` and its strategies, as the rules that
   ask them move, and before 11g adds to them.
6. **Measured before and after,** at every step, as below.

These steps come after decision [0003](0003-a-call-as-a-compiled-plan.md)'s first four, whose plan's slot is where a
type resolved once is kept ([Order with decision 0002](0003-a-call-as-a-compiled-plan.md#order-with-decision-0002)).
Step 5, the dialect, is brought forward, before step 1: it does not depend on the types, and Oracle 11g, in 0.39.0,
builds on it.

## Cost, and how it is measured

Classes, a hierarchy and typed values cost something on the path every call runs, and that cost is measured, not
assumed. `penitent-benchmarks` ([#160](https://github.com/rponte/penitent/issues/160)) measures a call's own cost
against a fake JDBC driver, with JDBC by hand as the floor. After #160 and
[#236](https://github.com/rponte/penitent/issues/236), where reading a type's name on each check was 93% of a call's
72 KB, and after #230's plan was kept per method, a scalar call by position cost 1.4 µs and 4.9 KB. The baseline of
[#516](https://github.com/rponte/penitent/issues/516), taken on `main` before the migration, measures 1.9 µs and
5.2 KB, against 33 ns and 208 bytes for the same call with JDBC by hand on the same fake; a round trip to Oracle costs
hundreds of microseconds or more.

**Where the design may cost:**

- **CPU:** a call on an interface of thirteen classes may find its call site megamorphic, which the JIT neither
  inlines nor predicts, where an `if` costs nothing; most sites see one type or two, a parameter's type being fixed,
  and a test of the class over the sealed type is the way out where one does not. And a value crosses more layers: its
  converter, `checked`, `bind`.
- **Memory:** a `Where` per value and per call; a value made its `D`, as a `Long` made a `BigDecimal`; an `Optional`
  or an intermediate object the JIT's escape analysis does not remove.
- **And where it may save:** the type resolved once, as the routine is described, instead of a type's name read again
  on each check; a refusal's message built only when shown.

**The budget of each step:**

- **Allocation: no byte more per call on a scalar path, and none per element of a collection or row of a cursor,**
  checked with `-prof gc`. Against 5 KB, a `Where` of 32 bytes or a `BigDecimal` of 40 is under one percent, but one
  per value, per element of 1,000 and per row adds up, so the rule is one of design: a `Where` built once per position as the method is described, an element's and a
  column's only for a refusal, the position an `int` until then; a message only when shown; `OracleNumber`'s `D`
  chosen not to convert a `Long` for nothing. Allocation is what a high throughput pays for, in garbage collection,
  which is why #160 was done.
- **Time: at most 10% or 50 ns more per call, whichever is larger, and only beyond the measured noise.** 10% of a
  scalar call's 1.9 µs is 190 ns; the spread between three runs of #516's baseline was 1% to 14% by scenario, 8% for
  that call: a budget below the noise would judge the noise. Above the budget, the step's pull request shows where, with a JFR profile, or changes.
- **The first call,** describe and validation, measured apart, in JMH's single-shot mode, is expected to improve, the
  type being resolved once; a worse one is a sign of a mistake in the design.

**How:** the baseline on `main`, three runs on one machine, records each scenario's `ns/op`, bytes per call and the
spread between the runs; each step reruns them on the same machine, and its pull request shows both. The scenarios
cover the paths the migration touches: a scalar of each family, an `OUT` and an `IN OUT`, an OBJECT's attribute, a
collection of a few elements and of 1,000, a cursor's column. The full battery and the applications that use
Penitent are timed as well, as a check that nothing escaped the benchmarks, not as the measure.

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
- The migration touches the code every call runs. It is done in steps that change no behavior, each within a
  budget measured against a baseline taken first.
- `TextConversions` shrinks to what is not a type's: the text of a value read into a `String` (#199).
- A version's differences are read in its dialect, and a new version, 11g or the next, is one class.
- A value inside an OBJECT, a RECORD or a collection follows the rules of its type as a parameter does, by
  construction; a node's own code is its shape.

## Decided after the discussion

- **The description and the behavior stay apart:** `OracleScalar` describes, `OracleType` behaves, as
  [Why the description and the behavior apart](#why-the-description-and-the-behavior-apart) says, since a description
  comes from several sources.
- **`OracleNumber`'s `D` is `Number`:** a `Long` or an `Integer` goes as it came, with no `BigDecimal` made for it,
  which the allocation budget asks; the rules of the type handle each kind of number inside the one class. Step 2's
  measure confirms it, or, if a `BigDecimal` costs nothing measurable, changes it for the uniformity.
- **The type is resolved once and kept in the plan's slot** of decision 0003, for a parameter and a return value; an
  attribute's, a field's, an element's and a column's in the node's description that holds them.
- **`JSON` and `XMLTYPE` keep their own code,** out of this migration's steps; whether `JSON` becomes a leaf or a node
  is for after them. Step 3 gave `JSON` a leaf for what it already did, between its parts 3 and 4 (#594):
  `OracleJson` sends a value as its JSON text and binds it with the JSON type, taking the driver's own JSON refusals.
  Its read, a block's and the carriers of a driver that does not know the type stay as they were; `XMLTYPE` stays in
  `OracleOther`.
- **A dialect per major version,** whose facts read the minor version or the release where a fact depends on it, as
  the queries of #354 and #360 do.

## Open questions

- **`penitent-test`**, which writes a value as a PL/SQL literal: whether the literal becomes a method of the type too.
  Step 3 left it in the mocks, which write it by the class of the value as encoded (#606). Weighed with a type added
  as its class alone (#603).
