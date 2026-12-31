# Troubleshooting

The problems people run into most, by the message or the symptom you see. Every message on this page is what
Penitent prints, word for word.

A mapping error always starts with the method and the types of its parameters, as in `countOrders(long, String):`,
so you can tell overloads apart, and then says what was looked up and what exists.

| You see | Go to |
|---|---|
| `does not exist or is not visible`, `does not exist. Available: ...` | [The routine or package is not found](#the-routine-or-package-is-not-found) |
| `the method declares ...`, `is OUT; declare PlsqlOut<T>` | [The method does not match the routine](#the-method-does-not-match-the-routine) |
| `parameter names are not in the bytecode` | [Parameter names are missing](#parameter-names-are-missing) |
| `parameter ... looks for ..., which ... does not have` | [Binding by name fails](#binding-by-name-fails-for-an-interface-that-used-to-work) |
| `cannot convert`, `does not fit in`, `has no time zone` | [A value does not convert](#a-value-does-not-convert) |
| `is not a number read the same way`, `would be read from its text`, `is not an interval read the same way`, `more than it holds` | [A value does not convert](#a-value-does-not-convert) |
| `is not one: declare`, `Object would leave its Java type to the driver` | [Scalars](types.md#scalars): the message names the Java types to declare |
| `binary floating point, which does not hold`, `holds no NaN nor infinity` | [Scalars](types.md#scalars) and [Limits of Oracle's types](types.md#limits-of-oracles-types) |
| `Oracle would put '¿' in its place, silently` | [A character the database's character set cannot hold](types.md#a-character-the-databases-character-set-cannot-hold) |
| `ORA-17072` | [A value of another kind than its Oracle type](types.md#a-value-of-another-kind-than-its-oracle-type): Penitent keeps the driver's code and says what it means |
| `is NOT NULL in PL/SQL, and` | [A RECORD's NOT NULL field](types.md#a-records-not-null-field) |
| `cannot be sent nor read (ORA-17060)` | [A RECORD the database cannot describe](types.md#a-record-the-database-cannot-describe) |
| `a collection declared in a package`, `ORA-01427` | [A collection of an evolved type](types.md#a-collection-of-an-evolved-type) |
| `which Penitent does not carry` | [Types Penitent does not carry](types.md#types-penitent-does-not-carry), and [XMLTYPE](types.md#xmltype) |
| `and the Map has a null key`, `does not fit it` | [An `INDEX BY` with its keys](types.md#an-index-by-with-its-keys) |
| `is not read: declare java.sql.Timestamp` | [Collections](types.md#collections): an `INDEX BY` of `DATE` or `TIMESTAMP` |
| `which PL/SQL holds up to 32,767 bytes` | [Limits of Oracle's types](types.md#limits-of-oracles-types), and in a test with mocks [Things to keep in mind](testing.md#things-to-keep-in-mind) |
| `ORA-06502 came from the call, before` | [Constraints on a routine's parameters](errors.md#good-to-know-constraints-on-a-routines-parameters) |
| `is not an Oracle type as PL/SQL spells it`, `a scalar type, but is` | [A scalar's Oracle type](anonymous-blocks.md#a-scalars-oracle-type), in a block |
| `is not a type Penitent carries`, `has two converters for`, `returned ..., where its D is`, `converts it to an Object` | [Converters](converters.md) |
| `does not cover attribute(s)` | [A composite is missing an attribute](#a-composite-is-missing-an-attribute) |
| `more than one version of ... matches the method` | [Overloaded routines](routines.md#overloaded-routines): the message says what tells the versions apart |
| `no stub matches the arguments`, in a test with mocks | [Things to keep in mind](testing.md#things-to-keep-in-mind): the message lists the stubs it compared, the last first |
| `changed since this proxy described it`, `ORA-04068`, `ORA-17049` | [A call fails after a deploy](#a-call-fails-after-a-deploy-while-it-worked-before) |
| a wrong result after a deploy, with no error | [A call returns a wrong value after a deploy](#a-call-returns-a-wrong-value-after-a-deploy-with-no-error) |
| a time an hour off in a region whose rules changed, as `America/Sao_Paulo` after 2019, with no error | [Time zone files](compatibility.md#time-zone-files): the database's file is older than its rules ([#500](https://github.com/rponte/penitent/issues/500)); `DBMS_DST` updates it |
| the first call takes long | [The first call is slow](#the-first-call-is-slow) |
| `ORA-12516` under load | [Connections run out](#connections-run-out) |
| `nested cursor`, `ran out of cursors`, `ORA-01000` | [Cursors run out](#cursors-run-out) |

## The routine or package is not found

<!-- snippet: package-not-found -->
```text
orderStatus(long): package SHOP.ORDER_PKG does not exist or is not visible to this user
```

<!-- snippet: routine-not-found -->
```text
calculateFrieght(String, String): routine SHOP.ORDERS_PKG.CALCULATE_FRIEGHT does not exist. Available: APPLY_DISCOUNT, CALCULATE_FREIGHT, CANCEL_ORDER, COUNT_ORDERS, DESCRIBE, ORDER_STATUS, PLACE_ORDER
```

**What to do:** check the name, the schema and the grant, in that order.

- **A typo** in `@PlsqlPackage`, `@PlsqlRoutine` or the method name. The second message lists what the package does
  have; remember that `calculateFreight` looks for `CALCULATE_FREIGHT`.
- **Another schema:** Penitent looks in the session's schema unless you say otherwise. Use
  `@PlsqlPackage(value = "ORDERS_PKG", schema = "SALES")`, or name a synonym the session can see.
- **No grant:** the dictionary only shows what the session can see. A package in another schema needs
  `GRANT EXECUTE ON sales.orders_pkg TO <your user>`.
- **A name created in double quotes,** such as `"ordersPkg"`, must be written with the quotes:
  `@PlsqlPackage("\"ordersPkg\"")`. See [names](routines.md#other-schemas-synonyms-and-quoted-names).

## The method does not match the routine

<!-- snippet: procedure-as-function -->
```text
cancelOrder(long): the method declares a return value, but SHOP.ORDERS_PKG.CANCEL_ORDER is a procedure and returns nothing; use void
```

<!-- snippet: wrong-arity -->
```text
calculateFreight(String): the method declares 1 parameter, but SHOP.ORDERS_PKG.CALCULATE_FREIGHT expects 2: [P_ORIGIN VARCHAR2, P_DESTINATION VARCHAR2]
```

<!-- snippet: out-without-plsqlout -->
```text
placeOrder(long, BigDecimal, Long): P_ORDER_ID of SHOP.ORDERS_PKG.PLACE_ORDER is OUT; declare PlsqlOut<T> in this position, not Long
```

**What to do:** change the method to what the message says the database has. A procedure maps to a `void` method, and an `OUT` or `IN OUT` parameter to
a `PlsqlOut<T>`. Only `DEFAULT` parameters can be left out: at the end of the list, or anywhere when binding
[by name](routines.md#binding-by-name).

To find every mismatch of an interface at once, instead of one call at a time, run
[`PlsqlPackages.validate`](validation.md) in a test.

## Parameter names are missing

<!-- snippet: parameters-flag -->
```text
upper(String): parameter names are not in the bytecode (compile with -parameters) or use @PlsqlParam on each one
```

**What to do:** compile with `-parameters`, or give each parameter a `@PlsqlParam`.

An [anonymous block](anonymous-blocks.md) binds `:name` by the Java parameter's name, and so does binding by name
without `@PlsqlParam`. Java only keeps parameter names in the class file when you compile with `-parameters`:

<!-- snippet: untested -->
```xml
<plugin>
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-compiler-plugin</artifactId>
    <configuration>
        <parameters>true</parameters>
    </configuration>
</plugin>
```

The Spring Boot parent already turns it on. With Gradle, add `options.compilerArgs << '-parameters'` to the
`JavaCompile` tasks.

## Binding by name fails for an interface that used to work

<!-- snippet: unknown-name -->
```text
countOrders(long): parameter customerId looks for P_CUSTOMER, which SHOP.ORDERS_PKG.COUNT_ORDERS does not have. Parameters: [P_CUSTOMER_ID NUMBER, P_STATUS VARCHAR2, P_MIN_TOTAL NUMBER]. Use @PlsqlParam with the Oracle name.
```

**What to do:** give the parameter the Oracle name with `@PlsqlParam`, or bind the interface by position.

- **A Java name that does not follow the routine's:** there is no prefix convention, so `customerId` looks for
  `CUSTOMER_ID`, not `P_CUSTOMER_ID`. Use `@PlsqlParam("P_CUSTOMER_ID")`.
- **A global `BY_NAME`**, in [Settings](settings.md) or `penitent.bind`, also applies to the interfaces written for
  binding by position. Give those `bind = PlsqlBind.BY_POSITION`, or add `@PlsqlParam` to their parameters.

## @PlsqlParam does not name the parameter at its position

<!-- snippet: param-not-at-its-position -->
```text
countOrders(long): parameter customerId declares @PlsqlParam("P_CUSTOMER"), but the parameter at its position in SHOP.ORDERS_PKG.COUNT_ORDERS is P_CUSTOMER_ID NUMBER. Bound by position, @PlsqlParam binds nothing and must name that parameter: fix the name, or bind by name, with bind = PlsqlBind.BY_NAME on its @PlsqlPackage or @PlsqlSchema.
```

**What to do:** bound by position, `@PlsqlParam` binds nothing, so Penitent checks that it names the parameter at its
position. Fix the name, or remove it, or bind the interface by name, where it is what binds.

- **The routine renamed the parameter:** the check is what caught it. Update the name.
- **The parameters are in another order than the routine's:** by position the order is what binds. Reorder them, or
  bind by name.

## A value does not convert

Penitent refuses a value that would change on its way, rather than let it arrive different. Each message names where
the value is, its Oracle type, the value, and what to declare. There are two kinds.

### The Java type cannot hold the value

The value is fine, but the type the method declares would lose part of it:

<!-- snippet: null-primitive -->
```text
roundToCents(BigDecimal): the return value of SHOP.ROUND_TO_CENTS: NULL does not fit in long; declare Long
```

<!-- snippet: boolean-literal -->
```text
vipFlag(long): the return value of SHOP.CUSTOMERS_PKG.VIP_FLAG: cannot convert 'S' to boolean: expected 'Y' or 'N'. Use @PlsqlBoolean to declare other literals.
```

<!-- snippet: local-on-tstz -->
```text
deliveryDeadline(LocalDateTime): P_ORDERED_AT of SHOP.CUSTOMERS_PKG.DELIVERY_DEADLINE is TIMESTAMP WITH TIME ZONE, and LocalDateTime has no time zone; declare OffsetDateTime, ZonedDateTime or Instant
```

| The message says | What happened | What to do |
|---|---|---|
| `NULL does not fit in long` | A `NULL` would become `0` | Declare the wrapper, `Long` |
| `cannot convert 'S' to boolean` | A flag Penitent does not know would become `false` | Declare the literals with `@PlsqlBoolean` |
| `NULL does not fit in boolean` | A `NULL` flag would become `false` | Declare `Boolean`, or say what `NULL` means with `@PlsqlBoolean(nullAs = NullAs.FALSE)` |
| `the literal 'S' of @PlsqlBoolean is not a number` | A number cannot hold that literal | Declare numeric literals, or leave them out for `1`/`0` |
| `is a collection of BOOLEAN, and driver 19 sends each of its elements that is not null as TRUE` | Every `false` would arrive as `TRUE` | Send it with driver 23, or as numbers: see [A collection of BOOLEAN](types.md#a-collection-of-boolean) |
| `LocalDateTime has no time zone` | The time zone would be dropped | Declare a type that keeps it, as the message lists |

### A value of another kind than its Oracle type

A text sent to a number, a date to a text, a text read into a date: Oracle would convert it by the session's NLS
settings, which the driver takes from the JVM's locale, so the same call would answer differently on another
machine. Penitent converts it in Java where there is one conversion; where only you know the format, it refuses:

<!-- snippet: date-on-text -->
```text
lastOrderOn(long): the return value of SHOP.CUSTOMER_DATES_PKG.LAST_ORDER_ON is a VARCHAR2, and a LocalDate would be read from its text by a format the text does not state, which only you know: declare a String and parse it in Java with that format, as LocalDate.parse(text, DateTimeFormatter.ofPattern("dd/MM/yyyy")), or declare a converter with @PlsqlConvert; or declare the value a DATE, if the routine is the application's
```

| The message says | What happened | What to do |
|---|---|---|
| `is a NUMBER, and '1,5' is not a number read the same way on every session` | A text that is not a number on every session | Send a `BigDecimal`, or the text with a point, `"1.5"` |
| `is a PLS_INTEGER, an integer, and 1.5 has a fraction` | A decimal sent to an integer, which Oracle would round | Round it in Java, as `value.setScale(0, RoundingMode.HALF_UP)` |
| `is a VARCHAR2, and 1.5 has a fraction` | A decimal sent to a text, whose separator depends on the session | Send a `String` formatted in Java |
| `is a VARCHAR2, and a LocalDate would be written in the session's date format` | A date sent to a text | Send a `String` formatted in Java, or use a [converter](converters.md#d-is-checked-against-the-routines-type) |
| `is a DATE, and a String would be read in the session's date format` | A text sent to a date | Parse it in Java and send a `LocalDate` |
| `is a VARCHAR2, and a LocalDate would be read from its text` | A text read into a date, as above | Read a `String` and parse it, or use a converter |
| `is not an interval read the same way everywhere` | An interval's text in neither of Oracle's forms | Write `+01 02:03:04.5` or `P1DT2H3M4.5S`, or send a `Duration` or a `Period` |
| `has days, which an INTERVAL YEAR TO MONTH does not hold` | Days that Oracle would drop | Send years and months only |
| `more than it holds, up to 99 days` | More days or years than the type's precision | Send a value that fits, or widen the type |
| `digits of a second's fraction, which Oracle would round` | More fraction than the type keeps | Round it in Java, as `value.truncatedTo(ChronoUnit.MICROS)` |
| `is not a type Penitent carries` | A Java type Penitent has no conversion for, as a class of yours or a `LocalTime`, in a routine or a block | Declare a [converter](converters.md); for a time of day, [one of the form the routine keeps it in](converters.md#a-time-of-day) |

[A value of another kind than its Oracle type](types.md#a-value-of-another-kind-than-its-oracle-type) has every case,
and the ways out.

## A composite is missing an attribute

<!-- snippet: missing-attribute -->
```text
normalizeAddress(Address): Address does not cover attribute(s) of POSTAL_ADDRESS_T: [ZIP_CODE VARCHAR2]. Available properties: [STREET, CITY]. Use @PlsqlAttr to declare the name, or @PlsqlIgnoreAttributes on the class for an attribute it does not map.
```

**What to do:** add the property, or map a different name with `@PlsqlAttr("ZIP_CODE")`. If the class does not
map the attribute on purpose, name it in `@PlsqlIgnoreAttributes("ZIP_CODE")` on the class: see
[Attributes the class does not map](types.md#attributes-the-class-does-not-map).

A class that ignores attributes can be read, but sending it, as an `IN` or an `IN OUT`, is refused with
`... ignores ZIP_CODE of POSTAL_ADDRESS_T, with @PlsqlIgnoreAttributes, so it can be read, but not sent`: Penitent
would send `NULL` there, and a routine that writes the value as a whole would empty the column. Declare
`writesNull = true` only if the routines that receive it expect `NULL` there; otherwise, map the attribute.

Every Oracle attribute needs a Java property, matched by name: `zipCode` is `ZIP_CODE`. And every property needs
its attribute: one that has none, as after the attribute was dropped or renamed, is refused with `... has a property
that no attribute of ... has`. Map it with `@PlsqlAttr`, or mark it `@PlsqlTransient` if it is the application's
own.

## A call fails after a deploy, while it worked before

**What to do:** read the message: it says what changed, and whether the next call works by itself.

The PL/SQL changed under the running application: Penitent described the routine before the change, the driver kept
the old types in each connection, or the session had state in a package that was compiled again.

- **`ORA-04068: existing state of packages has been discarded`:** a package with state was compiled again. Each
  connection fails once, and the next call works. Penitent does not repeat the call, since the package's state was
  lost. In a test with mocks, the message says which stub or script recompiled it, after the session had used it:
  make the stubs before the test acts ([Testing](testing.md#good-to-know-about-stubs)).
- **`... changed since this proxy described it: ...`:** the routine, or a type it takes, changed. Penitent read it
  again, and the rest of the message says what no longer fits the method, as a new proxy would. Update the method or
  the Java type.
- **`... changed since this proxy described it, and was described again: the call did not run, and the next one uses
  the new signature`:** the routine changed, and the method still fits it, as when a parameter is renamed and the
  interface binds by position. Nothing ran, so nothing is to undo, and the next call works: the message shows the
  parameters before and now. Oracle's `PLS-00306` follows, and stays the exception's cause and code. Whether to call
  again is the application's choice: see [Errors](errors.md#when-the-driver-fails-itself).
- **`PLS-00306` alone, the same on every call:** the routine raises it itself, from its own dynamic PL/SQL, and its
  signature did not change. Penitent checks that by reading the routine again, at most once a second, and leaves the
  error as Oracle says it.
- **`... is INVALID, and what it takes and returns cannot be read until it compiles`:** a migration left the package,
  or the standalone routine, invalid, and a compilation of it failed, as when a type it uses was dropped and created
  again. Oracle then lists none of its routines, so Penitent cannot read them, and a proxy that cannot read them does
  not call them, which is what would make Oracle compile them. Compile it, as the message says, and read its errors
  in `ALL_ERRORS`; better, have each migration compile what it left invalid, as
  `DBMS_UTILITY.COMPILE_SCHEMA(schema => USER, compile_all => FALSE)` does in a Flyway `afterMigrate` callback, as in
  [A compilation that fails](deploying.md#a-compilation-that-fails).
  Penitent does not compile it itself: it does not change the database. On 19c, Penitent's lookup of the name
  compiles it already, and the call works.
- **`ORA-21700: object does not exist or is marked for deletion`, or, on Oracle 11.2, `ORA-00902: invalid
  datatype`, with "A type this call uses was most likely replaced":** a type was replaced with
  `CREATE OR REPLACE TYPE ... FORCE` since the proxy described it. The call fails once; the next one reads the types
  again and works. An `ORA-00902` with an `ORA-06512`, which names the routine, is the routine's own error.
- **`ORA-17049`, with "The driver keeps, in each connection, a type as it was when the connection first used it":**
  a type changed, and the connection still has the old one. Renew the pool's connections, or restart the
  application.
- **`ORA-04063: package body ... has errors`, or `ORA-04065`, on every call, after a deploy:** the package's spec
  changed, and its body was not compiled again yet. The calls fail until it is: deploy the spec and the body together,
  as in [The spec, and the DDL itself](deploying.md#the-spec-and-the-ddl-itself).
- **Calls that wait, during a deploy:** the DDL that replaces a package waits for the calls in progress, and the calls
  after it wait behind it. See [The spec, and the DDL itself](deploying.md#the-spec-and-the-ddl-itself).
- **`ORA-03138`, `ORA-03113` or "No more data to read from socket"** on a call with a `%ROWTYPE`: the database closed
  the connection, after the table changed. The pool replaces it; update the Java type if a column was added. **If new
  connections fail the same way**, a session read the `%ROWTYPE` again past a column added, and the database keeps it
  broken for every session, until a DBA runs `ALTER SYSTEM FLUSH SHARED_POOL`, or, on 19c, compiles the package: see
  [A column added to the table of a `%ROWTYPE`](deploying.md#a-column-added-to-the-table-of-a-rowtype).

What each change does, and how to avoid the errors, is in
[Changing PL/SQL while the application runs](deploying.md).

## A call returns a wrong value after a deploy, with no error

**What to do:** bind the interface by name, `@PlsqlPackage(value = "...", bind = PlsqlBind.BY_NAME)`, and update the
method to the routine's new signature.

Binding by position, the values go to the routine's parameters in its order. If a deploy inserted a parameter with
`DEFAULT` in the middle, or swapped two parameters of the same type, a proxy that describes the routine after the
change, as after a restart, sends the values to other parameters, and the call runs. Validation does not catch it
either, since the method still fits. While the application keeps running, the calls name the parameters they were
written for, so this only shows after a restart. [By position or by name](routines.md#by-position-or-by-name) shows
each case.

## The first call is slow

**What to do:** run [validation](validation.md) at startup, to pay that cost before the first request.

The first call of each method reads the dictionary, with 2 queries for a scalar routine and up to about 6 with
nested composites, each a round trip to the database. Later calls use the cache. See [How Penitent works](concepts.md#what-happens-in-a-call).

## Connections run out

**What to do:** use a connection pool, such as HikariCP, which Spring Boot already configures.

Each call takes a connection from the `DataSource` and gives it back. A `DataSource` that opens a new physical
connection each time, such as a plain `OracleDataSource`, can exhaust the Oracle listener under load, with
`ORA-12516`.

## Cursors run out

<!-- snippet: untested -->
```text
orders(): a cursor of OrderId has a column that is a nested cursor, [ITEMS], CURSOR(...), which no property reads:
the database opens one for each row it sends, and this cursor fetches 100 rows at a time, so about 100 open at once,
past the session's OPEN_CURSORS, the database's limit, ORA-01000, after 0 rows. Leave the column out of the cursor,
aggregate its rows, as with JSON_ARRAYAGG, and read the text as a String or a PlsqlJson, or fetch fewer rows at a
time, as with a lower oracle.jdbc.defaultRowPrefetch
```

The cursor has a column built with `CURSOR(...)`, which the row type leaves out. The database opens that cursor for
every row fetched, read or not, and Penitent closes each one as the row is read; how many are open at once is about
the fetch size, which the message gives, times the cursor columns, plus what the session holds besides. The session
ran out all the same: the fetch size is large against the database's `OPEN_CURSORS`, as a pool's
`defaultRowPrefetch` of 100 against Oracle's default of 50. Measured with 50: one such column reads at 47 rows a
fetch and fails at 48, two read at 20 and fail at 30, at the first fetch. Penitent cannot read `OPEN_CURSORS`
itself: it takes privileges an application's user seldom has, so ask the DBA.

Leave the column out of the query, return the child rows from a cursor of their own, or aggregate them with
`JSON_ARRAYAGG`. When a `List` property reads the column, the message says so, without "which no property reads", and
leaves out the first way: fetch fewer rows at a time, or return the child rows another way. A lower `defaultRowPrefetch` fixes it too, but for every cursor of the connection, each then taking
more round trips; a higher `OPEN_CURSORS`, which is the DBA's, moves the limit.
See [A column that is a cursor](types.md#a-column-that-is-a-cursor) for what such a cursor costs.

## With Spring

- **A duplicate key is not a `DuplicateKeyException`.** An error raised inside the routine, a violated constraint
  included, arrives as `PlsqlRoutineRaisedException`: check `getCode() == 1`. Only infrastructure failures become a
  `DataAccessException`. See [Spring and Spring Boot](spring.md#transactions-and-exceptions).
- **No bean of your interface.** The starter registers the interfaces in the application's packages, from the
  `@SpringBootApplication` class down; `scanBasePackages` does not count. It also backs off when there are several
  `DataSource`s and none is primary. Use `@EnablePlsqlPackages` to name the packages or the `DataSource`.
- **Two beans of the same interface:** an interface created by hand inside the scanned packages is registered a
  second time. Move it out, or let the scan create it.
