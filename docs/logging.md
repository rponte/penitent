# Logging

When a call does not do what you expected, the first thing to see is what was actually sent. Turn on two loggers,
and every call shows the routine, the SQL, the values in and out, and the time it took:

<!-- snippet: untested -->
```yaml
# application.yaml of a Spring Boot application
logging:
  level:
    io.github.rponte.penitent.call: debug
    io.github.rponte.penitent.bind: trace   # only where the data may appear in the log
```

## What a call looks like

The first call of `normalizeAddress`, from [Types](types.md#object):

<!-- snippet: composite -->
```text
DEBUG Read dictionary     : SHOP.CUSTOMERS_PKG.NORMALIZE_ADDRESS in # ms
DEBUG Calling routine     : SHOP.CUSTOMERS_PKG.NORMALIZE_ADDRESS <- Customers.normalizeAddress
DEBUG -> SQL              : {? = call SHOP.CUSTOMERS_PKG.NORMALIZE_ADDRESS(P_ADDRESS => ?)}
TRACE -> with bind values : P_ADDRESS=SHOP.POSTAL_ADDRESS_T('rua das flores 10', 'Fortaleza', '60000-000')
TRACE <- result           : SHOP.POSTAL_ADDRESS_T('Rua Das Flores 10', 'FORTALEZA', '60000000')
DEBUG <- completed        : # ms
```

- **`Read dictionary`** only shows up on the first call of each method, which is why that call takes longer. See
  [How Penitent works](concepts.md#what-happens-in-a-call).
- **`Read NOT NULL`** shows up once for each package RECORD a method sends, on its first call or in `validate`: which
  of its fields PL/SQL declares `NOT NULL`, and so which Penitent refuses to send `null`
  ([Compatibility](compatibility.md#a-null-in-a-records-not-null-field-refused)); never with
  [`CHECK_NOT_NULL_RECORD_FIELDS`](settings.md#features) off, which asks nothing. No view of the dictionary tells it,
  so Penitent asks the compiler, with a block per type that never runs. Every RECORD a method sends, or an interface in
  `validate`, is asked in one round trip: a line per type, with its fields, and one with the cost, or the cost on the
  type's line when there is one. At trace, the block that compiles them, and each block:

  <!-- snippet: untested -->
  ```text
  DEBUG Read NOT NULL       : fields of SHOP.ORDERS_PKG.ORDER_T: ID, PRIORITY
  DEBUG                       fields of SHOP.ORDERS_PKG.ITEM_T: QUANTITY
  DEBUG                       2 types, 2 blocks, 1 round trip, 2 ms
  TRACE -> SQL              : declare
  TRACE                         blocks sys.odcivarchar2list := ?;
  TRACE                         ...
  TRACE                       end;
  TRACE -> block 1 of 2     : begin
  TRACE                         if 1 = 0 then
  TRACE                           declare r "SHOP"."ORDERS_PKG"."ORDER_T";
  TRACE                           begin
  TRACE                             r."ID" := null;
  TRACE                             r."CUSTOMER" := null;
  TRACE                             r."PRIORITY" := null;
  TRACE                           end;
  TRACE                         end if;
  TRACE                       end;
  TRACE -> block 2 of 2     : begin
  TRACE                         ...
  ```

  It is SQL alone, at the `call` logger: the blocks hold no value. A block asks about at most 10 fields; when the
  database may have cut its answer short, a second round asks again from the field after the last one reported, under
  a label of its own, with its blocks numbered within it:

  <!-- snippet: untested -->
  ```text
  TRACE -> block 1 of 1     : begin
  TRACE                         ...
  TRACE -> round 2          : the same SQL, from the field after the last one reported
  TRACE -> block 1 of 1     : begin
  TRACE                         ...
  ```

- **`Driver describes`** shows up once for each package RECORD with a field of `PLS_INTEGER`, `BINARY_INTEGER` or a
  subtype of theirs, on the first call of a method that sends or reads it, or in `validate`: whether the driver can
  describe the type, which it cannot when such a field is of a subtype with a `RANGE`, such as `NATURAL`, and Penitent
  then refuses the RECORD ([#478](https://github.com/rponte/penitent/issues/478)). Penitent asks the driver to build
  one of nulls, so no value is sent; the driver asks the database for the type's shape with `SYS.DBMS_PICKLER`, in a
  round trip, unless the connection already knows it. It shows up too for each collection declared in a package of an
  OBJECT type or of a schema collection, which the driver cannot describe when the type was evolved by `ALTER TYPE`,
  `no, ORA-01427`, and Penitent then refuses the collection
  ([#653](https://github.com/rponte/penitent/issues/653)); Penitent asks the driver to build an empty one, in three
  round trips, unless the connection already knows it. `not known`, with the failure, says neither, and the call goes
  on:

  <!-- snippet: untested -->
  ```text
  DEBUG Driver describes    : SHOP.ORDERS_PKG.ITEM_T: yes (2 ms)
  DEBUG Driver describes    : SHOP.ORDERS_PKG.LINE_T: no, ORA-17060 (3 ms)
  ```

- **Values are shown as the database sees them:** an OBJECT shows up with its type name and its attributes, in the
  type's order, in both directions.
- **`-> type name`** only shows up when a type is bound by another name, which happens in a test with mocks, for a
  `%ROWTYPE`: see [Testing](testing.md#how-it-works). It is how to tell whether a call bound a type by another name:
  each call that does shows it.

## The loggers

Two loggers cover the calls, so you can see the SQL without exposing the data. One more covers the mocks of tests,
and one the validation at startup in Spring:

| Logger | Level | What it logs |
|---|---|---|
| `io.github.rponte.penitent.call` | `DEBUG` | The routine and the Java method, the SQL as sent to the driver or the block text, the elapsed time, the failure and the dictionary lookup |
| `io.github.rponte.penitent.bind` | `TRACE` | The values sent, the return value and the `OUT` values |
| `io.github.rponte.penitent.mock` | `DEBUG` | With `penitent-test`: the edition of each test, each stub and each `verify`; at `TRACE`, the PL/SQL generated for each stub. See [Testing](testing.md#seeing-what-the-mocks-do) |
| `io.github.rponte.penitent.spring.PlsqlPackagesValidator` | `INFO` | With `penitent-spring`, the validation at startup: how many interfaces it validated, and in how long; at `DEBUG`, with the starter's `penitent.validation.enabled`, how many interfaces it found among how many beans, and how long looking for them took. It logs through Spring's logging. See [Spring and Spring Boot](spring.md#spring-boot-starter) |

Penitent logs through SLF4J. Without an SLF4J implementation on the classpath, SLF4J warns once and discards the log.
Spring Boot already ships Logback.

## Many parameters, and collections

From 3 parameters on, the SQL and the values are logged one per line, with the names aligned, whether the interface
binds by position or [by name](routines.md#binding-by-name): every call names its parameters. The SQL is the one sent,
laid out: a call inside an anonymous block, as for a `BOOLEAN` that comes back with driver 23 before Oracle 23ai (see
[Compatibility](compatibility.md#a-null-boolean-from-driver-23-before-23ai)), is logged one statement per line. A
collection with more than one element is logged one element per line:

<!-- snippet: by-name-and-list -->
```text
DEBUG Read dictionary     : SHOP.ORDERS_PKG.COUNT_ORDERS in # ms
DEBUG Calling routine     : SHOP.ORDERS_PKG.COUNT_ORDERS <- OrderSearch.countOrders
DEBUG -> SQL              : {? = call SHOP.ORDERS_PKG.COUNT_ORDERS(
DEBUG                         P_CUSTOMER_ID => ?,
DEBUG                         P_STATUS      => ?,
DEBUG                         P_MIN_TOTAL   => ?
DEBUG                       )}
TRACE -> with bind values : 3 parameters
TRACE                         P_CUSTOMER_ID = 501,
TRACE                         P_STATUS      = 'OPEN',
TRACE                         P_MIN_TOTAL   = 100
TRACE <- result           : 0
DEBUG <- completed        : # ms
DEBUG Read dictionary     : SHOP.CUSTOMERS_PKG.TAGS_OF in # ms
DEBUG Calling routine     : SHOP.CUSTOMERS_PKG.TAGS_OF <- Customers.tagsOf
DEBUG -> SQL              : {? = call SHOP.CUSTOMERS_PKG.TAGS_OF(P_ID => ?)}
TRACE -> with bind values : P_ID=1
TRACE <- result           : [
TRACE                         'vip',
TRACE                         'newsletter'
TRACE                       ]
DEBUG <- completed        : # ms
```

The driver always receives the SQL on one line: the line breaks are only in the log.

## `OUT` values and failures

`OUT` values are logged on their own line, before the return value, and an `IN OUT` shows up in both directions. A
failure is logged on one line, without a stack trace, because the exception already reaches the caller:

<!-- snippet: out-and-failure -->
```text
DEBUG Read dictionary     : SHOP.ORDERS_PKG.APPLY_DISCOUNT in # ms
DEBUG Calling routine     : SHOP.ORDERS_PKG.APPLY_DISCOUNT <- Orders.applyDiscount
DEBUG -> SQL              : {call SHOP.ORDERS_PKG.APPLY_DISCOUNT(P_TOTAL => ?)}
TRACE -> with bind values : P_TOTAL=200
TRACE <- OUT values       : P_TOTAL=180
DEBUG <- completed        : # ms
DEBUG Read dictionary     : SHOP.ORDERS_PKG.ORDER_STATUS in # ms
DEBUG Calling routine     : SHOP.ORDERS_PKG.ORDER_STATUS <- Orders.orderStatus
DEBUG -> SQL              : {? = call SHOP.ORDERS_PKG.ORDER_STATUS(P_ORDER_ID => ?)}
TRACE -> with bind values : P_ORDER_ID=-1
DEBUG <- failed           : # ms: SQLException: ORA-01403: no data found | ORA-06512: at "SHOP.ORDERS_PKG", line # | ORA-06512: at line # | https://docs.oracle.com/error-help/db/ora-01403/
```

The message is the driver's, as it reaches the library. Driver 23 ends it with the link to the error's page;
drivers before it leave the link out.

## Good to know

- **Truncation:** text over 2000 characters and collections over 5 elements are truncated, with their size. LOBs and
  binary values are shown with their size only.
- **Cursors** are shown through the rows' `toString`, because a cursor cannot be read twice. A JavaBean without
  `toString` shows up as `Class@hash`.
- **One line, one record:** every log line, including the continuation of a collection or of the SQL, is a separate
  log record with the logger's prefix, so that `grep` still finds the logger and the level. That is also why this log
  is meant for development, staging and tests: in a log aggregator, one call becomes several records.
- **No forged lines:** a line break inside a value is logged as `\n`, so no value can create a line that looks like
  it came from Penitent.
- **One warning:** `io.github.rponte.penitent.call` also logs at `WARN`, once per method, when driver 23 runs against a
  database before 23ai and the method gets a `BOOLEAN` back, whose `null` that driver reads as `true` or `false`.
  [Database versions](compatibility.md#a-null-boolean-from-driver-23-before-23ai) shows the ways around it. The
  warning shows at the usual levels, `INFO` or `WARN`, without turning the call log on.
