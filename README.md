# Penitent

[![CI](https://github.com/rponte/penitent/actions/workflows/ci.yml/badge.svg)](https://github.com/rponte/penitent/actions/workflows/ci.yml)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.rponte/penitent-core)](https://central.sonatype.com/namespace/io.github.rponte)

Penitent gives you type-safe calls to Oracle PL/SQL from Java interfaces, checked against the database's own
signatures.

You describe a package as a Java interface, and Penitent builds every call from the routines' signatures in the
database dictionary: the compiler checks your calls, the database checks your interface, and Oracle type names and
parameter order are never written by hand.

```java
@PlsqlPackage("ORDERS_PKG")
public interface Orders {
    // FUNCTION calculate_freight(p_origin VARCHAR2, p_destination VARCHAR2) RETURN NUMBER
    BigDecimal calculateFreight(String origin, String destination);
}

Orders orders = PlsqlPackages.create(Orders.class, dataSource);
BigDecimal freight = orders.calculateFreight("SP", "CE");   // 25.5
```

## Design principles

Penitent is opinionated by design. It prioritizes: 

- **Correctness over convenience** — It refuses what it cannot map exactly, instead of guessing: a wrong value is worse than an error
- **Reliability over speed** — Each value checked before the call, the driver's own failures caught, a broken connection discarded
- **The database over configuration** — Signatures, types and parameter names come from Oracle's dictionary, never from strings in your code
- **Clear errors over generic ones** — Three exceptions, by whose fault it is, each naming your method, what the database has, and the fix
- **Explicit over implicit** — No hidden retries, no silent fallbacks, no commits of its own: a proxy behaves the same from its first call to its last
- **Plain Java over frameworks** — Interfaces, records and lists; the core needs only the JDK, the Oracle driver and SLF4J's API

The version is `0.37.0`. Every feature in the [compatibility table](docs/compatibility.md) has a test against a real
Oracle, but the library is in `0.x`, so the public API may still change between minor versions. The documentation is
at [rponte.github.io/penitent](https://rponte.github.io/penitent/).

## Installation

Pick the module that fits your application. The Oracle driver is a `provided` dependency, so your application chooses
it:

| Application | Module |
|---|---|
| Plain Java | `penitent-core` |
| Spring, without Boot | `penitent-spring` |
| Spring Boot | `penitent-spring-boot-starter` |
| Tests that stub PL/SQL, besides one of the above | `penitent-test`, with `<scope>test</scope>`: see [Testing](docs/testing.md) |

```xml
<dependency>
    <groupId>io.github.rponte</groupId>
    <artifactId>penitent-spring-boot-starter</artifactId>
    <version>0.37.0</version>
</dependency>
<dependency>
    <groupId>com.oracle.database.jdbc</groupId>
    <artifactId>ojdbc17</artifactId>
    <!-- managed by Spring Boot; without it, give a version such as 23.26.4.0.0 -->
</dependency>
```

## Quick start

Take a PL/SQL package like this one:

```sql
CREATE OR REPLACE PACKAGE orders_pkg AS
    FUNCTION  calculate_freight(p_origin VARCHAR2, p_destination VARCHAR2) RETURN NUMBER;
    PROCEDURE place_order(p_customer_id NUMBER, p_total NUMBER, p_order_id OUT NUMBER);
    FUNCTION  list_orders_by_customer_id(p_customer_id NUMBER) RETURN SYS_REFCURSOR;
END orders_pkg;
```

Describe it as a Java interface, with plain Java types. A method named after its routine in camelCase needs nothing
else; `@PlsqlRoutine` gives a method a name of your own:

```java
@PlsqlPackage("ORDERS_PKG")
public interface Orders {

    BigDecimal calculateFreight(String origin, String destination);

    void placeOrder(long customerId, BigDecimal total, PlsqlOut<Long> orderId);

    @PlsqlRoutine("LIST_ORDERS_BY_CUSTOMER_ID")
    List<OrderRow> ordersOf(long customerId);
}

public record OrderRow(Long id, BigDecimal total, String status) {
}
```

Create it once, and call it like any other Java object:

```java
Orders orders = PlsqlPackages.create(Orders.class, dataSource);

BigDecimal freight = orders.calculateFreight("SP", "CE");   // 25.5

PlsqlOut<Long> orderId = new PlsqlOut<>();
orders.placeOrder(42, new BigDecimal("100.00"), orderId);   // orderId.get() is the new order's id

List<OrderRow> rows = orders.ordersOf(42);                   // the cursor, already read into records
```

No `registerOutParameter`, no Oracle type names, no `ResultSet` loop. The mapping comes from the database itself:
Penitent reads each routine's signature from the dictionary once, matches your method to it, parameter by parameter
and type by type, and from then on every call binds and converts its values the same way. With the
[log](docs/logging.md) on, you see what it found and what it ran:

```text
DEBUG Read dictionary     : SHOP.ORDERS_PKG.PLACE_ORDER in 35 ms
DEBUG Calling routine     : SHOP.ORDERS_PKG.PLACE_ORDER <- Orders.placeOrder
DEBUG -> SQL              : {call SHOP.ORDERS_PKG.PLACE_ORDER(
DEBUG                         P_CUSTOMER_ID => ?,
DEBUG                         P_TOTAL       => ?,
DEBUG                         P_ORDER_ID    => ?
DEBUG                       )}
TRACE -> with bind values : P_CUSTOMER_ID=42, P_TOTAL=100.00
TRACE <- OUT values       : P_ORDER_ID=1
DEBUG <- completed        : 3 ms
```

Curious what that same call takes without Penitent?
[See how much boilerplate plain JDBC needs](docs/coming-from-jdbc.md): every type registered by hand, every
parameter in the right position, and every mistake found only when the call runs.

### Objects and collections

A routine often gives back more than a number or a text: an address, a list of tags, the rows of a query. Each is
plain Java, matched by name, with no Oracle type name in your code:

| In Oracle | In Java |
|---|---|
| an OBJECT type, a package's RECORD, a table's or a cursor's `%ROWTYPE` | a `record` or a JavaBean |
| a collection: a nested table or a `VARRAY` | a `List` |
| a `SYS_REFCURSOR` | a `List` of `record`s, as `ordersOf` above |

An OBJECT type, which is Oracle's closest thing to a class, goes both ways as a record:

```sql
CREATE TYPE postal_address_t AS OBJECT (
    street   VARCHAR2(100),
    city     VARCHAR2(60),
    zip_code VARCHAR2(9),

    MEMBER FUNCTION formatted RETURN VARCHAR2   -- see Anonymous blocks
);

FUNCTION normalize_address(p_address postal_address_t) RETURN postal_address_t;
```

<!-- snippet: types/object -->
```java
public record Address(String street, String city, String zipCode) {
}

Address normalizeAddress(Address address);
```

<!-- snippet: types/object-call -->
```java
customers.normalizeAddress(new Address("rua das flores 10", "Fortaleza", "60000-000"));
// Address[street=Rua Das Flores 10, city=FORTALEZA, zipCode=60000000]
```

A collection is a `List`, of texts or of those same records, and a parameter takes a `Set` or an array too:

```sql
CREATE TYPE tag_list_t AS TABLE OF VARCHAR2(30);
CREATE TYPE postal_address_list_t AS TABLE OF postal_address_t;

FUNCTION tags_of(p_id NUMBER) RETURN tag_list_t;
FUNCTION count_tags(p_tags tag_list_t) RETURN NUMBER;
FUNCTION cities(p_addresses postal_address_list_t) RETURN tag_list_t;
```

<!-- snippet: types/collection-methods -->
```java
List<String> tagsOf(long id);

int countTags(List<String> tags);
int countTags(Set<String> tags);
int countTags(String[] tags);

List<String> cities(List<Address> addresses);
```

<!-- snippet: types/collection-calls -->
```java
customers.tagsOf(1);                                    // [vip, newsletter]
customers.countTags(new String[] { "a", "b", "c" });   // 3
customers.cities(List.of(
        new Address("Rua A 1", "Fortaleza", "60000000"),
        new Address("Rua B 2", "Recife", "50000000"))); // [Fortaleza, Recife]
```

Records nest objects and lists at any depth, and JSON and dates have their own mappings: see
[Types](docs/types.md). A routine's `RAISE_APPLICATION_ERROR`, in turn, arrives as a `PlsqlRoutineRaisedException`
with its code and its text: see [Errors](docs/errors.md).

### With Spring Boot

Building a Spring Boot application? Penitent gets even simpler. Add the starter and there is no `create` to call:
every interface in your application's packages becomes a bean, ready to inject, and its calls take part in your
`@Transactional` methods.

```java
@Service
class CheckoutService {

    private final Orders orders;

    CheckoutService(Orders orders) {
        this.orders = orders;
    }

    @Transactional
    long checkout(long customerId, BigDecimal total) {
        PlsqlOut<Long> orderId = new PlsqlOut<>();
        orders.placeOrder(customerId, total, orderId);
        return orderId.get();
    }
}
```

One property, `penitent.validation.enabled: true`, checks every interface against the database at startup. With
Spring but without Boot, `@EnablePlsqlPackages` registers the beans. [Getting started](docs/getting-started.md) walks
through it all step by step.

### Testing with mocks

To test the Java around a PL/SQL call, you need the routine to answer what the test expects, whatever the real one
computes. Add `penitent-test`, and stub the routine in the style of Mockito, from the same interface the code calls:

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

- **The stub is real PL/SQL,** compiled against a real Oracle, so the code under test meets it wherever it calls the
  routine from: Java, or other PL/SQL that calls it.
- **It lives only while the test runs,** in an edition of the test's own, and the rest of the package stays real.
  Other sessions on the same database never see it.
- **Arguments match by value,** an object type, a record or a collection included, attribute by attribute;
  `eqIgnoringFields` leaves out what the test cannot predict, such as an id from a sequence.
- **A script can replace a view or a package,** only for the test, and `verify` checks how a routine was called.

[Testing](docs/testing.md) shows how to prepare a test database, test without Spring, and what to keep in mind.

## What it does not do

Penitent only calls PL/SQL, routines and anonymous blocks: keep your `JdbcTemplate`, jOOQ or ORM for plain SQL
queries, on the same `DataSource` and transaction. It leaves the pool and the transactions to you or to Spring, never
repeats a call that failed, and refuses a conversion that would lose information instead of guessing. The reasons are
in the [roadmap](docs/roadmap.md#by-design).

## Compatibility

Which Oracle JDBC driver works with which Oracle Database, as the build tests them on every change:

| Oracle JDBC driver | Oracle AI Database 26ai (23.26.4) | 26ai on the Autonomous Database (23.26.4.1) ⁴ | Oracle Database 23ai (23.9) ³ | Oracle 21c (21.3) | Oracle 19c (19.33) ⁴ | Oracle 12.2 (12.2.0.1) ⁵ |
|---|:---:|:---:|:---:|:---:|:---:|:---:|
| **23.x**: `ojdbc17`, `ojdbc11`, `ojdbc8` | ✅ | ✅ | ✅ | ✅ ² | ✅ ² | ✅ ² ⁵ |
| **21.x**: `ojdbc11`, `ojdbc8` | ✅ ¹ | ⚠️ ¹ | ✅ ¹ | ✅ | ✅ | ✅ ¹ ⁵ |
| **19.x**: `ojdbc10`, `ojdbc8` | ✅ ¹ | ⚠️ ¹ | ✅ ¹ | ✅ | ✅ | ✅ ¹ |
| **18.x** and older | ❌ | ❌ | ❌ | ❌ | ❌ | ❌ |

✅ the build runs the whole suite with the version's first artifact, and the others are the same code built for an older Java · ⚠️ the whole suite ran once, by hand, with each artifact of the version · ❔ not measured yet, on the [roadmap](docs/roadmap.md) · ❌ refused when a proxy is created and on each connection: a driver older than 19 failed on cursors, JSON and the mocks' `verify`, and read an `INDEX BY` back as nulls ([#400](https://github.com/rponte/penitent/issues/400))<br>
¹ except a `BOOLEAN` column in a cursor, which drivers before 23 cannot read, and a `TABLE OF BOOLEAN` sent, whose `false` they send as `TRUE`, refused: see [Driver versions](docs/compatibility.md#driver-versions).<br>
² except a `null` `BOOLEAN` that a `@PlsqlBlock` hands back as its `:result`, which driver 23 reads as `true` or
`false` before 23ai: Penitent warns, and [Database versions](docs/compatibility.md#database-versions) shows the ways
around it; a routine's is read right. Before 23ai, `BOOLEAN` exists only in PL/SQL.<br>
³ the predecessor of Oracle AI Database 26ai, the same release, 23, renamed 26ai from release update 23.26 on, with no
database upgrade; 23.9 is 23ai's last release update. Both behave alike.<br>
⁴ Oracle's Autonomous Database Free, the cloud service's database in a container, reached over TLS, as the cloud only
accepts it. It behaves as the other databases; the cloud itself is not measured: see
[Cloud](docs/compatibility.md#cloud).<br>
⁵ out of Oracle's support, run on each pull request and push to `main` on Penitent's own image, built from Oracle's
binaries, and with every artifact of drivers 19, 21 and 23 on demand. Oracle lists drivers 19 and 21 for it, not 23,
which passes the whole suite there too, as each build checks. A
RECORD's `NOT NULL` field sent `null` is read wrong there, without an error: see [Database
versions](docs/compatibility.md#a-null-in-a-records-not-null-field-read-wrong-on-oracle-122).

- **Java 17 and 21.** The build runs on both, on Java 17 with `ojdbc17`. `0.22.0` and earlier need Java 21.
- **The driver has a version of its own**, apart from the database's: drivers 21 and 19 talk to Oracle 26ai too.
  The number in the artifact, as in `ojdbc11`, is the Java version the jar is built for, not the driver version;
  `ojdbc17` exists only from driver 23 on, and `ojdbc10` only in driver 19.

You also need an SLF4J implementation to see the log, such as the Logback that Spring Boot ships, and, for
`@PlsqlBlock` and for binding by name without `@PlsqlParam`, to compile with `-parameters`, which the Spring Boot
parent turns on.

## Documentation

- [Calling routines](docs/routines.md): package and standalone routines, `DEFAULT`, overloads, synonyms, `OUT` and
  `IN OUT` parameters, and binding by position or by name.
- [Types](docs/types.md): scalars, booleans, time zones, JSON with `PlsqlJson`, OBJECT, RECORD, `%ROWTYPE`,
  collections and cursors.
- [Anonymous blocks](docs/anonymous-blocks.md) with `@PlsqlBlock`, for anything that is not a `package.routine` call.
- [Converters](docs/converters.md) for your own types, and enums stored by code.
- [Transactions and connections](docs/transactions.md): with Spring, with `PlsqlTransactions` in the core alone, or
  on a connection you manage.
- [Errors](docs/errors.md), [Validation](docs/validation.md), [Settings](docs/settings.md),
  [Logging](docs/logging.md) and [Spring and Spring Boot](docs/spring.md).
- [Testing](docs/testing.md) code that calls PL/SQL against a real Oracle, stubbing a routine of a package with
  `penitent-test`, in the style of Mockito, and replacing a view or a package with a script, only for the test.

New to it? [How Penitent works](docs/concepts.md) explains the terms, [Coming from JDBC](docs/coming-from-jdbc.md)
compares it with `SimpleJdbcCall`, and [Troubleshooting](docs/troubleshooting.md) goes through the common errors.
To see it at work, the [Spring Boot demo](examples/spring-boot-demo) shows each feature in an example with its tests,
against Oracle 26ai in a container; the examples are added one by one.
The [Javadoc](https://rponte.github.io/penitent/api/) covers the public API, which is everything outside
the packages named `internal`.

## Contributing

```
./mvnw verify    # requires Docker: the tests start their own Oracle through Testcontainers
```

[CONTRIBUTING.md](CONTRIBUTING.md) has the rules, how to run the build with another driver, and how to propose a
change. [CHANGELOG.md](CHANGELOG.md) lists what changed in each version.

## License

[Apache License 2.0](LICENSE).
