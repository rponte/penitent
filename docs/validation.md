# Validation

Find every mismatch between your interfaces and the database at once, in a test or at startup, instead of one call
at a time. Penitent checks each method on its first call anyway, but that is late: a typo in a method that runs once
a month only fails once a month. `PlsqlPackages.validate` checks every method of an interface at once, without calling
any routine:

<!-- snippet: validation/validate -->
```java
Orders orders = PlsqlPackages.create(Orders.class, dataSource);
PlsqlPackages.validate(orders);
```

If something does not match, a single `PlsqlMappingException` lists every method that is wrong, one per line, so
you do not fix one only to find the next:

<!-- snippet: validate-message -->
```text
2 methods of com.example.shop.Orders do not match the database:
  - cancelOrder(long): the method declares a return value, but SHOP.ORDERS_PKG.CANCEL_ORDER is a procedure and returns nothing; use void
  - placeOrder(long, BigDecimal, Long): P_ORDER_ID of SHOP.ORDERS_PKG.PLACE_ORDER is OUT; declare PlsqlOut<T> in this position, not Long
```

## Where to call it

- **In a test,** against a database with the real packages. When someone changes a package, the test fails in the
  build instead of a call failing in production:

  <!-- snippet: validation/test -->
  ```java
  @Test
  void interfaces_match_the_database() {
      PlsqlPackages.validate(PlsqlPackages.create(Orders.class, dataSource, settings));
      PlsqlPackages.validate(PlsqlPackages.create(Customers.class, dataSource, settings));
  }
  ```

- **At startup,** so that an application deployed against the wrong schema does not start. With Spring Boot:

  <!-- snippet: untested -->
  ```yaml
  penitent:
    validation:
      enabled: true
  ```

  With `@EnablePlsqlPackages`, `validateOnStartup = true`. See [Spring and Spring Boot](spring.md).

## What it checks

- **What a call checks before running:** the routine exists, procedure or function, the number of parameters, their
  types and directions, and the composite types the method declares, **all the way down**: each nested type and each
  collection's element, whether a value goes through it or not, and whether what is sent may be written.
- **The annotations on a parameter:** a `@PlsqlParam` bound by position must name the parameter at its position, and a
  `@PlsqlType` must name its argument's type. On an overload, the version is chosen as on a call, and a method
  that more than one version fits is refused. See [`@PlsqlParam` or `@PlsqlType`](routines.md#plsqlparam-or-plsqltype).
- **A pair of kinds with no single conversion,** whatever the value, both ways: a type Penitent does not carry,
  without a [converter](converters.md); a date sent to a text, a text sent to a date, a text read into a date, as
  [a value of another kind than its Oracle type](types.md#a-value-of-another-kind-than-its-oracle-type) lists.
- **For an anonymous block,** which has no signature in the dictionary: its placeholders, against the method's
  parameters, both ways, a parameter no placeholder uses refused unless it is
  [`@PlsqlTransient`](anonymous-blocks.md#a-parameter-the-block-does-not-use), a
  [`PlsqlOut`](anonymous-blocks.md#an-output-takes-a-single-placeholder) whose placeholder appears more than once, a
  block that reaches into an output with a field or an element, as in `:address.city`, which
  [Oracle does not carry back](anonymous-blocks.md#an-output-is-written-whole), a block that writes into an input,
  as in `:price := ...` or `select ... into :price`, which
  [goes nowhere](anonymous-blocks.md#an-input-is-read-never-written), and
  what the block's types need
  declared, a composite or a collection without its Oracle type and a `Map` without a converter ([Anonymous blocks](anonymous-blocks.md#declare-what-the-dictionary-would-say)). The
  types its `resultType` and `@PlsqlType` name, on a parameter or on a class, must exist and fit the Java type, a
  collection a `List` of what it holds and a composite a record or a JavaBean, all the way down.

A method's first call checks exactly the same, so validation and the first call always agree: validation only does it
sooner, for every method at once. Beyond that:

- **What depends on a value stays for the call:** a cursor's columns, which only exist when the query runs, and are
  checked as it opens, a text column read into a date included; a value refused by what it is, as `"1,5"` for a number
  or a `Duration` beyond its interval's precision; and a composite sent as a subclass of the declared type.
- **A database failure is not a mapping error:** it stops the validation, and arrives translated as on a call.

<div class="admonition warning" markdown>
<p class="admonition-title">What validation cannot see</p>

A method that still fits the routine passes, even if the routine changed in a way that matters: binding by position,
two parameters of the same type that swapped places, or a parameter with `DEFAULT` inserted in the middle. The call
then runs with values in other parameters, with no error. [By position or by name](routines.md#by-position-or-by-name)
shows each case, and how binding by name avoids them.

</div>

## What it costs

It uses one connection, and leaves what it read cached, so the first calls afterwards do not read the dictionary
again. An interface costs a few queries to the dictionary, whatever its number of methods, and a few more for each
composite type: 4 queries for an interface of 38 methods, 3 of them for the routines. A call pays this once, on its
first run, and validation pays it for every method at once. The count is covered by a test, and reducing it further is on the
[roadmap](roadmap.md#metadata-cache).

With hundreds of interfaces, the time grows in proportion to their number. Against a dictionary of an ERP's size,
2,000 packages and about 575,000 arguments, validating 500 interfaces of 20 to 30 methods each, one after another as
at startup, took 3 to 4.5 seconds on Oracle Database 19c, 21c and 23ai, 6 to 9 ms an interface; on 23ai, about 9
seconds the first time, before Oracle cached what it reads of its dictionary. If that is too long for your startup,
validate [in a test](#where-to-call-it) instead: it finds the same mismatches, before the application is deployed.
