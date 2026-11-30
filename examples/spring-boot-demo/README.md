# Penitent Spring Boot demo

A Spring Boot application that shows [Penitent](https://github.com/rponte/penitent) at work: a small shop, whose
customers, products and orders live in PL/SQL packages, called from Java interfaces. Each example is a package of
its own, with the interface that maps the PL/SQL, the migration that creates it, and the tests that prove what it
does, against a real Oracle.

It is a plain Spring Boot project: copy this folder alone, and it builds with Penitent from Maven Central.

## Running it

You need Java 21 and Docker. The tests start Oracle 23ai in a container, through Testcontainers, so there is nothing
to install or configure:

```
./mvnw verify
```

The first run downloads the Oracle image (`gvenzl/oracle-free:23.26.3-slim-faststart`, about 1 GB compressed). One
container serves every test of the run, and goes away when it ends.

To start the application on that same container:

```
./mvnw spring-boot:test-run
```

It creates the schema with Flyway and, having nothing to serve yet, stops. Against a database of your own, run
`ShopApplication` with `spring.datasource.url`, `spring.datasource.username` and `spring.datasource.password` pointing
at a schema with the [grants](#grants) below.

Every call shows up in the log, as the `io.github.rponte.penitent.call` logger writes it at `DEBUG`, which
`application.yaml` turns on; and in the tests, with the values sent and read, as `io.github.rponte.penitent.bind`
writes them at `TRACE`, which `src/test/resources/config/application.yaml` adds. `CallLogTest` checks it:

```text
DEBUG Calling routine     : SHOP.PRODUCTS_PKG.NAME_OF <- Products.nameOf
DEBUG -> SQL              : {? = call SHOP.PRODUCTS_PKG.NAME_OF(P_ID => ?)}
TRACE -> with bind values : P_ID=6
TRACE <- result           : 'Wireless mouse'
DEBUG <- completed        : 2 ms
```

## Penitent's version

The demo uses the last release of Penitent, `0.33.0`, in the `penitent.version` property of `pom.xml`. To try it with
a snapshot of the library, install it from the repository's root and pass its version, which the root's `pom.xml`
says:

```
cd ../..
./mvnw install -DskipTests
cd examples/spring-boot-demo
./mvnw verify -Dpenitent.version=$(../../mvnw -q -f ../../pom.xml help:evaluate -Dexpression=project.version -DforceStdout)
```

The library's CI does the same on every pull request, so a change that breaks an example fails there.

## Grants

The schema, `SHOP`, has only the privileges it needs, granted one by one: what to ask a DBA for. The tests create it
with `src/test/resources/db/init/01_shop_user.sql`, which says why each one is there, and `ReadmeGrantsTest` checks
that this table is what the database granted, no more and no less.

| Grant | What for | Who needs it |
|---|---|---|
| `CREATE SESSION` | connecting | the application |
| `CREATE TABLE` | the tables of the examples, and Flyway's history of the migrations | the migrations |
| `CREATE SEQUENCE` | sequences, as an identity column creates one | the migrations |
| `CREATE VIEW` | views over the tables | the migrations |
| `CREATE PROCEDURE` | packages, and stand-alone functions and procedures | the migrations |
| `CREATE TYPE` | OBJECT types and collections | the migrations |
| `CREATE SYNONYM` | another name for an object | the migrations |
| `QUOTA UNLIMITED ON USERS` | room for the tables' rows | the migrations |
| `CREATE ANY EDITION` | an edition for each test that mocks a routine | the tests, granted by `PlsqlMocks.prepare` |
| `DROP ANY EDITION` | dropping that edition when the test ends | the tests, granted by `PlsqlMocks.prepare` |

### Editions, and a rule for the schema

Penitent's mocks, in `penitent-test`, rewrite a routine in an edition of the test's own, so the tests enable editions
on `SHOP` once, with `PlsqlMocks.prepare`, right after Flyway's migrations. That cannot be undone, and it holds a rule
for every example: **no object that editions do not cover may depend on the demo's packages**, such as a trigger, a
materialized view, a virtual column, a function-based index, or the body of an OBJECT type that calls them. With one,
enabling editions fails with `ORA-38819`.

## The examples

Each one is a package of `com.example.shop`, with the interfaces that map the PL/SQL, and its tests in
`src/test/java`. The PL/SQL is one schema, in `src/main/resources/com/example/shop`, which Flyway creates in three
kinds of file:

- **Tables and types, as versioned migrations,** `V0_<n>__<what>.sql`, applied once each, in order: they change by
  `ALTER`, a step at a time, as a table keeps its rows, and `CREATE OR REPLACE TYPE` fails with `ORA-02303` once a
  table or another type depends on the type.
- **Packages, as repeatable migrations,** `R__<package>.sql`, the spec and the body in one file: Flyway applies one
  again whenever its file changes, after the versioned ones, so a package is changed where it is written.
- **`afterMigrate.sql`, a callback** that Flyway runs after every migrate, which compiles what the migrations left
  `INVALID`: a type altered invalidates the packages that use it, whose files did not change, and repeatable
  migrations run in the order of their names, so a package created before one it uses is left invalid. Penitent
  refuses to call an invalid package, as [Deploying](https://github.com/rponte/penitent/blob/main/docs/deploying.md#a-compilation-that-fails)
  explains; `MigrationsTest` checks that nothing is left so.

| Example | What it shows | Code | Tests |
|---|---|---|---|
| 1. Scalars | `NUMBER`, `VARCHAR2`, `DATE`, `TIMESTAMP` and `BOOLEAN`, both ways; an `OUT` and an `IN OUT` with `PlsqlOut`; `NULL` as `Optional` and sent as `null`, and refused in a primitive; a flag stored as `'S'`/`'N'` with `@PlsqlBoolean` | [`Products`](src/main/java/com/example/shop/scalars/Products.java), [`products_pkg`](src/main/resources/com/example/shop/R__products_pkg.sql) | [`ProductsTest`](src/test/java/com/example/shop/scalars/ProductsTest.java) |
| 2. Composites | an OBJECT type inside another, both ways; a package RECORD holding an OBJECT and a collection; a `%ROWTYPE` into a record and into a JavaBean, and sent; `@PlsqlAttr` for an attribute of another name; a `null` OBJECT both ways, and a RECORD left empty with `null` fields; `@PlsqlIgnoreAttributes`, read, refused when sent, and sent with `writesNull = true`; a record missing an attribute refused by `validate` | [`Customers`](src/main/java/com/example/shop/composites/Customers.java), [`customers`](src/main/resources/com/example/shop/V0_2__customers_tables.sql), [`address_t` and `customer_card_t`](src/main/resources/com/example/shop/V0_3__address_types.sql), [`customers_pkg`](src/main/resources/com/example/shop/R__customers_pkg.sql) | [`CustomersTest`](src/test/java/com/example/shop/composites/CustomersTest.java) |

Coming next: collections and cursors, converters, JSON, stand-alone routines, anonymous blocks, Oracle's own
packages, overloads and defaults, transactions, errors, Bean Validation, Resilience4j, a controller tested with mocks,
validation at startup, and the mocks of `penitent-test`.

### Composites

- **Nothing in Java names an Oracle type.** A record or a JavaBean maps an OBJECT, a RECORD or a `%ROWTYPE` by the
  names of its attributes, `customerId` to `CUSTOMER_ID`, or `postalCode` to `ZIP` with `@PlsqlAttr("ZIP")`, never
  by position; the dictionary says which type each parameter has.
- **Every attribute needs a property, and every property its attribute,** all the way down: a `%ROWTYPE` record
  maps every column of the table. `validate`, which the application runs at startup, refuses a class that leaves one
  out, naming it. A column the record does not map is named with `@PlsqlIgnoreAttributes`: read, it is skipped;
  sent, the record is refused, since `NULL` would go in its place and `UPDATE ... SET ROW` would empty it, unless
  `writesNull = true` says that is what the routine expects.
- **A RECORD is never `NULL` in PL/SQL:** one the routine leaves empty comes back with every field `null`, its
  collection too. A whole OBJECT can be `null`, both ways.
- **The demo's OBJECT types keep to attributes:** a member method that called one of the demo's packages would break
  the [rule for the schema](#editions-and-a-rule-for-the-schema).
