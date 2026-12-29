# Errors

A `RAISE_APPLICATION_ERROR` in your package becomes a Java exception you can catch, with the routine's code and its
text. No `SQLException` to unwrap, no `ORA-` string to parse.

## Errors raised by the routine

`cancel_order`, from [Getting started](getting-started.md), raises an error for an order that is not open:

<!-- snippet: fixture -->
```sql
RAISE_APPLICATION_ERROR(-20001, 'order ' || p_order_id || ' is not open');
```

<!-- snippet: errors/catch -->
```java
try {
    orders.cancelOrder(orderId);
} catch (PlsqlRoutineRaisedException e) {
    e.getCode();      // 20001
    e.getReason();    // "order 7 is not open"
    e.getMessage();   // "ORA-20001: order 7 is not open\nORA-06512: at \"SHOP.ORDERS_PKG\", line 18\n..."
}
```

- **`getCode()`** is the `ORA-` number **without the sign**: the routine's `-20001` is `20001` here.
- **`getReason()`** is only the error text, ready to show or to log.
- **`getMessage()`** is Oracle's whole message, with the `ORA-` prefix and the PL/SQL stack, which is what you want
  in a log.

Errors that Oracle raises inside the routine count too, since they come from the routine's logic:

<!-- snippet: errors/no-data-found -->
```java
orders.orderStatus(-1);          // SELECT ... INTO finds no row: getCode() is 1403, NO_DATA_FOUND
```

<!-- snippet: errors/primary-key -->
```java
customers.register(1, "Ana");    // the INSERT breaks the primary key: getCode() is 1
```

That includes an error in the query of a cursor the routine returns, which only shows up when the cursor is read.

## Your own exceptions

To turn an error into an exception of your domain, give Penitent a `PlsqlExceptionTranslator`. It receives a
`PlsqlFailure`, with the statement, the `SQLException` and the point of the call where it failed, and returns the
exception to throw. Delegate everything else to the default:

<!-- snippet: errors/translator -->
```java
PlsqlExceptionTranslator translator = failure -> failure.cause().getErrorCode() == 20001
        ? new OrderNotOpenException(failure.cause())
        : new DefaultPlsqlExceptionTranslator().translate(failure);

Orders orders = PlsqlPackages.create(Orders.class, dataSource,
        PlsqlSettings.defaults().withExceptionTranslator(translator));
```

Now a second `cancelOrder` throws `OrderNotOpenException`, and every other failure arrives as before. To use the
translator in every interface, see [Settings](settings.md).

## Three exceptions, by whose fault it is

Every failure of a call answers one question first: did the routine reject the request, did the database or the
network fail, or does the interface not match the package? The three exceptions, all unchecked, in
`io.github.rponte.penitent.exception`:

| Exception | When | What to do |
|---|---|---|
| `PlsqlRoutineRaisedException` | The routine failed while running: a `RAISE_APPLICATION_ERROR`, a `NO_DATA_FOUND`, a violated constraint | Handle it, by its code |
| `PlsqlExecutionException` | Any other database failure: connecting, a package that does not compile, a deadlock | Usually let it propagate |
| `PlsqlMappingException` | The interface does not match the database, or a value does not convert | Fix the code. The message says what was looked up and what exists |

`PlsqlRoutineRaisedException` extends `PlsqlExecutionException`, so catching the base class catches both. In every
case, the original `SQLException` is the cause.

<div class="admonition note" markdown>
<p class="admonition-title">With Spring</p>

With [`penitent-spring`](spring.md), every database failure except a routine error arrives as a Spring
`DataAccessException` instead of a `PlsqlExecutionException`.

</div>

## Other database failures

What happens before the routine runs, and the errors that say nothing about its logic, arrive as
`PlsqlExecutionException`, which also has `getCode()`:

- connecting, reading the dictionary or preparing the call;
- a call that does not compile (`ORA-06550`) or a package that is invalid (`ORA-04063`);
- concurrency: `ORA-00054` (resource busy), `ORA-00060` (deadlock) and `ORA-08177` (serialization);
- connection, driver and system errors;
- **any error the driver raises itself, in the client,** whatever its code, such as driver 23's `ORA-18722`, and a
  failure of the driver itself, after which Penitent discards the connection. Only an error the database sent can
  be the routine's: the driver keeps Oracle's own report of it, an `oracle.jdbc.OracleDatabaseException`, as the
  cause of the `SQLException`, and Penitent looks for it.

The full list of codes is in `PlsqlFailure`. A code outside the list, even one Penitent does not know, is treated as
the routine's error, as long as the database sent it.

### When the driver fails itself

JDBC lets a driver report a failure only as a `SQLException`, but the Oracle driver sometimes throws a runtime
exception or an `AssertionError` of its own, such as an `ArrayIndexOutOfBoundsException`. Penitent catches it wherever
the driver throws it, keeps it as the cause, and decides by where the driver failed:

| The driver failed | What arrives | The connection |
|---|---|---|
| binding a value: a setter of the statement, registering an `OUT`, building an object type or a collection to send | `PlsqlMappingException`, naming the parameter: the driver converts the value in the client, before anything is sent | kept |
| anywhere else: running the call, reading the return value, an `OUT`, a cursor's rows, an object type's attributes or a collection's elements, writing a LOB, preparing or closing the statement, reading the dictionary | `PlsqlExecutionException`, naming the call, as in "SHOP.ORDERS.ITEMS: the Oracle driver failed itself in ResultSet.next (ArrayIndexOutOfBoundsException: ...)": the driver's failure, never the routine's | discarded, so that the pool replaces it: the driver may have failed in the middle of the protocol |

**Is it safe to call again?** It depends on whether the routine ran:

- **binding a value, or preparing the call:** the routine did not run, and calling again is safe, once the value is
  fixed;
- **running the call, or reading its results:** the routine may have run. Inside a transaction, the discarded
  connection rolls back what it did, so calling again in a new transaction is safe. With auto-commit, what it did is
  already committed, and calling again may do it twice.

A failure of your own code, such as a converter's, is not the driver's: it arrives as a `PlsqlMappingException`
naming the parameter, and the connection is kept. A failure while the [call log](logging.md) reads a value is
ignored, as the log never fails a call.

## Good to know: constraints on a routine's parameters

A routine can declare a constraint on a parameter, such as `POSITIVE` or `NOT NULL`. A value that breaks it is the
routine's error, a `PlsqlRoutineRaisedException`, as if the routine checked it on its first line:

| The routine declares | The value | What arrives |
|---|---|---|
| `p_qty POSITIVE` (or `NATURAL`, or a subtype with a `RANGE`) | `-1` | `PlsqlRoutineRaisedException`, code `6502` |
| `p_id SIMPLE_INTEGER` (or `POSITIVEN`, or any `NOT NULL` subtype) | `null` | `PlsqlRoutineRaisedException`, code `6502` |
| `p_count PLS_INTEGER` | `3_000_000_000L` | `PlsqlRoutineRaisedException`, code `1426`, numeric overflow |

Oracle checks them when it assigns the value, before the routine's first line: the stack shows only `at line 1`. They
are checked the same way whether the call comes from Java or from PL/SQL, and for an `IN OUT` as for an `IN`
([#484](https://github.com/rponte/penitent/issues/484)).

Oracle's own message, `value or conversion error`, reads as the routine's. Penitent keeps it, and adds that it came from
the call, before the routine ran, and which arguments were `null`, or that none was, for a value out of the subtype's
range ([#438](https://github.com/rponte/penitent/issues/438)). For a `null` into a `SIMPLE_INTEGER`:

<!-- snippet: ora-06502-at-the-call -->
```text
ORA-06502 came from the call, before SHOP.STOCK_PKG.RESERVE ran: P_QUANTITY was null. A parameter of a NOT NULL subtype, as NATURALN, POSITIVEN, SIMPLE_INTEGER or a SUBTYPE ... NOT NULL of the application's, refuses a null this way, an OUT one too, and the dictionary does not tell such a subtype from its base type, so the call could not be refused before it: send a value, or declare the parameter without NOT NULL.
```

A RECORD with a field of such a subtype, `NATURAL`, `POSITIVE`, `SIGNTYPE` or another with a `RANGE`, is another
matter: the database does not describe it to the driver, so Penitent refuses it before the call, with a
`PlsqlMappingException` that names its integer fields, one of which has the `RANGE`, and the ways out, a field
declared `PLS_INTEGER` or a `@PlsqlBlock` that builds the record from scalars, where PL/SQL checks each range
([#478](https://github.com/rponte/penitent/issues/478)).

<div class="admonition warning" markdown>
<p class="admonition-title">A size or a precision is not checked on a parameter</p>

A parameter declared as `t.code%TYPE`, of a `VARCHAR2(3)` column, or as a `VARCHAR2(3)` or `NUMBER(3)` subtype, takes
a value of any size, as Oracle's "Formal Parameters of Constrained Subtypes" says: a parameter inherits a `NOT NULL`
and a range, but not a size nor a precision. Such a value fails only where the routine stores or copies it:
`ORA-12899` for the column, `ORA-06502` for a local variable, both the routine's errors. The same holds for a return
value: a `NUMBER(3)` subtype is checked, a `VARCHAR2(3)` one is not. Above the 32,767 bytes PL/SQL holds, Penitent
refuses a text or bytes value itself, before the call: see [Limits of Oracle's types](types.md#limits-of-oracles-types).

</div>

## See also

- [Validation](validation.md): find every `PlsqlMappingException` up front, instead of one call at a time.
- [Spring and Spring Boot](spring.md): how failures map to `DataAccessException`.
- [Troubleshooting](troubleshooting.md): what an error message means, and what to do about it.
