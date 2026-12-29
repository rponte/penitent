# Penitent Spring Boot demo

A Spring Boot application that shows [Penitent](https://github.com/rponte/penitent) at work: a small shop, whose
customers, products and orders live in PL/SQL packages, called from Java interfaces. Each example is a package of
its own, with the interface that maps the PL/SQL, the migration that creates it, and the tests that prove what it
does, against a real Oracle.

It is a plain Spring Boot project: copy this folder alone, and it builds with Penitent from Maven Central.

## Running it

You need Java 21 and Docker. The tests start Oracle 26ai in a container, through Testcontainers, so there is nothing
to install or configure:

```
./mvnw verify
```

The first run downloads the Oracle image (`gvenzl/oracle-free:23.26.4-slim-faststart`, about 1 GB compressed). One
container serves every test of the run, and goes away when it ends.

To start the application on that same container:

```
./mvnw spring-boot:test-run
```

It creates the schema with Flyway and serves the shop's HTTP API on port 8080, such as
`curl -X POST localhost:8080/coupons/NOPE/redemptions`, which answers `404` with the routine's text. Against a
database of your own, run `ShopApplication` with `spring.datasource.url`, `spring.datasource.username` and
`spring.datasource.password` pointing at a schema with the [grants](#grants) below, and create `CARRIERS`, another
team's schema in example 9, with `src/test/resources/db/init/02_carriers_schema.sql`.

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

The demo uses the last release of Penitent, `0.38.0`, in the `penitent.version` property of `pom.xml`. To try it with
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
| `EXECUTE ON CARRIERS.RATES_PKG` | another team's package, which example 9 calls through a synonym | the application |
| `EXECUTE ON SYS.DBMS_ALERT` | waiting for an alert another session signals, in example 8 | the application |
| `CREATE JOB` | example 8's scheduler jobs, created, run and dropped | the application |
| `AQ_ADMINISTRATOR_ROLE` | creating and starting example 8's Transactional Event Queue | the migrations |
| `AQ_USER_ROLE` | enqueuing and dequeuing on the queue | the application |
| `EXECUTE ON SYS.DBMS_AQ` | the same, from a package of the schema, whose privileges cannot come from a role | the application |
| `EXECUTE ON SYS.DBMS_CRYPTO` | digests, keyed digests and ciphers, which example 8 calls: `PUBLIC` may not execute it | the application |
| `QUOTA UNLIMITED ON USERS` | room for the tables' rows | the migrations |
| `CREATE ANY EDITION` | an edition for each test that mocks a routine | the tests, granted by `PlsqlMocks.prepare` |
| `DROP ANY EDITION` | dropping that edition when the test ends | the tests, granted by `PlsqlMocks.prepare` |

Oracle itself grants `SHOP` three more, not to ask a DBA for, when a migration creates example 8's queue of several
consumers, `ORDER_NOTICES_QT`: `EXECUTE ON SYS.DBMS_AQ_BQVIEW`, `SELECT ON SYS.AQ$_UNFLUSHED_DEQUEUES`, and `SELECT`
on the queue table's view of buffered messages, `SYS.QT<n>_BUFFER`, its name numbered by the database.
`ReadmeGrantsTest` leaves them out.

### Editions, and a rule for the schema

Penitent's mocks, in `penitent-test`, rewrite a routine in an edition of the test's own, so the tests enable editions
on `SHOP` once, with `PlsqlMocks.prepare`, right after Flyway's migrations. That cannot be undone, and it holds a rule
for every example: **no object that editions do not cover may depend on the demo's packages**, such as a public
synonym for them, a trigger, a materialized view, a virtual column, a function-based index, or the body of an OBJECT
type that calls them. With one, enabling editions fails with `ORA-38819`, and `PlsqlMocks.prepare` names it. A private synonym
for one of them, as example 9's `LOGISTICS`, is covered: `PlsqlMocks.prepare` enables editions for synonyms along
with the packages.

## The examples

Each one is a package of `com.example.shop`, with the interfaces that map the PL/SQL, and its tests in
`src/test/java`. The PL/SQL is one schema, in `src/main/resources/com/example/shop`, which Flyway creates in three
kinds of file:

- **Tables and types, as versioned migrations,** `V0_<n>__<what>.sql`, applied once each, in order: they change by
  `ALTER`, a step at a time, as a table keeps its rows, and `CREATE OR REPLACE TYPE` fails with `ORA-02303` once a
  table or another type depends on the type.
- **Packages, as repeatable migrations,** `R__<package>.sql`, the spec and the body in one file: Flyway applies one
  again whenever its file changes, after the versioned ones, so a package is changed where it is written.
  An OBJECT type's body, `R__<type>.sql`, is one too: unlike its spec, it is replaced even when a table or another
  type depends on the type.
- **`afterMigrate.sql`, a callback** that Flyway runs after every migrate, which compiles what the migrations left
  `INVALID`: a type altered invalidates the packages that use it, whose files did not change, and repeatable
  migrations run in the order of their names, so a package created before one it uses is left invalid. Penitent
  refuses to call an invalid package, as [Deploying](https://github.com/rponte/penitent/blob/main/docs/deploying.md#a-compilation-that-fails)
  explains; `MigrationsTest` checks that nothing is left so.

| Example | What it shows | Code | Tests |
|---|---|---|---|
| 1. Scalars | `NUMBER`, `VARCHAR2`, `DATE`, `TIMESTAMP` and `BOOLEAN`, both ways; an `OUT` and an `IN OUT` with `PlsqlOut`; `NULL` as `Optional` and sent as `null`, and refused in a primitive; a flag stored as `'S'`/`'N'` with `@PlsqlBoolean` | [`Products`](src/main/java/com/example/shop/scalars/Products.java), [`products_pkg`](src/main/resources/com/example/shop/R__products_pkg.sql) | [`ProductsTest`](src/test/java/com/example/shop/scalars/ProductsTest.java) |
| 2. Composites | an OBJECT type inside another, both ways; a package RECORD holding an OBJECT and a collection; a package RECORD with a field of a table's `%ROWTYPE`, read into a record holding the row's record; a `%ROWTYPE` into a record and into a JavaBean, and sent; `@PlsqlAttr` for an attribute of another name; a `null` OBJECT both ways, and a RECORD left empty with `null` fields; `@PlsqlIgnoreAttributes`, read, refused when sent, and sent with `writesNull = true`; a record missing an attribute refused by `validate`; refused before the call, naming where: a text longer than the OBJECT's attribute declares, and a `null` into a field a package RECORD declares `NOT NULL`, which the routine would read as if it were not `NULL`, unless `penitent.features.check-not-null-record-fields` is turned off | [`Customers`](src/main/java/com/example/shop/composites/Customers.java), [`CustomerContact`](src/main/java/com/example/shop/composites/CustomerContact.java), [`customers`](src/main/resources/com/example/shop/V0_2__customers_tables.sql), [`address_t` and `customer_card_t`](src/main/resources/com/example/shop/V0_3__address_types.sql), [`customers_pkg`](src/main/resources/com/example/shop/R__customers_pkg.sql) | [`CustomersTest`](src/test/java/com/example/shop/composites/CustomersTest.java) |
| 3. Collections and cursors | a nested table of an OBJECT sent and read as a list of records; one of numbers sent, empty included; a `NULL` collection apart from an empty one, as `Optional<List<T>>`; a `VARRAY`; a collection of a package RECORD; an `INDEX BY PLS_INTEGER` read and sent with its keys, as a `Map<Integer, V>`, sparse keys reaching PL/SQL as they are; an `INDEX BY VARCHAR2` read and sent as a `Map<String, V>`, in Oracle's order of its keys, and a `null` key refused before the call; an OBJECT whose attribute is a collection of collections, its boxes each a list of SKUs, read and sent as a `List<List<String>>`; a `SYS_REFCURSOR` returned into records, with an enum, and an `OUT` cursor into JavaBeans; a cursor of a single column; a cursor with a column that is a cursor, `CURSOR(...)`, each order with its items read into a `List`, empty for an order without items, at a cost each row's child cursor has, which [A column that is a cursor](https://github.com/rponte/penitent/blob/main/docs/types.md#a-column-that-is-a-cursor) explains, with when a cursor of its own or `JSON_ARRAYAGG` is better | [`Orders`](src/main/java/com/example/shop/collections/Orders.java), [`orders` and their items](src/main/resources/com/example/shop/V0_4__orders_tables.sql), [the collection types](src/main/resources/com/example/shop/V0_5__order_types.sql), [`ShipmentPlan`](src/main/java/com/example/shop/collections/ShipmentPlan.java) and [its types](src/main/resources/com/example/shop/V0_16__shipment_plan_types.sql), [`orders_pkg`](src/main/resources/com/example/shop/R__orders_pkg.sql) | [`OrdersTest`](src/test/java/com/example/shop/collections/OrdersTest.java) |
| 4. Converters | a value object, `Money`, for a `NUMBER`, and `Sku`, for a `VARCHAR2`, through converters for the whole application, given by a `PlsqlSettingsCustomizer`; an enum by its name and a `UUID`, without a converter; an enum by a code with `@PlsqlConvert`, on a parameter, a method and a record's component; an interface with a converter of its own, created by hand; one replacing the application's converter of a type with `with`; `NULL` kept by `ofNullable`; a type without a converter refused by `validate` | [`Payments`](src/main/java/com/example/shop/converters/Payments.java), [`ConvertersConfiguration`](src/main/java/com/example/shop/converters/ConvertersConfiguration.java), [`payments`](src/main/resources/com/example/shop/V0_6__payments_tables.sql), [`payments_pkg`](src/main/resources/com/example/shop/R__payments_pkg.sql) | [`ConvertersTest`](src/test/java/com/example/shop/converters/ConvertersTest.java) |
| 5. JSON | Oracle's `JSON` type as the document's text, written back by Oracle without the spacing sent and each number by its value; as a `Map` and a `List`, numbers as `BigDecimal`; as the application's class through a Jackson converter; a text that is not JSON refused before the call; `NULL` as `null`; a `CLOB` checked `IS JSON`, a plain text kept as written, which the database checks; `PlsqlJson`, the document as a value, equal by its content, in the `JSON` type and in the `CLOB` | [`ProductSpecs`](src/main/java/com/example/shop/json/ProductSpecs.java), [`ProductSpecJson`](src/main/java/com/example/shop/json/ProductSpecJson.java), [`product_specs` and `product_labels`](src/main/resources/com/example/shop/V0_7__product_specs_tables.sql), [`product_specs_pkg`](src/main/resources/com/example/shop/R__product_specs_pkg.sql) | [`ProductSpecsTest`](src/test/java/com/example/shop/json/ProductSpecsTest.java) |
| 6. Stand-alone routines | functions and a procedure that live directly in the schema, outside any package, through an interface with `@PlsqlSchema`, the session's schema or one named; a parameter with a `DEFAULT`, left out by one method and given by another; an `OUT` from a procedure that writes; `@PlsqlPackage("")` refused, pointing to `@PlsqlSchema` | [`Pricing`](src/main/java/com/example/shop/standalone/Pricing.java), [`order_total`](src/main/resources/com/example/shop/R__order_total.sql), [`price_with_tax`](src/main/resources/com/example/shop/R__price_with_tax.sql), [`reprice_all`](src/main/resources/com/example/shop/R__reprice_all.sql) | [`PricingTest`](src/test/java/com/example/shop/standalone/PricingTest.java) |
| 7. Anonymous blocks | `@PlsqlBlock` calling an OBJECT's member method on an instance sent from Java; an OBJECT built in PL/SQL, read as its class's `@PlsqlType` names it, and a collection, with `resultType`; a cursor the block opens over a query of its own, with `OPEN :result FOR`; `@PlsqlType` on a record's class and on a collection parameter; a collection sent without it refused before the call; outputs besides `:result`, each a `PlsqlOut` at its placeholder: two of a `void` block, an `IN OUT` made with `PlsqlOut.of(value)` that the block hands to a routine, and a cursor it opens with `OPEN :rows FOR` into a `PlsqlOut<List<T>>`; a parameter the block leaves out on purpose with `@PlsqlTransient`, and refused without it; a scalar that declares its Oracle type, `@PlsqlType("VARCHAR2(20)")`, a longer value refused before the block runs, and a `:result` declared a `CLOB` with `resultType`, read whole past 32,767 bytes; an interface of blocks only, without `@PlsqlPackage` | [`Discounts`](src/main/java/com/example/shop/blocks/Discounts.java), [`Discount`](src/main/java/com/example/shop/blocks/Discount.java), [`discount_t`](src/main/resources/com/example/shop/V0_8__discount_type.sql) and [its body](src/main/resources/com/example/shop/R__discount_t.sql) | [`DiscountsTest`](src/test/java/com/example/shop/blocks/DiscountsTest.java) |
| 8. Oracle's own packages | interfaces for packages the schema does not own, named as PL/SQL names them, through their public synonyms, each with a happy path and an alternative: `DBMS_UTILITY`, a hash and the call stack, on which the call is an anonymous block; `DBMS_RANDOM`, an overloaded `VALUE` picked by the Java signature, and a seed that is the session's; `UTL_RAW`, a `RAW` as a `byte[]`; `UTL_MATCH`, and `NULL` sent; `DBMS_ASSERT`, and its refusals as the routine's errors, with Oracle's codes; `DBMS_APPLICATION_INFO`, a module read back through two `OUT`s on the same connection, and the client's information; `DBMS_METADATA.GET_DDL`, a `CLOB` with four `DEFAULT`s left out, and `ORA-31603`; `DBMS_OUTPUT`, a buffer of the session's, read a line per call, and empty, and all its lines through `GET_LINES`, its version named by `@PlsqlType`, and a `default` method; `DBMS_LOB`, a `String` picking the `CLOB`'s version and a `byte[]` the `BLOB`'s, above 32 KB, over the `BFILE`'s; `JSON_OBJECT_T` through an anonymous block; `DBMS_CRYPTO`, granted to the schema, a SHA-256, an HMAC and an AES cipher Java deciphers, and a key too short as Oracle's error | [`DbmsUtility`](src/main/java/com/example/shop/oracle/DbmsUtility.java), [`DbmsRandom`](src/main/java/com/example/shop/oracle/DbmsRandom.java), [`UtlRaw`](src/main/java/com/example/shop/oracle/UtlRaw.java), [`UtlMatch`](src/main/java/com/example/shop/oracle/UtlMatch.java), [`DbmsAssert`](src/main/java/com/example/shop/oracle/DbmsAssert.java), [`DbmsApplicationInfo`](src/main/java/com/example/shop/oracle/DbmsApplicationInfo.java), [`DbmsMetadata`](src/main/java/com/example/shop/oracle/DbmsMetadata.java), [`DbmsOutput`](src/main/java/com/example/shop/oracle/DbmsOutput.java), [`DbmsLob`](src/main/java/com/example/shop/oracle/DbmsLob.java), [`DbmsCrypto`](src/main/java/com/example/shop/oracle/DbmsCrypto.java), [`JsonObjects`](src/main/java/com/example/shop/oracle/JsonObjects.java) | [`OraclePackagesTest`](src/test/java/com/example/shop/oracle/OraclePackagesTest.java) |
| 8. Oracle's packages across sessions | `DBMS_ALERT`: a session registers and waits, through two `OUT`s, on a connection a transaction holds, and another signals: delivered when the signal commits, and never when it rolls back; `DBMS_SCHEDULER`: a job running a PL/SQL block, created by name to pick its version of `CREATE_JOB`, run in this session and in a job process of its own, which the call does not wait for, and dropped, its outcome in `USER_SCHEDULER_JOB_RUN_DETAILS`, and a block that fails as the routine's error; a recurring job, from a start and a calendar, enabled and disabled; a run under way stopped; a calendar's next run read as an `OffsetDateTime` `OUT`, and a calendar Oracle cannot read as its `ORA-27412`; a Transactional Event Queue of JSON, created by a migration: an `OrderEvent` published and consumed, a RECORD of the package, which writes it as the plain JSON document the queue holds, and says with a `BOOLEAN` whether one came, one published and rolled back never seen, one consumed and rolled back put back on the queue, and dequeued again one attempt on, and a consumer waiting for one another transaction commits; `DBMS_AQ.MESSAGE_PROPERTIES_T`, a record of Oracle's package, mapped twice, as what the publisher sends, a correlation id and a delay, and what the consumer reads; `DBMS_AQ` called directly, `ENQUEUE` and `DEQUEUE` with Oracle's option records and a `Map` picking the `JSON` payload's version, and an empty queue as `ORA-25228`, and `default` methods for the common use, a dequeue handing back an `Optional`, rolled back as the package's are | [`DbmsAlert`](src/main/java/com/example/shop/oracle/messaging/DbmsAlert.java), [`DbmsScheduler`](src/main/java/com/example/shop/oracle/scheduler/DbmsScheduler.java), [`OrderEvents`](src/main/java/com/example/shop/messaging/OrderEvents.java), [`OrderEvent`](src/main/java/com/example/shop/messaging/OrderEvent.java), [`MessageOptions`](src/main/java/com/example/shop/oracle/messaging/MessageOptions.java), [`MessageProperties`](src/main/java/com/example/shop/oracle/messaging/MessageProperties.java), [`DbmsAq`](src/main/java/com/example/shop/oracle/messaging/DbmsAq.java), [`EnqueueOptions`](src/main/java/com/example/shop/oracle/messaging/EnqueueOptions.java), [`DequeueOptions`](src/main/java/com/example/shop/oracle/messaging/DequeueOptions.java), [`stock_reports` and `ORDER_EVENTS`](src/main/resources/com/example/shop/V0_14__coordination_tables.sql), [`order_events_pkg`](src/main/resources/com/example/shop/R__order_events_pkg.sql) | [`AlertsTest`](src/test/java/com/example/shop/oracle/messaging/AlertsTest.java), [`SchedulerTest`](src/test/java/com/example/shop/oracle/scheduler/SchedulerTest.java), [`OrderEventsTest`](src/test/java/com/example/shop/messaging/OrderEventsTest.java), [`DbmsAqTest`](src/test/java/com/example/shop/oracle/messaging/DbmsAqTest.java) |
| 8. A queue with several consumers | `ORDER_NOTICES`, a classic Advanced Queuing queue of an OBJECT type, with two subscribers, `SHIPPING` and `BILLING`, created by a migration: a notice sent to one of them, read by that one only; to both, read by each, once; to no one named, read by every subscriber; the recipients sent as `SYS.AQ$_RECIPIENTS`, a schema collection of `SYS.AQ$_AGENT`, which a package of the schema copies into `DBMS_AQ.MESSAGE_PROPERTIES_T`'s `RECIPIENT_LIST`, a field Java cannot send, and `validate` refusing it mapped on `DBMS_AQ` directly, naming the field | [`OrderNotices`](src/main/java/com/example/shop/messaging/OrderNotices.java), [`OrderNotice`](src/main/java/com/example/shop/messaging/OrderNotice.java), [`Recipient`](src/main/java/com/example/shop/messaging/Recipient.java), [`ORDER_NOTICES`](src/main/resources/com/example/shop/V0_15__order_notices_queue.sql), [`order_notices_pkg`](src/main/resources/com/example/shop/R__order_notices_pkg.sql) | [`OrderNoticesTest`](src/test/java/com/example/shop/messaging/OrderNoticesTest.java) |
| 9. More of what real schemas have | overloaded functions, picked by the Java signature; `DEFAULT`s left out at the end of the list, by position, and anywhere, by name, with the parameters in Java's own order and `@PlsqlParam` for a `P_` prefix; a private synonym for a package of `SHOP`'s own and one for another schema's package, each named by the interface; a `TIMESTAMP WITH TIME ZONE` as an `OffsetDateTime`, its offset kept; an `INTERVAL DAY TO SECOND` as a `Duration` and an `INTERVAL YEAR TO MONTH` as a `Period`; a `CLOB` and a `BLOB` above 32 KB, as a `String` and a `byte[]`; a `VARCHAR2` above 32 KB refused before the call, pointing to a `CLOB` | [`Shipping`](src/main/java/com/example/shop/shipping/Shipping.java), [`ShippingByName`](src/main/java/com/example/shop/shipping/ShippingByName.java), [`Logistics`](src/main/java/com/example/shop/shipping/Logistics.java), [`Rates`](src/main/java/com/example/shop/shipping/Rates.java), [`shipments`](src/main/resources/com/example/shop/V0_9__shipments_tables.sql), [`shipping_pkg`](src/main/resources/com/example/shop/R__shipping_pkg.sql), the synonyms [`logistics`](src/main/resources/com/example/shop/R__logistics_synonym.sql) and [`rates`](src/main/resources/com/example/shop/R__rates_synonym.sql) and [`CARRIERS`](src/test/resources/db/init/02_carriers_schema.sql) | [`ShippingTest`](src/test/java/com/example/shop/shipping/ShippingTest.java) |
| 10. Transactions | a routine alone, without `@Transactional`, committed as the call ends by the pool's auto-commit; a `@Transactional` method with plain SQL through a `JdbcTemplate` and two routines, committed together, and rolled back together when the second routine raises an error; the same with `PlsqlTransactions`, the explicit way, `tx.using` and `tx.connection()`, declared with the starter's settings and Spring's exception translator, so that a commit that fails is a `DataAccessException`; a block inside a Spring transaction refused | [`Checkout`](src/main/java/com/example/shop/transactions/Checkout.java), [`ExplicitCheckout`](src/main/java/com/example/shop/transactions/ExplicitCheckout.java), [`OrderRepository`](src/main/java/com/example/shop/transactions/OrderRepository.java), [`Stock`](src/main/java/com/example/shop/transactions/Stock.java), [`stock_pkg`](src/main/resources/com/example/shop/R__stock_pkg.sql) | [`CheckoutTest`](src/test/java/com/example/shop/transactions/CheckoutTest.java) |
| 11. Errors | `RAISE_APPLICATION_ERROR` as `PlsqlRoutineRaisedException`, its code without the sign and its text alone; the codes as HTTP statuses, `404` and `409`, by a `@RestControllerAdvice`, with the routine's text in a `ProblemDetail`; a translator of the application's own, for every interface, turning one code into `CouponExpiredException`, `410`, and leaving the rest to Spring's; a primary key broken inside the routine, code `1`, with Spring's translator and the core's alike, and through a `JdbcTemplate`, `DuplicateKeyException` | [`Coupons`](src/main/java/com/example/shop/errors/Coupons.java), [`CouponsController`](src/main/java/com/example/shop/errors/CouponsController.java), [`CouponErrors`](src/main/java/com/example/shop/errors/CouponErrors.java), [`ErrorsConfiguration`](src/main/java/com/example/shop/errors/ErrorsConfiguration.java), [`CouponRepository`](src/main/java/com/example/shop/errors/CouponRepository.java), [`coupons`](src/main/resources/com/example/shop/V0_10__coupons_tables.sql), [`coupons_pkg`](src/main/resources/com/example/shop/R__coupons_pkg.sql) | [`CouponsTest`](src/test/java/com/example/shop/errors/CouponsTest.java) |
| 12. Bean Validation | `@Validated` on an interface, with constraints on its parameters, `@Positive` and `@NotBlank`, refused before the call with a `ConstraintViolationException`; `@Valid` on a record that maps an OBJECT, its components checked; a constraint on the return value, checked after the call; the same review without `@Validated`, refused by the database as the routine's error, `ORA-02290`; `verify` that a refused call never reaches the routine, and an accepted one once; the messages fixed in English | [`Reviews`](src/main/java/com/example/shop/validation/Reviews.java), [`Review`](src/main/java/com/example/shop/validation/Review.java), [`ValidationConfiguration`](src/main/java/com/example/shop/validation/ValidationConfiguration.java), [`reviews` and `review_t`](src/main/resources/com/example/shop/V0_12__reviews_tables.sql), [`reviews_pkg`](src/main/resources/com/example/shop/R__reviews_pkg.sql) | [`ReviewsTest`](src/test/java/com/example/shop/validation/ReviewsTest.java) |
| 13. Resilience4j | `@Retry` and `@CircuitBreaker` on an interface's methods, configured in `application.yaml`; a retry around a reservation that does not wait for a row another transaction holds, `ORA-00054`, Spring's `PessimisticLockingFailureException`, tried again by its class, `TransientDataAccessException`: taken on the second attempt, or the last attempt's exception, and the routine's errors never tried again; a circuit breaker around a slow quote, opened by slow calls though answered, and then failing at once, `CallNotPermittedException`, without reaching the database; the routine's errors neither a success nor a failure for it | [`Warehouse`](src/main/java/com/example/shop/resilience/Warehouse.java), [`warehouse_pkg`](src/main/resources/com/example/shop/R__warehouse_pkg.sql), [`Freight`](src/main/java/com/example/shop/resilience/Freight.java), [`freight_rates`, `freight_quotes` and `carrier_link`](src/main/resources/com/example/shop/V0_13__freight_tables.sql), [`freight_pkg`](src/main/resources/com/example/shop/R__freight_pkg.sql), [`application.yaml`](src/main/resources/application.yaml) | [`WarehouseTest`](src/test/java/com/example/shop/resilience/WarehouseTest.java), [`FreightTest`](src/test/java/com/example/shop/resilience/FreightTest.java) |
| 14. A controller tested with mocks | example 11's `CouponsController` through MockMvc, with `COUPONS_PKG`'s routines stubbed by `penitent-test`, `@EnablePlsqlMocks`: a value returned with no row in the table; the routine's errors raised by stubs, `thenThrow` and `doRaise(DUP_VAL_ON_INDEX)`, as `404`, `409` and `410`, through the application's translator; `verify` of what the request sent | [`CouponsController`](src/main/java/com/example/shop/errors/CouponsController.java), [`CouponErrors`](src/main/java/com/example/shop/errors/CouponErrors.java), of example 11 | [`CouponsControllerTest`](src/test/java/com/example/shop/controller/CouponsControllerTest.java) |
| 15. Startup | `penitent.validation.enabled` in `application.yaml`: the application starts against its schema, every interface checked; ahead of its schema, with an interface that maps a routine the package does not have yet, it does not start, naming the routine and what the package has, and the same with the interface created by hand as a bean; without the validation, it starts, and the same mismatch waits for the first call | [`application.yaml`](src/main/resources/application.yaml), [`CouponsOfANewerRelease`](src/test/java/com/example/newerrelease/CouponsOfANewerRelease.java) | [`StartupValidationTest`](src/test/java/com/example/shop/startup/StartupValidationTest.java) |
| 16. Mocks | a routine running for real, `FULFILL`, with the routines it calls stubbed by `penitent-test`: one of the same package, `CHECK_STOCK`, and one of another, `PAYMENT_GATEWAY_PKG.CHARGE`, a system the tests cannot reach; an `OUT` set by the stub, `out(...)`, which the real routine writes; errors raised by the stub, one the routine handles and one that reaches Java; `verify` of what the real routine sent, a record of the package, by value but for the moment of the call, with `eqIgnoringFields`, and `never()`; a stub matched by value; a call no stub matches, listing the arguments and the stubs | [`Fulfillment`](src/main/java/com/example/shop/mocks/Fulfillment.java), [`PaymentGateway`](src/main/java/com/example/shop/mocks/PaymentGateway.java), [`PaymentRequest`](src/main/java/com/example/shop/mocks/PaymentRequest.java), [`fulfillments`](src/main/resources/com/example/shop/V0_11__fulfillments_tables.sql), [`fulfillment_pkg`](src/main/resources/com/example/shop/R__fulfillment_pkg.sql), [`payment_gateway_pkg`](src/main/resources/com/example/shop/R__payment_gateway_pkg.sql) | [`FulfillmentTest`](src/test/java/com/example/shop/mocks/FulfillmentTest.java) |
| 17. The same on every machine | numbers and dates kept as text, as older code keeps them, converted in Java, one way, whatever the session's NLS settings, which the driver takes from the JVM's locale: a numeric text sent to a `NUMBER` and a `NUMBER` read into a `String`, the same with a comma as the session's decimal separator; a `DATE` read into a `String` as ISO 8601; the routine's own `TO_CHAR`, which still writes by the session; refused before the call: `1,5` for a number, a decimal for a `PLS_INTEGER`, a `LocalDate` sent to a `VARCHAR2` and a `VARCHAR2` read into a `LocalDate`, both by `validate`, and the converter that states the format, `DD/MM/YYYY`; a `java.time.Year`, a type Penitent does not carry, refused naming the converter | [`LegacyBilling`](src/main/java/com/example/shop/determinism/LegacyBilling.java), [`DayMonthYear`](src/main/java/com/example/shop/determinism/DayMonthYear.java), [`legacy_billing_pkg`](src/main/resources/com/example/shop/R__legacy_billing_pkg.sql) | [`LegacyBillingTest`](src/test/java/com/example/shop/determinism/LegacyBillingTest.java) |

Coming next: Oracle's own packages.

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
- **The demo's OBJECT types keep to their own attributes:** `discount_t`, of [anonymous blocks](#anonymous-blocks),
  has a member method, which reads only its attributes; one that called one of the demo's packages would break the
  [rule for the schema](#editions-and-a-rule-for-the-schema).

### Collections and cursors

- **Every collection is a `List`,** whatever its kind: a nested table or a `VARRAY` of the schema, a collection of a
  package, of a scalar, an OBJECT or a RECORD. The dictionary says what the element is, so the interface only says
  `List<OrderItem>`. A `VARRAY` keeps its maximum size in the database: a sixth element in a `VARRAY(5)` fails in
  PL/SQL.
- **`NULL` and an empty collection are two answers.** A routine that returns `NULL` gives `null`, and one that returns
  an empty collection an empty list; `Optional<List<T>>` makes the first an empty `Optional`, as `couponsOf` does for
  an unknown order, apart from an order without coupons. Sent, `null` goes as `NULL`, and an empty list as an empty
  collection.
- **An `INDEX BY` table comes with its keys as a `Map`.** `quantitiesOf` reads each quantity at its product id, in
  their order; read as a list, the keys would be lost. Sent, a `Map` goes at its keys, and a list from index 1. The
  driver carries the keys, through a `Map`.
- **A cursor is read whole during the call, and closed,** into a list of records, of JavaBeans or, for a single column,
  of its values: the list does not depend on the connection. Its columns are matched by name; a column without a
  property is skipped, and a property without a column is refused.

### Converters

- **A converter turns the domain's type into one Penitent already carries,** and back: `Money` into a `BigDecimal`
  for a `NUMBER`, `Sku` into a `String` for a `VARCHAR2`. It is a class implementing `PlsqlConverter<J, D>`, as
  `SkuConverter`, or an expression, `PlsqlConverter.ofNullable`, which keeps `NULL` as `null` without calling its
  functions. Penitent checks `D` against the routine's type, as it would a value of that type.
- **An enum by its name and a `UUID` need no converter;** an enum stored by a code that is not its name does, as
  `PaymentStatusConverter`, a `PlsqlEnumCodeConverter`, which refuses a code no constant has, listing the known ones.
- **Where a converter applies, the closest wins:** `@PlsqlConvert` on a parameter, a method or a record's component;
  then the converters the interface was created with; then the built-in conversions. Without any, a type Penitent
  does not carry is refused before the call, and by `validate`.
- **For the whole application, a `PlsqlSettingsCustomizer` bean:** the starter applies it to the settings of every
  interface it registers. An interface that needs converters of its own is created by hand, with
  `SpringPlsqlPackages.create`, from those settings and `PlsqlConverters.with`, which adds a converter or replaces the
  one of the same type. It is nested in `ConvertersConfiguration`, so that the starter's scan, which skips nested
  interfaces, does not register it twice. The validation at startup covers it all the same, as every interface of the
  context.

### JSON

- **No JSON library is needed for the `JSON` type:** a `String` holds the document's text, a `Map<String, Object>`
  an object, and a `List<Object>` an array, at any depth. Inside, every number is a `BigDecimal`, as Oracle stores
  JSON numbers as `NUMBER`s.
- **The text is checked before the call,** the same with every driver: `{'brand':'Acme'}` fails in Java, saying where,
  and the routine never runs.
- **What comes back is written by Oracle,** from the document it stored: without the spacing sent, and `1.50` as
  `1.5`. A `CLOB` or `VARCHAR2` column checked `IS JSON` keeps the text as written instead; to Penitent it is a plain
  text, so the database checks it, and refuses what is not JSON with `ORA-02290`, a `PlsqlRoutineRaisedException`.
- **`PlsqlJson` is the document as a value,** when the code should say the content is JSON: read as `text()`,
  `map()` or `list()`, and equal to another by the document, so the one sent equals the one Oracle wrote back, though
  `1.50` came back as `1.5`. It checks its text as it is made, so what is not JSON never reaches the database.
- **JSON kept as text, as on Oracle 19c, which has no `JSON` type:** the label's `CLOB`, checked `IS JSON`, maps as a
  `PlsqlJson` too. It goes as its text, comes back as written, and the text read back is checked as JSON; a `Map`
  would be refused there, as a text does not say it is JSON.
- **The application's own class goes through a converter** with its JSON library, as `ProductSpecJson` does with
  Jackson 3, which Spring Boot manages; the demo declares it in `pom.xml`, as Penitent brings none. It converts to a
  `PlsqlJson`, which says what the text is.

### Stand-alone routines

- **A routine outside a package is mapped like one inside it,** by an interface that stands for the schema:
  `@PlsqlSchema`, for the session's schema, or `@PlsqlSchema("SHOP")`. `DEFAULT`, `OUT`, overloads and binding by name
  work the same way.
- **An interface is of a package or of the schema, never both.** `@PlsqlPackage("")`, a package name erased by
  mistake, is refused, pointing to `@PlsqlSchema`, rather than quietly calling the schema's routines.
- **Each stand-alone routine is a repeatable migration of its own,** `R__<routine>.sql`, as a package is.

### Anonymous blocks

- **A block is for what has no `package.routine` shape:** an OBJECT's member method, which runs on an instance; a
  value built in PL/SQL; a cursor over a query of the block's own. For a routine, [stand-alone](#stand-alone-routines)
  or in a package, an interface without PL/SQL of your own is simpler.
- **`:name` is the Java parameter of that name, and `:result` the return value.** An interface of blocks only needs
  neither `@PlsqlPackage` nor `@PlsqlSchema`, and the starter registers it, and validates its placeholders at startup,
  as any other. The PL/SQL itself is compiled by Oracle only when the block runs.
- **What the dictionary would say, the annotations say:** a block has no signature there. `@PlsqlType` names the
  Oracle type of a composite on its class, as `Discount` does, for one sent and for `:result` alike, and of a
  collection sent on the parameter; `resultType` names the collection `:result` is, as a `List` has no class to
  annotate. A cursor opened with `OPEN :result FOR` needs neither. Forget one, and the call is refused before it
  reaches the database, saying what to add.
- **A scalar has no Oracle type of its own in a block:** it is sent and read as its Java type, so declare the type it
  is, a `BigDecimal` or a `LocalDate`, rather than a `String` that Oracle would write by the session's settings; see
  [Binds have no type of their own](https://github.com/rponte/penitent/blob/main/docs/anonymous-blocks.md#binds-have-no-type-of-their-own).

### Oracle's own packages

- **A package of Oracle's is mapped as the application's own,** by its name, `@PlsqlPackage("DBMS_UTILITY")`, as
  PL/SQL calls it, through its public synonym: Penitent reads its signatures from the dictionary, overloads and
  `DEFAULT`s included, and the starter registers and validates it at startup as any other. Its public routines need
  no grant: `PUBLIC` may execute them. Each interface links to its page in Oracle's
  [PL/SQL Packages and Types Reference](https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/).
- **A package's state is the session's:** `DBMS_RANDOM`'s seed, `DBMS_APPLICATION_INFO`'s module and `DBMS_OUTPUT`'s
  buffer live in the connection, so what one call sets, the next reads only on the same connection, inside one
  transaction; each call outside one may get another connection from the pool. What a test sets on the session, it
  sets back, as the connection goes back to the pool with it.
- **What Oracle refuses is the routine's error,** with Oracle's code: `DBMS_ASSERT`'s `ORA-44003` for a name that is
  not simple, `DBMS_METADATA`'s `ORA-31603` for an object that does not exist, `JSON_OBJECT_T`'s `ORA-40587` for a
  document that is not an object, each a `PlsqlRoutineRaisedException`.
- **`DBMS_OUTPUT` is a package as the others:** `PUT_LINE` writes to the session's buffer, and `GET_LINE` reads a
  line per call, through two `OUT`s, a status of 1 saying the buffer is empty. `GET_LINES` reads them all in one call:
  it has two versions that differ only in the collection, a PL/SQL table or `DBMSOUTPUT_LINESARRAY`, which a
  `List<String>` fits alike, so `@PlsqlType("DBMSOUTPUT_LINESARRAY")` on the parameter names the second. The array
  comes back longer than the lines it holds, padded with `null`s, so `getLines()`, a `default` method of the
  interface, keeps the count `GET_LINES` answers. `putLines` is a block, as the package has no routine that writes
  many lines: it loops over `PUT_LINE` in one call.
- **`JSON_OBJECT_T` goes through a block,** though it is an object type: its attributes are a handle to a document in
  the session's memory, not the document, so it is not one to map as a Java record, and what it does is in member
  methods, which only PL/SQL calls. The document comes and goes as a `PlsqlJson`, Oracle's `JSON` type in a block, so
  the block builds the object from it and hands it back with `TO_JSON`, without parsing or writing text; a `Map` would
  be refused before the call, as a block cannot tell JSON from text ([#286](https://github.com/rponte/penitent/issues/286)).
- **`DBMS_LOB` picks its version by the Java type:** its routines have versions for a `CLOB`, a `BLOB` and a
  `BFILE`; a `String` picks the `CLOB`'s and a `byte[]` the `BLOB`'s, of any size, as Penitent prefers a version of
  a type it sends over one of a `BFILE`, which it does not. Its names need `@PlsqlRoutine`, as `GETLENGTH`, which
  `getLength` would look up as `GET_LENGTH`.
- **`DBMS_CRYPTO` needs a grant,** as `PUBLIC` may not execute it, which the [table](#grants) lists: a SHA-256 and
  an HMAC the same as Java's, and a text enciphered with AES in the database, with its random key, deciphered by Java's
  `Cipher`; a key too short is Oracle's `ORA-28234`. Its algorithms are the package's constants, which only PL/SQL
  reads, so `DbmsCrypto` holds their values. `HASH` and `MAC` have versions for a `RAW`, a `BLOB` and a `CLOB`, and a
  `byte[]` fits the first two alike, which Penitent refuses as ambiguous, naming a block as the way out: the interface
  takes a `String`, which fits only the `CLOB`, whose text Oracle digests in AL32UTF8, Java's UTF-8.
- **`DBMS_SESSION.SLEEP`** is in [Resilience4j](#resilience4j)'s slow quote.

### Oracle's packages across sessions

- **What a session waits for, it waits for on one connection:** `DBMS_ALERT`'s `REGISTER` and `WAITONE` are the
  session's, so the waiting side calls both inside one transaction, on a thread of its own, which holds its
  connection; the signal is another session's, in a transaction of its own.
- **These packages answer to the commit,** as the rest of the database does: an alert signaled, or an event
  published, reaches the other session only once the transaction commits, and never when it rolls back; an event
  dequeued goes back to the queue when the dequeuing transaction rolls back. Penitent takes part in Spring's
  transactions, so `TransactionTemplate` and `@Transactional` decide. `OrderEvents` and `DbmsAq` are themselves
  `@Transactional`, on the interface: a call joins the caller's transaction, a service's, say, or opens one of its own,
  so it is committed as it ends without relying on the pool's auto-commit; only the tests that roll back open a
  transaction, with a `TransactionTemplate`.
- **An overload picked by name:** `DBMS_SCHEDULER.CREATE_JOB` has versions whose first three parameters are all
  texts, so by position the method would fit more than one, and `DbmsScheduler` binds by name: `JOB_TYPE` and
  `JOB_ACTION` pick the version for a PL/SQL block. It is the demo's case of names choosing between versions the
  types cannot tell apart, which the refusal itself suggests when the versions name their parameters differently. A
  job run in this session waits for its block, and raises its error as the routine's.
- **The scheduler commits,** as DDL does: creating, running or dropping a job ends the caller's transaction.
- **The queue goes through a package of the schema,** as an application usually wraps it, and Java publishes and
  reads an `OrderEvent`, the package's `ORDER_EVENT_T` RECORD. The package writes it as the `JSON` document the queue
  holds, with `JSON_OBJECT`, and reads it back with `JSON_VALUE`: the format stays in the database, Java needs no JSON
  library, and the queue holds plain JSON, which `DbmsAq` reads and writes in `OrderEventsTest` as any other client
  would. A RECORD is never `NULL`, so `NEXT_EVENT` hands the event back in an `OUT` and says with a `BOOLEAN` whether
  one came, which a `default` method turns into an `Optional`; the `OUT` is read either way, its fields `NULL` when
  none came, so `orderId` is a `Long`. The package needs `EXECUTE ON SYS.DBMS_AQ` granted to `SHOP` itself, as a package's
  privileges cannot come from a role; creating the queue, in a migration, takes `AQ_ADMINISTRATOR_ROLE`.
- **Or `DBMS_AQ` directly,** through `DbmsAq`: `ENQUEUE` and `DEQUEUE` with Oracle's own option records,
  `EnqueueOptions` and `DequeueOptions`, and the same `MessageOptions` and `MessageProperties`, the payload a `Map`.
  Each has versions for a payload of `JSON`, `RAW`, an OBJECT type and `XMLTYPE`: the `Map` picks the `JSON` one, as
  Penitent prefers a version of a type it sends over one of an `XMLTYPE`, which it does not. The package's constants,
  `ON_COMMIT` or `REMOVE`, which only PL/SQL reads, are in the interface. A dequeue that finds nothing is Oracle's
  `ORA-25228`. `default` methods cover the common use: `enqueue(queue, payload)` hands back the message's id, and
  `dequeue(queue, waitSeconds)` an `Optional`, empty on `ORA-25228`, each in the caller's transaction with the option
  records filled in.
- **A record of Oracle's own package, both ways:** `PUBLISH` and `NEXT_EVENT` each have a version that takes or hands
  back `DBMS_AQ.MESSAGE_PROPERTIES_T`, which Java maps twice, as two views of one type. `MessageOptions` is the
  publisher's: a delay, an expiration, a correlation id and the delivery mode, the fields `NOT NULL` in PL/SQL
  mapped and filled with the values the record starts with, which Penitent would refuse to send as `NULL`, the other
  fields ignored with `@PlsqlIgnoreAttributes` and `writesNull`. `MessageProperties` is the consumer's: the correlation id, the attempts and when it was enqueued, the
  other fields skipped when read. A message dequeued by a transaction that rolled back comes again with one attempt
  more, and a PL/SQL RECORD is never `NULL`: when no message came, every field is `null`. The package names the type
  as PL/SQL does, `DBMS_AQ.MESSAGE_PROPERTIES_T`, through the public synonym, and Penitent finds it behind it.
- **A queue with several consumers,** `ORDER_NOTICES`, a classic Advanced Queuing queue of `ORDER_NOTICE_T`, an
  OBJECT type, created by a migration with `SHIPPING` and `BILLING` as subscribers, each of which dequeues its own
  copy by its name, `DEQUEUE_OPTIONS_T.CONSUMER_NAME`. Not a Transactional Event Queue, as `ORDER_EVENTS` is: those
  refuse a recipient list, `ORA-24205`. `OrderNotices` sends an `OrderNotice` to the `Recipient`s it names, Oracle's
  `SYS.AQ$_AGENT`, or to every subscriber when it names none. The recipients go as `SYS.AQ$_RECIPIENTS`, a schema
  collection of `AQ$_AGENT`, which the driver sends and the package copies into `RECIPIENT_LIST`: the field itself
  cannot be sent from Java, as the next point says, and `OrderNoticesTest` shows `validate` refusing it, mapped on
  `DBMS_AQ` directly. No privilege more than the `ORDER_EVENTS` example's: `SYS.AQ$_RECIPIENTS` is `PUBLIC`'s.
- **What `DBMS_AQ` itself still does not let Java do**, measured on 23ai:
  - `RECIPIENT_LIST`, an `INDEX BY` of `SYS.AQ$_AGENT` inside the record, cannot be sent: Oracle evolved
    `AQ$_AGENT` with `ALTER TYPE`, and the driver cannot describe a collection declared in a package of such a type
    ([#653](https://github.com/rponte/penitent/issues/653)), so Penitent refuses it before the call, naming the field,
    and `MessageOptions` ignores it. It is only for a queue with several consumers, which the next point sends to
    through a package.
  - `USER_PROPERTY` is an `ANYDATA`, which Penitent does not map.
  - `SIGNATURE` maps as any OBJECT, but a Transactional Event Queue refuses one, with `ORA-24218`.
  - `PRIORITY` is left out: on this queue, a priority enqueued did not come back from the dequeue as sent, in PL/SQL
    alone too, and why was not found.
- **Each needs a grant a plain schema does not have,** as the [grants](#grants) list says. Each interface links to
  its page in Oracle's [PL/SQL Packages and Types Reference](https://docs.oracle.com/en/database/oracle/oracle-database/23/arpls/),
  and `OrderEvents` to the
  [Transactional Event Queues guide](https://docs.oracle.com/en/database/oracle/oracle-database/23/adque/index.html).

### More of what real schemas have

- **An overload is picked by the Java signature,** as PL/SQL picks it: a `long` for the version with a `NUMBER`, a
  `String` for the one with a `VARCHAR2`.
- **A `DEFAULT` is left out by leaving out the parameter,** one Java method for each way of calling the routine. By
  position, only the last ones can be; by name, any of them. A `null` is not "use the default": it is sent as `NULL`.
- **By position or by name, for an interface:** by position, the default, the Java names are free and the order is
  the routine's; by name, `bind = PlsqlBind.BY_NAME`, the order is free and the names are the routine's, with
  `@PlsqlParam` where they have a prefix, as `P_EXPRESS`. By name, a routine whose parameters change places keeps
  working, where by position two of the same type would swap values without an error: see
  [By position or by name](https://github.com/rponte/penitent/blob/main/docs/routines.md#by-position-or-by-name).
  `application.yaml` keeps the application by position, and `ShippingByName` declares its own.
- **A synonym is named as the application's code already names it,** never what is behind it. `LOGISTICS` is `SHOP`'s
  other name for its own `SHIPPING_PKG`, as older code of a schema often calls a package. `RATES` is `SHOP`'s name for
  `CARRIERS.RATES_PKG`, a package of another team's schema, which a DBA creates and `SHOP` may only execute: the
  `EXECUTE` grant is enough for Penitent to read its signature through the synonym. Either way, the call goes through
  the synonym, as PL/SQL's does, so one pointed elsewhere reaches its new package on the next call. The other schema's
  objects are created with it, by the DBA's script, not by the application's migrations; the application creates only
  the synonym.
- **A time zone type needs a Java type with one,** an `OffsetDateTime`, a `ZonedDateTime` or an `Instant`; the offset
  sent is the offset read. A `LocalDateTime` for it is refused, as it would lose the zone. An interval is a `Duration`
  or a `Period`, within its type's precision.
- **A `CLOB` or a `BLOB` is a `String` or a `byte[]` of any size;** a `VARCHAR2` or a `RAW` parameter holds 32,767
  bytes in PL/SQL, and a value above it is refused before the call, saying to declare the parameter a `CLOB`.

### Transactions

- **Penitent never commits nor rolls back:** a call runs in the transaction of the connection it gets. `stock_pkg`
  does neither, as a routine meant to take part in a larger transaction should: a routine's own `COMMIT` would
  commit everything the transaction did before the call, as
  [Transactions](https://github.com/rponte/penitent/blob/main/docs/transactions.md#when-the-routine-commits-or-rolls-back-by-itself)
  explains.
- **A call alone needs no `@Transactional`:** outside a transaction, it runs on a connection in auto-commit, as
  HikariCP, Spring Boot's pool, hands its connections out by default
  ([`autoCommit`](https://github.com/brettwooldridge/HikariCP#frequently-used), `true` unless
  `spring.datasource.hikari.auto-commit` says otherwise), so it is committed as it ends, as a `JdbcTemplate` call is.
  Penitent itself never commits, and a pool without auto-commit would lose the work, as
  [Transactions](https://github.com/rponte/penitent/blob/main/docs/transactions.md#a-pool-in-auto-commit) warns.
- **Inside a `@Transactional` method, the interfaces take part by themselves,** with the `JdbcTemplate` work: all of
  it committed when the method returns, and rolled back when an exception leaves it, a `PlsqlRoutineRaisedException`
  included. What ran before the failing call goes with it.
- **`PlsqlTransactions` is the explicit way,** for an application without Spring: a block committed when it returns,
  and rolled back on any exception, checked or not, which comes out as it was thrown. Inside it, an interface takes
  part through `tx.using`, and plain SQL through `tx.connection()`: a `JdbcTemplate` would run on a connection of its
  own, outside the block.
- **The starter registers it,** on the interfaces' `DataSource` and settings, with Spring's exceptions, so
  `ExplicitCheckout` injects it as any bean. A commit that fails, as on a constraint checked at the commit
  (`ORA-02091`), arrives as Spring's `DataAccessException`, as from the interfaces; `PlsqlTransactions.of(dataSource)`
  alone would give Penitent's `PlsqlExecutionException`.
- **One application, one transaction model:** in a Spring application, Spring's. A block outside any Spring
  transaction works, and one inside a Spring transaction is refused before it runs, as the two would commit apart.
- **These tests are not `@Transactional`,** unlike the other examples': a transaction of the test's around the call
  would hide the commit and the rollback they show. What each test commits, it deletes at its end.

### Errors

- **What the routine refuses is a `PlsqlRoutineRaisedException`,** with or without Spring: `getCode()` is the `ORA-`
  number without its sign, `20101` for the routine's `-20101`; `getReason()` the routine's text alone, ready to show;
  and `getMessage()` Oracle's whole message, with the PL/SQL stack, for the log. No `SQLException` to unwrap, no
  `ORA-` text to parse.
- **The codes become HTTP statuses where the application decides,** as `CouponErrors` does, a `@RestControllerAdvice`
  that answers a `ProblemDetail` with the routine's text. The controller only calls the package.
- **Oracle's own errors inside the routine are the routine's too:** a primary key broken by its `INSERT` is code `1`,
  `ORA-00001`, the same with Spring's translator and the core's. Through a `JdbcTemplate`, the same violation is
  Spring's `DuplicateKeyException`, a `DataIntegrityViolationException`: Penitent keeps a routine's error as the
  routine's, to be handled by its code.
- **A translator of the application's own** turns a code into an exception of its domain, `CouponExpiredException`.
  Given by a `PlsqlSettingsCustomizer`, it applies to every interface the starter registers, and to the
  `PlsqlTransactions` of [transactions](#transactions), so it delegates the rest to `SpringPlsqlExceptionTranslator`:
  the starter uses a translator as it is given, and one that delegated to the core's default would turn every other
  failure into a `PlsqlExecutionException` instead of Spring's `DataAccessException`.
- **Other database failures,** a lost connection, a deadlock, a package that does not compile, are not the routine's:
  with Spring, they arrive as a `DataAccessException`, as from a `JdbcTemplate`. See
  [Errors](https://github.com/rponte/penitent/blob/main/docs/errors.md).

### Bean Validation

- **Nothing of it is Penitent's:** an interface registered by the starter is a Spring bean, so `@Validated` on it,
  with `spring-boot-starter-validation`, makes Spring check its methods' constraints around each call, as for any
  bean.
- **An invalid argument never reaches the database:** Spring refuses it with a `ConstraintViolationException`, before
  the call takes a connection, naming each parameter that failed by its path, such as `removeReviewsBy.author`.
- **`@Valid` on a record checks its components,** with their own constraints, as `addReview.review.rating`. The record
  still maps `REVIEW_T` by its attributes' names; Penitent ignores the constraints.
- **A constraint on the return value is checked after the call,** on what the database sent back: the routine has run,
  and the exception, a runtime one, rolls back a `@Transactional` method it leaves.
- **Without `@Validated`, the database is the last check:** the same review breaks the table's `CHECK` inside the
  routine, `ORA-02290`, the routine's error, after a round trip.
- **The messages are in English, whatever the JVM's language:** by default Spring writes them in the thread's locale,
  the JVM's outside a web request, `não deve estar em branco` on a machine in Brazil. `ValidationConfiguration`, a
  `ValidationConfigurationCustomizer`, fixes the interpolator in English, so a log, an exception or a test reads the
  same everywhere.
- **`verify` shows the routine was never called,** with the routines stubbed by `penitent-test`: a call refused by
  validation is `never()`, and an accepted one reaches the routine once. A record is matched with `any()`, a text by
  its value.

### Resilience4j

- **Nothing of it is Penitent's:** an interface registered by the starter is a Spring bean, so Resilience4j's
  annotations work on its methods as on any bean's, `@Retry` on `Warehouse.reserve` and `@CircuitBreaker` on
  `Freight.quote`, with `resilience4j-spring-boot4` and `spring-boot-starter-aspectj`, and their settings in
  `application.yaml`.
- **What is worth trying again is a class of exception,** which Penitent and Spring's translator already sort: a lock
  another transaction holds, `ORA-00054`, or a deadlock, `ORA-00060`, arrive as Spring's
  `TransientDataAccessException`s; what the routine refused, `RAISE_APPLICATION_ERROR` or a constraint, as a
  `PlsqlRoutineRaisedException`, which would come back the same. `retry-exceptions` and `ignore-exceptions` say so,
  with no code to read.
- **A retry goes around the transaction, never inside it:** `reserve`, called outside a transaction, gets a connection
  for each attempt in auto-commit, as HikariCP, Spring Boot's pool, hands its connections out by default
  ([`autoCommit`](https://github.com/brettwooldridge/HikariCP#frequently-used), `true` unless
  `spring.datasource.hikari.auto-commit` says otherwise), so each attempt is committed as it ends. Penitent itself
  never commits, and a pool without auto-commit would lose the work, as
  [Transactions](https://github.com/rponte/penitent/blob/main/docs/transactions.md#a-pool-in-auto-commit) warns.
  Called inside a `@Transactional` method, the retry belongs on that method, so that each attempt is a new
  transaction: inside one, an attempt would run in a transaction that has already failed, with the locks it took.
- **A circuit breaker counts the database's failures and the slow calls,** `DataAccessException` in
  `record-exceptions` and `slow-call-duration-threshold`: a quote slower than 500 ms is answered, and counted slow.
  Once the window's calls are, the next ones fail at once, with `CallNotPermittedException`, without taking a
  connection, until `wait-duration-in-open-state` passes and a few calls try again.
- **The routine's errors are answers, not failures:** a destination the carrier does not serve is in
  `ignore-exceptions`, so a burst of them does not open the circuit for everyone else.
- **A circuit breaker does not cut a slow call short:** the call waits for the database as long as it takes.
  `@TimeLimiter` needs an asynchronous method, and the interfaces' are synchronous: to bound a call, use the driver's
  or the pool's timeouts, as [Resilience4j](https://github.com/rponte/penitent/blob/main/docs/spring.md#resilience4j)
  says.

### A controller tested with mocks

- **A stub says what a routine answers in this test,** a value or an error, in the style of Mockito, from the same
  interface the application calls: `when(coupons.redeem("NOPE")).thenThrow(-20101, "...")`. The controller test
  needs neither the rows the real package would read nor its rules, and an error that is hard to provoke for real,
  as an expired coupon, is one line.
- **Everything else is real:** the interface, the call, the application's translator, the controller and its mapping
  of errors to HTTP. A stub is PL/SQL, compiled in an edition of the test's own, which only the test sees and which
  goes when it ends, so the application calls the routine as always, and the database answers with the stub:
  ```text
  Began mocks         : edition PENITENT_MOCK_CA419128694E created in 48 ms
  Stubbed routine     : SHOP.COUPONS_PKG.REDEEM('NOPE') -> RAISE_APPLICATION_ERROR(-20101, 'coupon NOPE does not exist') in 1011 ms
  Calling routine     : SHOP.COUPONS_PKG.REDEEM <- Coupons.redeem
  Ended mocks         : edition PENITENT_MOCK_CA419128694E dropped in 66 ms
  ```
  The tests log it, as `src/test/resources/config/application.yaml` turns `io.github.rponte.penitent.mock` on.
- **`@EnablePlsqlMocks` on the test is all it takes,** on a schema prepared once by `PlsqlMocks.prepare`, as
  [Editions, and a rule for the schema](#editions-and-a-rule-for-the-schema) says. `mocks.mock(Coupons.class)` only
  records, for `when` and `verify`; a call on it alone fails the test.
- **`verify` checks what the code under test sent,** from Java or from PL/SQL, and counts only routines stubbed in the
  test.
- **A stub against a real call:** [errors](#errors) tests the same controller against the real package, which is
  the test to keep for the package's own rules; this one is for the controller's.

### Startup

- **`penitent.validation.enabled: true` checks every interface against the database when the application starts,**
  as `application.yaml` has it: each method's routine, its parameters and their types. A mismatch stops the
  application, naming the method and what the database has, as
  `CouponsOfANewerRelease.expire(String): routine SHOP.COUPONS_PKG.EXPIRE does not exist. Available: CREATE_COUPON, REDEEM`,
  rather than a failure at the first call, in production, which is what happens without it.
- **It covers every interface of the context:** what the starter registers, what an `@EnablePlsqlPackages`
  registers, and one created by hand as a bean, with `SpringPlsqlPackages.create`, as the converters example does.
- **The application needs the database to start,** which is the point: deployed before its migrations, or against
  the wrong schema, it does not start.
- **How the tests show it:** `StartupValidationTest` starts the application itself, as `main` does, with
  `CouponsOfANewerRelease`, an interface of a newer release. It lives outside `com.example.shop`, the package the
  starter scans, so that no other test's application registers it; the test adds its package with
  `@AutoConfigurationPackage`. An `@EnablePlsqlPackages` would not do: the starter's scan steps aside for it, and the
  application's own interfaces would be missing. Another test declares the same interface as a bean, created with
  `SpringPlsqlPackages.create`, and the application does not start either.

### Mocks

- **The routine under test runs for real; what it calls is stubbed.** `FULFILL` reads the order, adds it up and
  writes the fulfillment, as in production, while `CHECK_STOCK` and the gateway's `CHARGE` answer what each test says.
  A stub is PL/SQL, compiled in an edition of the test's own, so the real routine reaches it from PL/SQL as it would
  reach the real one, in its own package or in another; everything not stubbed stays real.
- **Stub what the test cannot control,** as `PAYMENT_GATEWAY_PKG`, which stands for another system: its real
  `CHARGE` fails, as the first test shows, so the others stub it. Or what would take rows to arrange, as a short stock.
- **A stub is made from the interface that maps the routine,** even one the application does not call from Java, as
  `PaymentGateway`, or a routine called only inside its package, as `checkStock`. A routine has to be in the package's
  spec to be stubbed: one of the body alone has no method to stub it through.
- **The test's `PlsqlMocks` comes as a field or as a parameter,** of a test or of `@BeforeEach`, with `@Autowired`, as
  Spring asks of every parameter it fills. A mock is made of the interface, `mocks.mock(PaymentGateway.class)`, or
  of the application's own bean, `mocks.mock(fulfillment)`, whose interface it finds behind the bean's proxy.
- **A procedure's stub takes the `doXxx()` family:** `doNothing()` with `out(...)` for the value of an `OUT`, which the
  real routine then writes, and `doThrow(code, text)` for an error, which the routine handles or lets through, to Java
  as a `PlsqlRoutineRaisedException`, as from the real one.
- **`verify` checks what the real routine sent,** `CHARGE` with the request `FULFILL` built, and `never()` that it
  did not call it at all. It counts only routines stubbed in the test, so a test that verifies `never()` stubs the
  routine too.
- **A record, an OBJECT or a collection is matched by value,** from the application's own class, as a scalar is:
  `PaymentRequest`, the package's `PAYMENT_REQUEST_T`, field by field, so `144.80` sent from Java matches the `144.8`
  Oracle holds. `eq` compares every field; `eqIgnoringFields(value, "requestedAt")` leaves out what the routine under
  test fills and the test cannot predict, here the moment of the call. In a stub, it answers that request only, and
  `any()` the rest.
- **A call no stub matches fails, saying why:** `ORA-20999` lists the arguments as the routine got them, the record
  by its fields, and the stubs it was compared with, the last first, as Mockito's strict stubs do.
- **The last stub that matches wins,** as in Mockito: `checkStock` answers `true` for any item, and `false` for one of
  3 units, made after.

### The same on every machine

- **Oracle would convert a value of another kind by the session,** whose NLS settings the driver takes from the JVM's
  locale and time zone: `1,5` a number on a machine in Brazil and an error in the United States, a `NUMBER` read as
  `1,5` or `1.5`, a date as `28/11/26` or `28-NOV-26`. Penitent knows every parameter's type from the dictionary, and
  converts in Java, one way, or refuses before the call; the tests change the session's settings to show it.
- **A numeric text is read as `BigDecimal` reads it,** a point as the decimal separator, and a `NUMBER` or a `DATE`
  read into a `String` is written one way, `102.5` and `2026-12-28T00:00:00`, whatever the session's.
- **Where only the application knows the format, it is refused,** saying how to state it: `1,5` for a number; a
  decimal for an integer, which Oracle would round; a date sent to a text or a text read into a date, whose format
  the routine has. `validate`, which the application runs at startup, refuses a pair refused whatever the value, as a
  `LocalDate` for a `VARCHAR2`; a value refused by what it is, as `1,5`, is refused on the call, which does not run.
- **The converter states the format at a single point,** as `DayMonthYear` does with `DD/MM/YYYY`, on the parameter
  and on the return value with `@PlsqlConvert`; not in the registry, which would apply it to a `DATE`'s `LocalDate`
  too. Better still, when the routine is the application's, a `DATE` parameter, for every caller.
- **The routine's own conversions are still the session's:** `amount_as_text`'s `TO_CHAR` writes `1,5` in a session
  with a comma. Penitent does not change the session, which belongs to the connection; to fix it for the routines
  that rely on it, set it in the pool's `connection-init-sql`.
- **A type Penitent does not carry is refused, naming the converter,** as a `java.time.Year` for a `NUMBER`, before
  the call; [converters](#converters) shows the converter. See
  [A value of another kind than its Oracle type](https://github.com/rponte/penitent/blob/main/docs/types.md#a-value-of-another-kind-than-its-oracle-type).
