# Testing

Code that calls PL/SQL is best tested against a real Oracle: the routine, the SQL inside it and the data it reads are
where most of the behavior lives. Penitent's interfaces are plain Java, so a test calls them as the application does,
and checks what comes back. This page starts there, and then shows how to stub a single routine, or replace a view or
a package, for the cases where the real one is out of your hands.

## Testing code that calls PL/SQL

### Call the real routine

A test needs an Oracle to talk to. [Testcontainers](https://java.testcontainers.org/modules/databases/oraclefree/)
starts one for the tests and throws it away after them, so every developer and every build gets the same database:

<!-- snippet: untested -->
```java
@Container
static OracleContainer oracle = new OracleContainer("gvenzl/oracle-free:23-slim-faststart");
```

With your schema in it, applied by your migrations as in production, the tests on this page work with a package that
calculates freights between two states of Brazil:

<!-- snippet: fixture -->
```sql
CREATE OR REPLACE PACKAGE freights AS
  SUBTYPE money IS NUMBER(10,2);

  FUNCTION calculate(p_origin freight_item.uf%TYPE, p_destination VARCHAR2 DEFAULT 'SP') RETURN money;
  PROCEDURE quote(p_uf IN VARCHAR2, p_value OUT money);
  FUNCTION count_items(p_uf VARCHAR2) RETURN NUMBER;
END freights;
/

CREATE OR REPLACE PACKAGE BODY freights AS
  FUNCTION base_rate(p_uf VARCHAR2) RETURN NUMBER IS
  BEGIN
    RETURN CASE p_uf WHEN 'CE' THEN 50 ELSE 10 END;
  END base_rate;

  FUNCTION calculate(p_origin freight_item.uf%TYPE, p_destination VARCHAR2 DEFAULT 'SP') RETURN money IS
    l_value money;
  BEGIN
    l_value := base_rate(p_destination) * 1.5;
    RETURN l_value;
  END calculate;

  PROCEDURE quote(p_uf IN VARCHAR2, p_value OUT money) AS
  BEGIN
    p_value := base_rate(p_uf);
  END;

  FUNCTION count_items(p_uf VARCHAR2) RETURN NUMBER IS
    l_count NUMBER;
  BEGIN
    SELECT COUNT(*) INTO l_count FROM freight_item WHERE uf = p_uf;
    RETURN l_count;
  END count_items;
END freights;
/
```

The application calls it through an interface of Penitent:

<!-- snippet: testing/interface -->
```java
@PlsqlPackage("FREIGHTS")
public interface Freights {

    BigDecimal calculate(String pOrigin, String pDestination);

    void quote(String pUf, PlsqlOut<BigDecimal> pValue);

    int countItems(String pUf);
}
```

A test creates the interface as the application does, calls it, and checks the result of the real PL/SQL:

<!-- snippet: testing/real-call -->
```java
Freights freights = PlsqlPackages.create(Freights.class, dataSource);

BigDecimal freight = freights.calculate("SP", "CE");

// what the real PL/SQL computes: the rate of CE, 50, times 1.5
assertThat(freight).isEqualByComparingTo("75.00");
```

### Arrange, act, assert

Most routines read and write the schema's data, so a test arranges the rows it needs, calls the routine, and asserts
on what it returns or on the rows it changed. With Spring, a `@Transactional` test is rolled back at its end, so each
test starts from the same data, and no test cleans up after another:

<!-- snippet: testing/arrange-act-assert -->
```java
@SpringBootTest
@Transactional
class FreightReportTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired Freights freights;

    @Test
    void counts_the_items_of_a_state() {
        // arrange
        jdbc.update("INSERT INTO FREIGHT_ITEM (ID, UF) VALUES (7001, 'CE')");
        jdbc.update("INSERT INTO FREIGHT_ITEM (ID, UF) VALUES (7002, 'CE')");

        // act
        int items = freights.countItems("CE");

        // assert
        assertThat(items).isEqualTo(2);
    }
}
```

The interface takes part in the test's transaction, as in the application, so the routine sees the rows the test
inserted. [Transactions and connections](transactions.md) has the details, with Spring and without it.

### When a routine depends on what you cannot control

Sometimes the real routine is the problem, not the thing to test. A package that calls a web service through
`UTL_HTTP`, reads another system over a database link, or belongs to a team whose test data you cannot shape; an
error that is hard to provoke for real, such as a timeout or a rule deep inside another package; a view over another
system's tables. For those, stub that one routine, or [replace that view](#replacing-a-view-or-a-package), and keep
everything else real.

## Mocking a routine

### A first mock

Say the code under test is a service that adds the freight to an order's subtotal:

<!-- snippet: testing/service -->
```java
public class CheckoutService {

    private final Freights freights;

    public CheckoutService(Freights freights) {
        this.freights = freights;
    }

    public BigDecimal total(BigDecimal subtotal, String origin, String destination) {
        return subtotal.add(freights.calculate(origin, destination));
    }
}
```

To test its arithmetic, the freight has to be one you know, whatever the real calculation does. With `penitent-test`,
the test stubs the routine, in the style of Mockito, from the same interface the service calls. In a Spring Boot test,
it takes one annotation, `@EnablePlsqlMocks`:

<!-- snippet: testing/spring -->
```java
@SpringBootTest
@EnablePlsqlMocks
class CheckoutServiceTest {

    @Autowired PlsqlMocks mocks;
    @Autowired CheckoutService checkout;

    @Test
    void adds_the_freight_to_the_subtotal() {
        // arrange
        Freights freights = mocks.mock(Freights.class);
        when(freights.calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));

        // act
        BigDecimal total = checkout.total(new BigDecimal("100.00"), "SP", "CE");

        // assert
        assertThat(total).isEqualByComparingTo("124.90");
    }
}
```

- **Arrange:** `mocks.mock(...)` gives a stand-in for the interface, and `when(...).thenReturn(...)` says what
  `calculate("SP", "CE")` answers in this test.
- **Act:** the service calls `freights.calculate("SP", "CE")` as always, and gets `24.90`.
- **Assert:** the total is the subtotal plus the stubbed freight.

The stub lives only while this test runs, and everything else in the package stays real. It is real PL/SQL, too, so
the code under test sees it wherever it calls the routine from, Java or other PL/SQL.

### Getting started

Add the module with the `test` scope:

<!-- snippet: untested -->
```xml
<dependency>
    <groupId>io.github.rponte</groupId>
    <artifactId>penitent-test</artifactId>
    <version>0.38.0</version>
    <scope>test</scope>
</dependency>
```

The test database needs two scripts, applied once. On a disposable database, such as a Testcontainers one, one call
right after it starts applies both:

<!-- snippet: testing/prepare -->
```java
// admin: a DBA's DataSource; pool: the DataSource of the schema that owns the packages; schema: its name
PlsqlMocks.prepare(admin, pool, schema);
```

On a database shared by your team or your CI, apply the scripts as your migrations, as
[Preparing a shared test database](#preparing-a-shared-test-database) shows. If anything is missing when a test
begins, it fails with a message that says what, and how to fix it.

> **Measured on Oracle 23ai, 21c and 19c,** with drivers 23, 21 and 19, and on Oracle's Autonomous Database Free,
> 19c and 26ai: see [Cloud](compatibility.md#cloud).

### Stubbing a routine

The examples below stub routines of `freights`, a mock of the interface, as in the first mock:

<!-- snippet: untested -->
```java
Freights freights = mocks.mock(Freights.class);
```

A test that has the application's own instance, such as the bean it injects, makes the mock from it instead,
without naming the interface again. This is the way to go whenever the test can reach the instance:

<!-- snippet: untested -->
```java
@Autowired PlsqlMocks mocks;
@Autowired Freights realFreights;   // the application's bean

Freights freights = mocks.mock(realFreights);
```

- **The interface is found behind the instance,** through the wrappers a framework puts around it, such as Spring's
  for `@Validated`, `@Transactional` or Resilience4j, and in a view from `tx.using` or `PlsqlPackages.using`, as
  `PlsqlPackages.validate` finds it.
- **The mock binds and converts as the instance does.** A mock describes the routine, matches a stub's arguments and
  writes its values with the [`PlsqlSettings`](settings.md) the instance was created with: its bind and its
  converters, besides what the interface declares. A mock that bound by position where the application binds by
  name would match other arguments than the test wrote, and a stub could answer the wrong call.
- **The class of the instance works too,** `mocks.mock(realFreights.getClass())`: the class of a proxy that implements
  one interface of Penitent counts as that interface.
- **Refused, saying what to pass:** a mock given again, an object that is not Penitent's, a class that is neither an
  interface nor such a proxy, and a proxy of more than one interface of Penitent.

Which form to use, and the settings each mock describes the routine with:

| Form | When | Settings |
|---|---|---|
| `mocks.mock(instance)` | the test has the application's proxy or bean: the usual case | the instance's own |
| `mocks.mock(Freights.class)` | the routine is not called through an interface of Penitent, but from SQL, a `@PlsqlBlock` or another package, so the interface exists in the test only; or, with `@EnablePlsqlMocks`, for convenience | with `@EnablePlsqlMocks`, those of the context's bean of the interface, or else of its `PlsqlSettings` bean; without Spring, the defaults |
| `mocks.mock(Freights.class, settings)` | the code under test creates its proxy, and the test cannot reach it | the ones given, as `PlsqlPackages.create(type, dataSource, settings)` takes them; they win over the context's |

- **In Spring, the beans are looked for as the startup validation does:** among the singletons already created, in
  the context and its ancestors. A `@Lazy` bean not created yet is not created for it, and a bean of the interface that
  is not Penitent's, such as a Mockito mock in its place, is passed over. Two beans of the interface created with
  different settings are refused, saying to mock the one the test stubs, or to give its settings. Both call the
  same routine, the mocked one, so picking either would describe it wrongly for the other: `@Primary` does not pick
  one either, as it decides only which bean is injected. Settings count as the same when they have the same bind,
  the same `PlsqlConverters` object and a translator of the same class; two `PlsqlConverters` made apart count as
  different even if they convert alike, as a converter may hold state a mock cannot compare. Sharing one
  `PlsqlSettings`, as a bean or a constant, avoids that.
- **There is no `mocks.mock(instance, settings)`:** the instance has settings of its own, the ones the application
  uses, and other settings could only make the mock describe the routine otherwise than the call does.
- **A routine is stubbed through one bind in a test.** Two mocks that bind the same routine differently, by name and
  by position, as two interfaces or one interface with two settings, are refused at the second stub. Mocks of one
  interface that differ in their converters only work side by side.

**Return a value.** `when(...).thenReturn(...)`, as in the first mock, with the Java types the application calls
the routine with: numbers, text, dates, enums, `null`, mapped by the same converters.

**Match arguments.** A plain value matches itself; `eq`, `any` and `isNull` work as in Mockito. A parameter of a
primitive type, such as `int`, takes `anyInt()`, and likewise `anyLong()`, `anyShort()`, `anyByte()`, `anyDouble()`,
`anyFloat()` and `anyBoolean()`: `any()` returns `null`, which Java unboxes before the call reaches the mock, failing
with a `NullPointerException`. When several stubs match a call, the last one wins, so write the general ones first:

<!-- snippet: testing/matchers -->
```java
when(freights.calculate(eq("SP"), any())).thenReturn(new BigDecimal("10.00"));
// the last stub that matches wins: this one, for a null destination
when(freights.calculate(eq("SP"), isNull())).thenReturn(new BigDecimal("15.00"));
```

**Stub a procedure.** A procedure returns nothing, so its stub takes the `doXxx()` family, as in Mockito: the answer
first, then the call on the mock. `doNothing()` makes it return, setting the `OUT` values given with `out(value)`, in
place of the `PlsqlOut` arguments; `doThrow` and `doRaise` make it raise:

<!-- snippet: testing/procedure -->
```java
doNothing().when(freights).quote(eq("CE"), out(new BigDecimal("99.99")));
doThrow(-20200, "No quote for XX").when(freights).quote(eq("XX"), any());
```

`doReturn(value)` stubs a function the same way, for a test that prefers one style throughout:
`doReturn(new BigDecimal("24.90")).when(freights).calculate("SP", "CE")` is `when(...).thenReturn(...)` turned
around. A `doXxx().when(mock)` with no call after it stubs nothing, and is refused at the next call on the library.

**Raise an error.** `thenThrow` raises an application error, as `RAISE_APPLICATION_ERROR` does, and `thenRaise` one of
Oracle's predefined exceptions, from the enum `PredefinedError`. Both reach the code under test as a real error would, a
`PlsqlRoutineRaisedException`:

<!-- snippet: testing/errors -->
```java
when(freights.calculate("SP", "XX")).thenThrow(-20200, "Cannot calculate freight to XX");
when(freights.calculate("SP", "AM")).thenRaise(NO_DATA_FOUND);
```

<div class="admonition note" markdown>
<p class="admonition-title">An exception the package declares</p>

`thenRaise(PlsqlError.declared("FREIGHT_ERRORS", "NO_QUOTE"))` raises `no_quote`, declared in a package's spec, which
the PL/SQL that calls the routine catches by name. A wrong name is reported when the stub compiles. Five predefined
exceptions, such as `STORAGE_ERROR`, reach Java as a `PlsqlExecutionException`, as from the real routine.

</div>

**Stub a routine more than once.** Each `when(...)` adds a stub, and a test can make as many as it needs:

| Stubs of the same routine | What a call gets |
|---|---|
| for different arguments, such as `("SP", "CE")` and `("RJ", "BA")` | each one answers its own arguments |
| for the same arguments, made twice | the last one: a later stub replaces an earlier one, as in Mockito |
| a general one, such as `(eq("SP"), any())`, and a specific one, such as `(eq("SP"), isNull())` | the last one that matches: make the general ones first |

Unlike Mockito, `thenReturn` does not chain, so one stub cannot answer differently on the first call and on the
second, yet.

<div class="admonition tip" markdown>
<p class="admonition-title">Make the stubs first</p>

Each stub recompiles the package, in some tens of milliseconds for a small one. Make them all before the code under
test runs: in a session that already used a package with state, a stub made then fails the next call with
`ORA-04068`, as [Good to know about stubs](#good-to-know-about-stubs) explains.

</div>

**Return an object type or a collection.** `thenReturn` takes the same Java types the application calls the routine
with, mapped the same way, `@PlsqlType`, `@PlsqlAttr` and the converters of the attributes included. For a function
that returns a collection of an object type:

<!-- snippet: testing/composite-interface -->
```java
@PlsqlPackage("FREIGHTS")
public interface FreightItems {

    // FUNCTION items_of(p_uf VARCHAR2) RETURN freight_item_list_t
    List<FreightItem> itemsOf(String pUf);

    // FUNCTION weigh(p_items freight_item_list_t, p_origin VARCHAR2) RETURN NUMBER
    BigDecimal weigh(List<FreightItem> pItems, String pOrigin);

    // PROCEDURE register(p_item freight_item_t)
    void register(FreightItem pItem);
}

// FREIGHT_ITEM_T: id NUMBER, uf VARCHAR2(2)
public record FreightItem(Long id, String uf) {
}
```

<!-- snippet: testing/composite-stub -->
```java
when(freightItems.itemsOf("SP")).thenReturn(List.of(new FreightItem(1L, "SP"), new FreightItem(2L, "CE")));
```

The stub answers with `FREIGHT_ITEM_LIST_T(FREIGHT_ITEM_T(1, 'SP'), FREIGHT_ITEM_T(2, 'CE'))`, to Java and to PL/SQL
alike. Object types nest, collections can be empty, attributes and elements can be `null`, and an `OUT` of an object
type or a collection is set the same way, with `out(value)`.

A `RECORD` of a package, a `%ROWTYPE` and an `INDEX BY` are stubbed the same way, from the record the application
maps them to:

<!-- snippet: testing/record-interface -->
```java
@PlsqlPackage("FREIGHTS")
public interface FreightRows {

    // FUNCTION find(p_id NUMBER) RETURN freight_item%ROWTYPE
    FreightItem find(BigDecimal pId);
}
```

<!-- snippet: testing/record-stub -->
```java
when(freightRows.find(BigDecimal.ONE)).thenReturn(new FreightItem(1L, "SP"));
```

**Match an object type, a record or a collection by value.** An argument of one is matched as a scalar is: by value,
with `eq`, `any()` or `isNull()`, in a stub and in `verify`, given as the application's own class, mapped as a call
maps it:

<!-- snippet: testing/composite-match -->
```java
when(freightItems.weigh(List.of(new FreightItem(1L, "SP")), "SP")).thenReturn(new BigDecimal("12.5"));
doNothing().when(freightItems).register(any());
```

<!-- snippet: testing/composite-verify -->
```java
verify(freightItems).register(new FreightItem(1L, "SP"));
verify(freightItems, never()).register(new FreightItem(1L, "CE"));
```

- **Every attribute counts,** of an object type, a `RECORD`'s fields and a `%ROWTYPE`'s columns, nested ones
  included, a `NULL` one matching `NULL` only. A collection matches element by element, **in order**, a nested table
  and a `VARRAY` alike; an empty one is not a `NULL` one, nor is a `NULL` element a missing one. A nested table with a
  gap, built in PL/SQL, matches its elements without the gap, as Java reads it.
- **An object or a collection that is `NULL`** matches `isNull()`, and is not one whose attributes or elements are.
  A `RECORD` and a `%ROWTYPE` are never `NULL` in PL/SQL, so `isNull()` for one is refused.
- **Two values the database holds as equal match:** a number by its value, `5.5` as `5.50`; a `CHAR` whatever its
  padding; a time zone by the instant, `10:20Z` as `07:20-03:00`; a `DATE` to the second and a `TIMESTAMP` to the
  fraction its type keeps.
- **How:** the mocks write each type as JSON, attribute by attribute, by a function they compile in the test's edition
  the first time a test needs it, one package per type. The same function writes the argument the routine receives,
  which the call records, and the value the stub or `verify` is given, so they are equal when their JSON is: Oracle's
  `=` is not used, which an object type without a `MAP` or `ORDER` method, a `RECORD` and a `VARRAY` do not have.
  Bytes are written as hexadecimal, and a national text as that of its `AL16UTF16` bytes, so that no character is
  lost whatever the database's character set ([#215](https://github.com/rponte/penitent/issues/215)).
- **A failed `verify`** shows each recorded value by its attributes, a national text as text:

<!-- snippet: testing/composite-verify-failure -->
```text
SHOP.FREIGHTS.REGISTER(FreightItem[id=1, uf=SP]) was expected 1 time in this test, and was called 0 times. The calls of SHOP.FREIGHTS.REGISTER in this test, in order:
  1. ({"ID":1,"UF":"CE"})
```

- **Matched with `any()` only, so far:** an `IN OUT` of a composite; an object type that is not `FINAL`, whose value
  may be of a subtype the JSON would not show; and a type with an attribute, a field or an element the mocks do not
  write, as an `XMLTYPE`, a `REF`, a `JSON` or a `ROWID`. Such an argument is recorded as `(not recorded)`. An `INDEX BY`
  is matched by its keys and values ([#227](https://github.com/rponte/penitent/issues/227)): see below.
- **A class with `@PlsqlIgnoreAttributes`** is matched but for the attributes it ignores, at any depth, nested or in
  a collection: the class says nothing of them, so the comparison does not either
  ([#322](https://github.com/rponte/penitent/issues/322)).

**Leave out what a test cannot predict** with `eqIgnoringFields(value, fields...)`: an ID from a sequence, the moment
of the call, filled by the PL/SQL under test. It matches as `eq` does, in a stub and in `verify`, but for the fields
named:

<!-- snippet: testing/composite-ignoring-fields -->
```java
// the id comes from a sequence: only the UF is compared
verify(freightItems).register(eqIgnoringFields(new FreightItem(null, "SP"), "id"));
```

- **A field is the Java one**, as AssertJ's `usingRecursiveComparison().ignoringFields(...)` names it, even one mapped
  to an attribute of another name with `@PlsqlAttr`: `"createdAt"`; nested with a dot, `"period.start"`; and through a
  collection to each of its elements, `"items.uf"`, or `"uf"` for a collection argument.
- **A field that does not exist is refused,** naming the fields there are, where Mockito's `refEq` ignores it: a typo
  would loosen the test. So is `eqIgnoringFields` for an argument with no fields, a scalar or a collection of them.
- **Everything else is compared as `eq` compares it,** nested objects attribute by attribute and a collection's
  elements in order, their number included: a field is left out, not an element.
- **How:** both sides are written as JSON by the same function as for `eq`, and the attributes the fields map are
  removed from both, by one function the mocks compile in the test's edition, whatever the type. The recorded call
  stays whole, so a failed `verify` shows what was ignored too.

**Stub a standalone routine.** A function or procedure outside any package is stubbed the same way, from the
interface with `@PlsqlSchema` the application calls it through:

<!-- snippet: testing/standalone-interface -->
```java
@PlsqlSchema
public interface Taxes {

    // CREATE FUNCTION tax_rate(p_uf VARCHAR2) RETURN NUMBER, outside any package
    BigDecimal taxRate(String pUf);
}
```

<!-- snippet: testing/standalone-stub -->
```java
when(taxes.taxRate("SP")).thenReturn(new BigDecimal("0.18"));
```

<div class="admonition warning" markdown>
<p class="admonition-title">The schema has to edition its functions and procedures</p>

A standalone routine is a unit of its own, so its stub is the whole routine, compiled in the test's edition. That
needs `ALTER USER ... ENABLE EDITIONS FOR FUNCTION` and `FOR PROCEDURE`, which `penitent-mock-admin.sql` runs; without
it, the stub is refused, saying what a DBA has to run.

</div>

**Oracle's JSON type,** from 21c on, takes what a call takes: a `String`, or a `Map`, a `List` or a scalar
([JSON](types.md#json)). A document matches by its value, as Oracle's `JSON_EQUAL` compares them: the order of an
object's members, the spacing and the form of a number do not count; the order of an array does:

<!-- snippet: testing/json -->
```java
// a document matches by its value: { "id" : 7.0 } matches too
when(mock.quoteOf("{\"id\":7}")).thenReturn("{\"total\":24.9}");
// a Map, a List or a scalar, as in a call
when(mock.quoteMap(Map.of("id", 8))).thenReturn(Map.of("total", new BigDecimal("12.5")));
```

<!-- snippet: testing/json-verify -->
```java
verify(mock, times(2)).quoteOf("{\"id\":7}");
// isNull() is SQL NULL only, not the JSON null, which is "null"
verify(mock, never()).quoteOf(isNull());
```

**A `PlsqlJson`** ([As a PlsqlJson](types.md#as-a-plsqljson)) matches by document wherever it goes: in Oracle's
`JSON`, as a `String` or a `Map` does, and in a `VARCHAR2` or a `CLOB` too, as JSON lives on 19c, where a `String`
matches by text. So does a value whose [converter](converters.md)'s database type is `PlsqlJson`, as
`PlsqlConverter<Order, PlsqlJson>`. A stub returns one, and sets one as an `OUT` or an `IN OUT`. A text that came in
and is not JSON matches no `PlsqlJson`, and `isNull()` is SQL `NULL`, apart from `PlsqlJson.of("null")`. Documents
compare as `JSON_EQUAL` compares them, lax syntax and escapes included, the same in a stub and in `verify`, Oracle
12.2 included, which lacks `JSON_EQUAL`:

<!-- snippet: testing/plsql-json -->
```java
// QUOTE_TEXT takes and returns a VARCHAR2: a PlsqlJson matches by document, { "id" : 7.0 } too
when(mock.quoteText(PlsqlJson.of("{\"id\":7}"))).thenReturn(PlsqlJson.of("{\"total\":24.9}"));
```

<!-- snippet: testing/plsql-json-verify -->
```java
verify(mock).quoteText(PlsqlJson.of("{\"id\":7}"));
// a String matches the text as it came, spacing included
verify(mock).quoteString("{ \"id\" : 7.0 }");
```

**An `IN OUT` parameter** has a value coming in and one going out. A stub matches the first and sets the second:
`out(value)` sets it whatever came in, and `inOut(cameIn, goesOut)` only when `cameIn` came in, compared as an `IN`
parameter's value is, with `null` for SQL `NULL`. Both take values, not matchers:

<!-- snippet: testing/in-out -->
```java
// whatever came in: goes out as "default"
doNothing().when(mock).stamp(out("default"));
// came in as "raw": goes out as "stamped". The last stub that matches wins, so this one, for "raw"
doNothing().when(mock).stamp(inOut("raw", "stamped"));
```

A `PlsqlOut` given as it is, `PlsqlOut.of("raw")`, matches by the value it holds and sets nothing, so the parameter
goes back as it came in, as in PL/SQL: that is the stub of an `IN OUT` that comes out as it went in. `verify` checks
what the code under test sent, as Mockito's does, never what went out, which the stub set: it matches an `IN OUT` by
the value that came in, recorded at the call, so what the `PlsqlOut` holds afterwards does not count:

<!-- snippet: testing/in-out-verify -->
```java
// what came in, recorded at the call: "stamped", which went out, does not count
verify(mock).stamp(PlsqlOut.of("raw"));
// SQL NULL came in: as for an IN parameter, so null and new PlsqlOut<>() do too
verify(mock, never()).stamp(isNull());
```

For an `IN OUT`, in a stub and in `verify`:

| Given | Matches what came in | Sets what goes out, in a stub |
|---|---|---|
| `PlsqlOut.of("raw")`, or `eq(PlsqlOut.of("raw"))` beside other matchers | `"raw"` | nothing: it goes back as it came in |
| `isNull()`, a plain `null`, or `new PlsqlOut<>()` | SQL `NULL` | nothing |
| `any()` | anything | nothing |
| `out("stamped")`, in a stub only | anything | `"stamped"` |
| `inOut("raw", "stamped")`, in a stub only | `"raw"`, or SQL `NULL` for `inOut(null, ...)` | `"stamped"`, or SQL `NULL` for `inOut(..., null)` |

### Good to know about stubs

- **A stub is checked as a call is.** Its values are encoded as the application's call would send them, and a value a
  call would refuse, such as a date beyond Oracle's range or a JSON text that is not JSON, is refused when the stub is
  made, with the same message.
- **A stub the database refuses,** whose body does not compile, as one raising an exception the package does not
  declare, leaves the package as it was: the stubs before it, the one it replaced included, and the real routines still
  answer ([#330](https://github.com/rponte/penitent/issues/330)). To put the body back, the mocks compile it again, so,
  like any stub made after the package was used, it can make the next call fail with `ORA-04068`, as below.
- **An overload** is stubbed through the method that calls that version, and each version answers, and records its
  calls, apart: even versions whose parameters have the same names and differ only in their types, as
  `size_of(p_value CLOB)` and `size_of(p_value BLOB)` ([#288](https://github.com/rponte/penitent/issues/288)).
- **A stub's value of another kind than the routine's type** follows the rules of a call
  ([Types](types.md#a-value-of-another-kind-than-its-oracle-type)): `thenReturn("1.5")` for a function returning a
  `NUMBER` is written as the number 1.5, the same on every session; `thenReturn("1,5")`, a decimal for a `VARCHAR2`, a
  date for a `VARCHAR2` or a text for a `DATE` are refused when the stub is made, rather than converted when it runs,
  by the session of whoever calls it. An interval follows its type's precision: `thenReturn("P1DT2H")` is read as a
  call reads it, and `thenReturn("P1Y2M3D")` for an `INTERVAL YEAR TO MONTH`, or a `Duration` beyond its precision, is
  refused; a `Period` of 14 months is written as a year and two months. A stub of a `VARCHAR2` function declared as a
  `LocalDate` is refused, as a call reading it is.
- **Every value goes through the application's mapping.** What a stub returns, and what it sets as an `OUT`, is
  encoded as a call would send it: through the converter and `@PlsqlBoolean` of the method, for the value returned, or
  of the parameter, for an `OUT`. So `thenReturn(Uf.CE)` answers `'CE'`, a `UUID` answers its text, `true` answers
  `'Y'` on a method with `@PlsqlBoolean`, `null` answers `NULL`, which the call reads as its `nullAs` says, and an
  `Optional` answers its value, or `NULL` when empty. Time zones,
  intervals, a `RAW`, a `BLOB` and a `CLOB` above the 32 KB of a PL/SQL literal are written too; bytes above 16 KB are
  refused, since a `BLOB` cannot be joined in an expression ([#93](https://github.com/rponte/penitent/issues/93)). A
  text for an `NVARCHAR2`, an `NCHAR` or an `NCLOB` is written as a national literal, `N'...'`, in the national
  character set the parameter holds it in, and recorded for `verify` as its own bytes, so that no character is lost
  whatever the database's character set ([#215](https://github.com/rponte/penitent/issues/215)).
- **A class with `@PlsqlIgnoreAttributes`:** a stub can return it, set it in an `OUT`, or hold it nested, and the
  attributes it ignores go `NULL` in the stub's value: what a stub answers with is the routine's output, which the
  caller reads, as Java reads it, skipping those attributes; a PL/SQL caller of the stub sees `NULL` there. It is not
  refused for lacking `writesNull`, which speaks of values written from: a stub's value is the test's own. An `IN` of
  it matched by value, in a stub or in `verify`, is compared but for the attributes it ignores, `writesNull` or not:
  a call from Java sends `NULL` there, and one from PL/SQL may fill them, and both match
  ([#322](https://github.com/rponte/penitent/issues/322)). And the application's own call that sends a class without
  `writesNull` is refused all the same, stubbed or not, as in production: see
  [Attributes the class does not map](types.md#attributes-the-class-does-not-map).
- **A `RECORD`, a `%ROWTYPE` and an `INDEX BY`:** PL/SQL has no constructor for these, so the stub writes a qualified
  expression: a `RECORD` as `"SHOP"."FREIGHTS"."QUOTE_T"('CE', 24.9)`, in the order of its fields, whatever the
  order of the Java ones; an `INDEX BY` with its keys, `"SHOP"."FREIGHTS"."IDS_T"(1 => 10, 2 => 20)`, from a
  `List` at keys from 1 or from a `Map<Integer, V>` at its own, sparse or negative, which Java reads back as it was
  given, a stub setting an `OUT` too, and matched by its keys and values, in their order
  ([#227](https://github.com/rponte/penitent/issues/227)); and a `%ROWTYPE` as a `RECORD` of the table's columns, which the
  mocks declare in the test's edition and Oracle assigns to the `%ROWTYPE`. An `INDEX BY VARCHAR2` of a scalar is
  written with its keys, `"SHOP"."FREIGHTS"."QTY_BY_UF_T"('AC' => 3, 'SP' => 9)`, and matched by its keys and values;
  one of a RECORD, an OBJECT or a `%ROWTYPE` is refused, as a call would refuse it. The [compatibility page](compatibility.md#not-measured) lists what the tests of this do not
  cover yet.
- **A `NULL` in a RECORD's `NOT NULL` field** is refused in a stub as in a call
  ([#436](https://github.com/rponte/penitent/issues/436)). With
  [`CHECK_NOT_NULL_RECORD_FIELDS`](settings.md#features) off, a stub may return the whole record `null`, which the
  routine gets as PL/SQL's NULL record, its `NOT NULL` fields NULL too, as a `RETURN NULL` does. A `NULL` in such a
  field alone still fails, with `PLS-00567`: PL/SQL writes no such record in an expression, as the stub's is written
  ([#483](https://github.com/rponte/penitent/issues/483)). Give the field a value, or stub the whole record `null`.
- **A text or bytes above 32,767 bytes** in a stub's `VARCHAR2` or `RAW` is refused as a call refuses it
  ([#605](https://github.com/rponte/penitent/issues/605)), whether the stub returns it, sets it as an `OUT` or
  matches it: PL/SQL holds no more there. The message names the value and the way out, as `the return value of
  SHOP.ORDERS_PKG.NOTE_OF is a VARCHAR2, which PL/SQL holds up to 32,767 bytes in the database's character set, and
  the value is 32,768: declare the function to return a CLOB`. Declare the routine's type a `CLOB` or a `BLOB`, or
  stub a shorter value.
- **What a stub costs:** each stub recompiles the package: a small one in ten to twenty milliseconds, while a body of
  about a thousand lines took 270 to 425 ms per stub in a real project, and the first stub of a JVM adds about a
  second, while the parser warms up. A stub's value is written into the body, so a very large one, as a collection of
  20,000 object types, goes beyond the memory the instance allows Oracle to compile it (`ORA-04036`, the
  `PGA_AGGREGATE_LIMIT`): the stub is refused saying so, without the body. Stub a smaller value, or replace the
  routine with a script, `@PlsqlMockScript`, whose PL/SQL builds the value
  ([Replacing a view or a package](#replacing-a-view-or-a-package);
  [#130](https://github.com/rponte/penitent/issues/130)).
- **JSON:** a document above 32 KB is written in pieces, as a long text is. A stub sets a `JSON` `OUT` and `IN OUT`
  with every driver, driver 19 included, whose call goes through an anonymous block ([With driver
  19](types.md#with-driver-19)). A stub's JSON text is checked as a call's is, so `{'a':1}` or a key twice is refused with the same message ([Moving
  between drivers and databases](types.md#moving-between-drivers-and-databases)).
- **`PlsqlJson` in an `NVARCHAR2` or an `NCLOB`,** or a value converted to one: a stub matches it by document, but
  `verify` refuses it, since a call records national text as the hexadecimal of its bytes: match it with `any()` there.
- **`IN OUT`:** `out` and `inOut` are refused in `verify`, which matches what came in only, and `inOut` on an `IN`
  parameter, where `out` does not compile. A pure `OUT` has nothing coming in: there, `out(value)` sets it, `new
  PlsqlOut<>()` or `any()` match it, and a `PlsqlOut` with a value or `inOut` is refused, since no value could match.
  An `IN OUT` of an object type, a collection or a record is set with `out(value)` and matched with `any()` only, so
  far, where an `IN` one is matched by value.

**A stub made after the test used the package fails the next call with `ORA-04068`.** Each stub recompiles the
package body, and so does a script that replaces it. Oracle discards the state of a package whose body is recompiled,
in every session that used it. So, in a session that already called a package **with state**, a variable in its spec
or its body, the next call fails once, and the package starts over there. A package without state is not affected.
The error says which stub or script recompiled the package, and then shows Oracle's own error; its code, its SQL state
and the original error, as its cause, are kept, through Penitent, plain JDBC and `JdbcTemplate` alike:

<!-- snippet: testing/stub-after-use -->
```text
ORA-04068: existing state of packages has been discarded, because the mocks recompiled SHOP.FREIGHT_BATCH in this test, for the stub of SHOP.FREIGHT_BATCH.QUOTE, after this session had used it. Oracle discards the state of a package whose body is recompiled in every session that used it, so the call fails once, and the package starts over in this session. Make the stubs, and apply the scripts, before the test acts (see "Good to know about stubs" in Testing). Oracle's error:
```

The mocks do not run the call again. The package's state is lost either way, and a retry would hide it: a test whose
package keeps state across calls, such as `FREIGHT_BATCH`, where `open_batch` opens a batch that `add_item` reads,
would go on with no batch, and fail far from the cause, or pass with a wrong result. The fix is the order: make every
stub, and apply every script, before the test acts, those it needs later included:

<!-- snippet: testing/stubs-first -->
```java
// arrange: every stub of the package first, those for later in the test included
when(batch.quote("SP")).thenReturn(new BigDecimal("24.90"));
when(batch.quote("CE")).thenReturn(new BigDecimal("31.50"));

// act: the package keeps the open batch in this session, and no stub is made from here on
freightBatch.openBatch(new BigDecimal("7"));
freightBatch.addItem("SP");
BigDecimal quote = freightBatch.quote("CE");
```

A `@BeforeEach` that calls the package makes its stubs before that call, and a script goes in `@PlsqlMockScript`,
which applies before `@BeforeEach` ([#57](https://github.com/rponte/penitent/issues/57)).

### Verifying calls

`verify` checks how many times the stubbed routine was called in this test, whether from Java or from other PL/SQL:

<!-- snippet: testing/verify -->
```java
verify(freights).calculate("SP", "CE");
verify(freights, times(2)).calculate(eq("SP"), any());
verify(freights, never()).calculate("RJ", "BA");
```

When a count does not match, the message lists the calls the routine actually got in the test, in their order, each
value as the expected side shows it, so that a near miss stands out:

<!-- snippet: testing/verify-failure -->
```text
SHOP.FREIGHTS.CALCULATE('SP', 'CE') was expected 1 time in this test, and was called 0 times. The calls of SHOP.FREIGHTS.CALCULATE in this test, in order:
  1. ('SP', 'ce')
  2. ('RJ', null)
```

It shows the first 10 calls and how many more, and cuts a value beyond 100 characters, with its length. A `JSON`
argument shows its document as text, a date the ISO text the database recorded, a pure `OUT` `(OUT)`, and an object
type, a collection or a record its attributes and elements, as JSON, or `(not recorded)` for one the mocks do not
write ([Match an object type, a record or a collection by value](#stubbing-a-routine)).

A routine's calls are counted apart from those of the other routines of the test, whatever their arguments' types: a
date is read back as a date only on the routine's own calls, whatever order the database evaluates the query in
([#472](https://github.com/rponte/penitent/issues/472)).

### Replacing a view or a package

A stub replaces one routine. When a test needs to replace a whole object, most often a **view** whose rows come from
somewhere the test cannot control, a script does it, in the test's edition:

<!-- snippet: fixture -->
```sql
-- freight items of the test's own, in place of the real ones
CREATE OR REPLACE VIEW freight_items_v AS
  SELECT 1 AS id, 'SP' AS uf FROM dual
  UNION ALL
  SELECT 2, 'SP' FROM dual;
```

<!-- snippet: testing/apply-script -->
```java
mocks.applyScript("/mocks/freight-items-v.sql");
```

From there on, the test sees those two rows, from Java and from PL/SQL, and every other session the real view. The
script goes with the edition when the test ends, and it runs on a connection of the mocks' own, so it commits nothing
of the test's transaction.

**Or with an annotation.** `@PlsqlMockScript` applies its scripts when the test's edition begins, before
`@BeforeEach`, with the JUnit 5 extension and with `@EnablePlsqlMocks`:

<!-- snippet: testing/script-annotation -->
```java
@Test
@PlsqlMockScript("/mocks/freight-items-v.sql")
void sees_the_items_of_the_script() {
    Integer items = jdbc.queryForObject("SELECT COUNT(*) FROM freight_items_v WHERE uf = 'SP'", Integer.class);

    assertThat(items).isEqualTo(2);
}
```

On the test class, it applies to every test, before the method's own; it is also found on a superclass, on the class
around a `@Nested` one, the outermost first, and on an annotation of your own that carries it. It may be repeated, and
each one applies in its order. `value`, or its alias `scripts`, holds locations, and `scriptText` a script as text,
applied after them; one that holds neither is refused. In a Spring test without `@EnablePlsqlMocks`, it is refused
rather than ignored. With any other test framework, which has no extension, call `applyScript` in the test's setup.

- **Where the script comes from:** the classpath, as above or with `classpath:`; the file system, with `file:` or a
  `Path`; an `InputStream`, which stays open; or text, with `applyScriptText`, in the same format as a file.
  `applyScript` takes only a location: SQL given to it is refused, pointing to `applyScriptText`.
- **The format is SQL*Plus's:** PL/SQL, such as a package body, ends on a line holding only `/`, and SQL, such as a
  view, with `;` or such a line. Comments are kept, hints included, and nothing inside a string or a comment ends a
  statement.
- **What it can replace:** `CREATE OR REPLACE` of a view, a package, its body, a function, a procedure or a synonym, in
  the schema of the mocks, whose editions keep that type. Anything else is refused before any statement runs,
  naming the statement and its line: a table, DML, `DROP` or `ALTER` would change the database itself, and in a
  schema that does not edition the type, a `CREATE OR REPLACE` would replace the real object for good.
- **A spec replaced without its body** leaves the body to compile against it in the edition. The library compiles it
  at the end of the script, so a body that no longer fits the spec, such as one missing a function the new spec
  declares, is refused there, with its errors: replace the body in the same script, after the spec.
- **A synonym** can be replaced only in a schema whose editions keep synonyms. `penitent-mock-admin.sql` enables
  them when the schema's own private synonyms point to its packages, routines or views, which it could not edition
  otherwise (see [Preparing a shared test database](#preparing-a-shared-test-database)); in any other schema, a DBA
  can run `ALTER USER <schema> ENABLE EDITIONS FOR SYNONYM` on a test database, which cannot be undone, unless an
  object without editions uses one of the schema's synonyms, such as `CREATE TYPE price_t AS OBJECT (value
  money_syn)`, which makes it fail with `ORA-38819`. Then the test reaches the synonym's new target, from Java and
  from PL/SQL, and every other session the real one.
- **A package has stubs or is replaced by a script in a test, not both:** a stub rewrites the body as the default
  edition has it, so one would undo the other.
- **A statement that does not compile stops the script there,** with its errors, as a stub's would be; the statements
  before it stay applied until the edition goes.

### With JUnit 5, without Spring

`PlsqlMockExtension` does what `@EnablePlsqlMocks` does, for a test without Spring. Give it the `DataSource` the
application uses in tests, wrapped by `PlsqlMocks.wrap`, and create the code under test with it:

<!-- snippet: testing/junit -->
```java
// the DataSource the application uses in tests, wrapped
static DataSource dataSource = PlsqlMocks.wrap(pool);

@RegisterExtension
static PlsqlMockExtension mocks = PlsqlMockExtension.on(() -> dataSource);

CheckoutService checkout = new CheckoutService(PlsqlPackages.create(Freights.class, dataSource));

@Test
void adds_the_freight_to_the_subtotal() {
    // arrange
    Freights freights = mocks.mock(Freights.class);
    when(freights.calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));

    // act
    BigDecimal total = checkout.total(new BigDecimal("100.00"), "SP", "CE");

    // assert
    assertThat(total).isEqualByComparingTo("124.90");
}
```

A method can also take the test's `PlsqlMocks` as a parameter, `@Test`, `@BeforeEach` and `@AfterEach` alike; not
`@BeforeAll`, which runs before any test, and fails saying so. In a Spring test, a parameter takes it with
`@Autowired`, as Spring asks of every parameter it fills, so `void test(@Autowired PlsqlMocks mocks)`; without the
annotation, JUnit finds no one to fill it.

### With any other test framework

`PlsqlMocks` works on its own, so JUnit 4, TestNG or Spock use it directly: call `begin()` before each test and
`end()` after it, or use a `try` block:

<!-- snippet: testing/without-extension -->
```java
// the DataSource the application uses in tests, wrapped
DataSource dataSource = PlsqlMocks.wrap(pool);
CheckoutService checkout = new CheckoutService(PlsqlPackages.create(Freights.class, dataSource));

try (PlsqlMocks mocks = PlsqlMocks.on(dataSource)) {
    // begins the test: from here, stubs can be made
    mocks.begin();

    // arrange
    Freights freights = mocks.mock(Freights.class);
    when(freights.calculate("SP", "CE")).thenReturn(new BigDecimal("24.90"));

    // act
    BigDecimal total = checkout.total(new BigDecimal("100.00"), "SP", "CE");

    // assert
    assertThat(total).isEqualByComparingTo("124.90");
}
```

## Things to keep in mind

- **The mock only records; the code under test answers.** Unlike a Mockito mock, the object from `mocks.mock(...)`
  does not answer calls: it tells `when` and `verify` which routine and which arguments they are about. The stub
  lives in the database, so it is the code under test, or the application's interface, that gets the stubbed answer.
  A call on the mock that is neither stubbed nor verified, such as `freights.calculate("SP", "CE")` on its own, fails
  the test, saying so, at the next call on a mock or when the test ends.
- **Stub and apply scripts first, then act.** Each stub, and each script that replaces a package, recompiles its
  body, which discards the package's state in the sessions that used it: there, the next call of a package with state
  fails once with `ORA-04068`, and is not run again. A stub meant for the middle of a test can be made first, for its
  own arguments. [Good to know about stubs](#good-to-know-about-stubs) shows the message and the order that avoids it
  ([#57](https://github.com/rponte/penitent/issues/57)).
- **A call no stub matches fails,** with `ORA-20999`, so a missing stub never passes unnoticed, as Mockito's strict
  stubs. The message names the routine, shows the arguments, and the stubs they were compared with, the last first, as
  they are tried ([#320](https://github.com/rponte/penitent/issues/320)):

<!-- snippet: testing/no-stub-matches -->
```text
SHOP.FREIGHTS.CALCULATE: no stub matches the arguments ["SP","XX"]; the stubs, the last first: [any(),"AM"], ["SP","CE"]
```

An argument is shown as JSON: an object type, a record or a collection by its attributes, SQL `NULL` as `null`, and
national text as text, which a character the database's character set lacks may lose there, not in `verify`. A stub's
value is shown in the same form, beside `any()`, `isNull()` and `eqIgnoringFields(...)`. The message is built in the
mocked body, as the call may come from PL/SQL, and holds 2,048 bytes: a long argument is cut with its length, and the
stubs that do not fit are counted. Use `any()` for a stub that should answer every call.

- **A stubbed routine runs none of its real code.** What that code would have called, it no longer calls.
- **`verify` counts stubbed routines only.** A routine with no stub in the test records nothing, so verifying it is
  refused.
- **Tests that mock run one at a time** on a database: two tests cannot mock the same database at once.
- **The application and the mocks share the wrapped `DataSource`.** In Spring, that is the context's; without Spring,
  give the application and the extension the same one, from `PlsqlMocks.wrap`.
- **The pool needs one connection to spare,** for the mocks' own work, besides those the test holds.
- **In Spring, inject `DataSource`, not the pool's type,** such as `HikariDataSource`: the bean is wrapped. Use
  `unwrap` to reach the pool.
- **What can be stubbed, so far:** routines declared in a package spec, and standalone functions and procedures, in
  the test user's schema, answering with
  scalars, object types, collections, records of a package, `%ROWTYPE` records and `INDEX BY` collections. A
  parameter of an object type, a collection or a record is matched by value, except those listed under
  [Match an object type, a record or a collection by value](#stubbing-a-routine), and a stub cannot return a
  cursor yet, nor set one as an `OUT`, but leave it `NULL`, read as an empty list, or raise an error
  ([#63](https://github.com/rponte/penitent/issues/63)), nor a package behind a database link, refused as
  the call is ([#391](https://github.com/rponte/penitent/issues/391)). A private routine has no
  method to stub it through, and a wrapped body cannot be read. A package of another schema, called with its owner,
  is refused before anything is compiled ([#705](https://github.com/rponte/penitent/issues/705)). A routine of a
  package of Oracle's, or of another schema, called through a synonym, as `DBMS_UTILITY.get_time`, is stubbed: see
  [Stubbing a routine of Oracle's packages](#stubbing-a-routine-of-oracles-packages). A routine is stubbed through one interface in a
  test: two that bind it differently, by position and by name, are refused
  ([#87](https://github.com/rponte/penitent/issues/87)).

## Stubbing a routine of Oracle's packages

A routine of one of Oracle's packages, called without its owner, as the code usually does, is stubbed as any other
([#658](https://github.com/rponte/penitent/issues/658)):

<!-- snippet: untested -->
```java
@PlsqlPackage("DBMS_UTILITY")
interface Utility {
    BigDecimal getTime();
}

Utility utility = mocks.mock(Utility.class);
when(utility.getTime()).thenReturn(new BigDecimal("42"));
```

The mocks compile in the test's edition a package of the test user's schema named as Oracle's, a copy of its spec
whose routines call Oracle's: PL/SQL resolves a name without its owner to the schema's own package before the public
synonym. A routine without a stub answers as the real one, and the copy goes with the edition. The schema's units
that call the package without its owner, compiled before, are compiled again in the edition, so they reach the copy.

Through a private synonym of the schema, `CREATE SYNONYM dbms_utility FOR SYS.DBMS_UTILITY` or one of another name,
the stub works where the schema editions its synonyms (`ALTER USER ... ENABLE EDITIONS FOR SYNONYM`): the copy takes a
name of the mocks' own, `PENITENT_COPY_...`, and the synonym is replaced in the test's edition, pointing to it. The
units calling through the synonym follow it without being compiled again, and the synonym points to Oracle's package
again once the edition goes. In a schema that does not edition its synonyms, replacing it would change it for every
session, for good, so the stub is refused.

A package of another schema of the application, called without its owner through a synonym, is stubbed the same way
([#737](https://github.com/rponte/penitent/issues/737)): through a public synonym, the copy takes the synonym's name;
through a private synonym of the test user's schema, which it editions, the synonym points to the copy in the test's
edition.

<!-- snippet: untested -->
```java
// CREATE SYNONYM rates_pkg FOR ledger.rates_pkg, in the test user's schema
@PlsqlPackage("RATES_PKG")
interface Rates {
    BigDecimal getRate(String currency);
}
```

Nothing is created or changed in the other schema, which needs no editions. The test user needs `EXECUTE` on the
package, which it needs to call it anyway, and the grants on what the package's spec names, as a table whose column's
`%TYPE` a parameter takes. A name the spec gives without its owner is given its owner in the copy.

Called with its owner, by the interface (`@PlsqlPackage(schema = "LEDGER")`) or by a unit of the schema, as
`ledger.rates_pkg.get_rate(...)`, no copy catches the call: the package's own body is replaced in the test's edition,
under its owner, as the schema's own packages are, and goes with the edition
([#742](https://github.com/rponte/penitent/issues/742)). The other schema has to be prepared for it, once, on a test
database, by `penitent-mock-admin-other-schema.sql`, or on a disposable one by:

<!-- snippet: untested -->
```java
PlsqlMocks.prepare(admin, pool, "APP");
PlsqlMocks.prepareOtherSchema(admin, "APP", "LEDGER"); // once per other schema, after LEDGER exists
```

Until then, the stub is refused, naming the schema, the script and the method. What the script does, and what it
grants, is under [Preparing a shared test database](#preparing-a-shared-test-database). A wrapped body cannot be
replaced, and is refused.

A stub of such a routine is refused before anything is left compiled, saying why:

- **the spec declares pipelined functions**, as `DBMS_XPLAN`'s, `DBMS_STATS`'s and `DBMS_METADATA`'s, which the copy
  does not call through yet ([#725](https://github.com/rponte/penitent/issues/725));
- **the spec declares variables**, as `OWA_UTIL`'s, `DBMS_TYPES`'s and, on 21c only, `DBMS_RANDOM`'s (`CAPTURE_ON`
  and `REPLAY_ON`), whose state the copy's own would keep apart
  from Oracle's ([#726](https://github.com/rponte/penitent/issues/726));
- **the copy does not compile**, as `DBMS_SQL`'s, whose spec uses types no package can declare; Oracle's errors are
  in the message;
- **a unit the edition does not hold calls the package**, as a trigger or an object type, which the admin script does
  not edition, so it would never reach the copy ([#727](https://github.com/rponte/penitent/issues/727));
- **the spec is wrapped**, as `DBMS_AQ`'s;
- **the interface, or a unit of the schema, names the package with its owner**, as `SYS.DBMS_UTILITY`, in a call or
  only in a type, which the dictionary does not tell apart: such a call never reaches the copy. Another schema's
  package named with its owner, as `LEDGER.RATES_PKG`, is stubbed in its own body instead, once that schema is
  prepared ([#742](https://github.com/rponte/penitent/issues/742));
- **a name of the spec is another object in the copy**, as a table of the test user's schema named as one the
  package's spec names without its owner, whose column's `%TYPE` a parameter takes: the copy would take another type
  than the package's, and a value would pass through converted. Both objects are named
  ([#737](https://github.com/rponte/penitent/issues/737));
- **the schema has a private synonym of the package's name** and does not edition its synonyms.

For each of these, put a package of the schema in front of Oracle's, which the code under test calls, and stub that
one.

## Seeing what the mocks do

The mocks log what they do through SLF4J, under `io.github.rponte.penitent.mock`, so a test that does not behave as
expected can be followed step by step. Turn it on in the tests' configuration:

<!-- snippet: untested -->
```yaml
# src/test/resources/application.yaml
logging:
  level:
    io.github.rponte.penitent.mock: debug
    io.github.rponte.penitent.call: debug   # the calls too, to see the stubbed routine being called
```

The first mock above then logs its test from beginning to end:

<!-- snippet: untested -->
```text
DEBUG Began mocks         : edition PENITENT_MOCK_5F2A91C3D4E6 created in 18 ms
DEBUG Stubbed routine     : SHOP.FREIGHTS.CALCULATE('SP', 'CE') -> RETURN 24.90 in 11 ms
DEBUG Calling routine     : SHOP.FREIGHTS.CALCULATE <- Freights.calculate
DEBUG -> SQL              : {? = call SHOP.FREIGHTS.CALCULATE(P_ORIGIN => ?, P_DESTINATION => ?)}
DEBUG <- completed        : 3 ms
DEBUG Ended mocks         : edition PENITENT_MOCK_5F2A91C3D4E6 dropped in 15 ms
```

- **At `DEBUG`:** the edition of each test, each stub, with what it answers and to which arguments, each `verify`
  that passed, each statement a script applied, and the subtype each `%ROWTYPE` goes by in the test's edition (see
  [How it works](#how-it-works)).
- **At `TRACE`:** also the PL/SQL generated for each stub and each subtype, and the SQL of each statement applied, the
  first thing to read when a stub does not answer as expected.
- **At `WARN`:** only what is out of the ordinary, such as an edition left by a run that died, dropped when the next
  test begins.
- **At `INFO`,** the usual default, nothing: the tests stay quiet.

## How it works

The stub is not a Java trick: it is PL/SQL, compiled into the database, where only the test can see it.

- **An edition per test.** Oracle's
  [edition-based redefinition](https://docs.oracle.com/en/database/oracle/oracle-database/23/adfns/editions.html)
  lets a session see its own version of a package body, while every other session keeps seeing the real one. Each
  test gets an edition of its own, created before it and dropped after it.
- **Only the stubbed routine is rewritten,** or, for a standalone function or procedure, the routine itself. The
  library reads the package body the database has, parses it, and replaces the stubbed routine's code with generated
  code that records the call, checks the stubs and answers. Every other routine, and the routine's own declaration,
  stay as written, and the result is compiled into the test's edition. A stub made after the package was used
  recompiles it, which is what discards the package's state in the sessions that ran it.
- **The connections enter the edition through the `DataSource`.** An edition belongs to a session, and a pool reuses
  its sessions, so the wrapped `DataSource` moves each connection into the test's edition when it hands it out, and
  back when it is returned. In Spring, the edition begins before the test transaction and ends after it, and the stubs
  compile on a connection of their own, so they never commit the test transaction.
- **Calls are recorded in a table,** by an autonomous transaction, so `verify` sees them even when the test rolls back.
- **A script runs in the edition too.** `applyScript` and `@PlsqlMockScript` read the script as SQL*Plus does, check
  every statement against what the edition can hold, and only then compile each one into the test's edition, on a
  connection of the mocks' own, as a stub's body is.
- **A `%ROWTYPE` goes by a subtype in the test's edition.** In an edition other than the default one, Oracle cannot
  describe `TABLE%ROWTYPE` to the driver, and the call would fail with `ORA-17060`. So the first time a record of a
  table is bound in the test, the library compiles a package with `SUBTYPE ROW_T IS TABLE%ROWTYPE` into the edition,
  in the schema of the mocks, never in the table's, and binds the record by that name, which the driver resolves. Each
  table gets a package of its own, `PENITENT_ROW_` and the edition, numbered in the order the test binds the tables,
  which goes with the edition. The prefix `PENITENT_` is the library's: name no object of the schema with it. In the
  call log, the call shows it:

  <!-- snippet: untested -->
  ```text
  DEBUG Calling routine     : SHOP.FREIGHTS.DESCRIBE <- Freights.describe
  DEBUG -> SQL              : {? = call SHOP.FREIGHTS.DESCRIBE(P_ROW => ?)}
  DEBUG -> type name        : "SHOP".FREIGHT_ITEM%ROWTYPE as SHOP.PENITENT_ROW_5F2A91C3D4E6_1.ROW_T
  DEBUG <- completed        : 4 ms
  ```

[Architecture decision 0001](adr/0001-mocking-plsql-with-editions.md) has the design, the alternatives that were left
aside, and what was measured to back each choice.

## Preparing a shared test database

`PlsqlMocks.prepare` suits a database that exists only for the tests. On one that lives longer, apply the two scripts
yourself, once. Both come in the jar, under `io/github/rponte/penitent/mock/`, ready for a migration, a Flyway callback
or a container init script:

| Script | Run by | What it does |
|---|---|---|
| `penitent-mock-admin.sql` | a DBA | enables editions for the schema's packages, views, functions and procedures, and for its synonyms when its own private synonyms point to them, and grants `CREATE ANY EDITION` and `DROP ANY EDITION` |
| `penitent-mock-schema.sql` | the schema that owns the packages, or another user with the session's current schema set to it, as a migration tool such as Flyway may run it | creates the table `PENITENT_MOCK_CALLS` and the package `PENITENT_MOCK`, which record the calls. A schema prepared by an earlier version is refused by `begin()`, asking for the script to be applied again, which replaces the table |
| `penitent-mock-admin-other-schema.sql`, only to stub another schema's packages named with their owner | a DBA, after the two above, once per other schema, with `${schema}` and `${other_schema}` | enables editions in the other schema for the same types, the same way; compiles again, keeping their compiler settings, the units of other schemas that call its packages, whose first call after would otherwise fail once with `ORA-04068`; grants `EXECUTE` on `PENITENT_MOCK` to the other schema, whose replaced bodies record their calls there; and grants `CREATE ANY PROCEDURE` to the schema of the mocks ([#742](https://github.com/rponte/penitent/issues/742)) |

> **Only on a test database.** `ENABLE EDITIONS` cannot be undone. The admin script limits it to packages, views and
> standalone routines, so tables and object types are left as they are, but it is still a change for good to the
> schema. `CREATE ANY PROCEDURE`, which `penitent-mock-admin-other-schema.sql` grants, lets the schema of the mocks
> create or replace code in any schema of the database.

With Flyway, a placeholder takes one value per configuration, so `penitent-mock-admin-other-schema.sql` cannot run
once per schema from one file: for more than one other schema, copy it once per schema, with the names written in
place of the placeholders, or apply it outside Flyway, as a DBA or from a container init script.

Oracle refuses an object that editions do not cover depending on one they do, with `ORA-38819`, and the admin script
never uses `FORCE`, which would get past it but leave that object `INVALID` for good: a recompilation, such as a
Flyway callback's, cannot resolve an editioned object from one that is not. So, when Oracle refuses a type:

- **The schema's own private synonyms, pointing to its packages, routines or views,** are editioned too, with every
  type in one statement, as a synonym may point to a package whose body uses the synonym. They stay valid, pointing
  where they did, and a stub answers through them as through the package.
- **Anything else stops the script,** with `ORA-20998`, before it changes that type, naming each object and what to
  do:

  | What depends on the schema's packages, routines or views | What to do |
  |---|---|
  | a public synonym, which Oracle never editions | drop it, or replace it with private synonyms in the schemas that use it |
  | an object type's body, a trigger, a table or another object the script does not edition | make it not depend on them |
  | a materialized view | give it an evaluation edition, with `EVALUATE USING`, or make it not depend on them |
  | an object of another schema without editions | enable editions for that schema first, or make it not depend on them |
  | a private synonym of the schema, while an object without editions, such as a type's attribute, uses one of its synonyms | make that object not use the synonym: while it does, neither the synonym nor the package can be editioned |

For example:

<!-- snippet: untested -->
```text
penitent-mock-admin.sql: cannot enable editions for PACKAGE in SHOP: Oracle refuses an object that editions do
not cover depending on one they do (ORA-38819), and these do:
  - PUBLIC.SHOP_RATES, a public synonym for SHOP.RATES_PKG: a public synonym is never editioned; drop it, or replace
    it with private synonyms in the schemas that use it
FORCE is not used: it would leave them INVALID for good, as a recompilation cannot resolve an editioned object from
one that is not.
```

The packages are enabled by a statement of their own, before the views: a materialized view reading one of the
schema's views stops the script at the views, with the packages enabled, and a script replacing a view is refused
with what to do.

The library never applies them by itself: when a test begins, it checks them, and if something is missing, the test
fails with a message that lists everything missing and names the scripts.

## See also

- [Transactions and connections](transactions.md): how a test's calls take part in its transaction.
- [Spring and Spring Boot](spring.md): the interfaces as Spring beans.
- [Architecture decision 0001](adr/0001-mocking-plsql-with-editions.md): the design behind the mocks.
