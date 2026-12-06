# Anonymous blocks

Not everything you need from the database is a `package.routine` call. For the rest, `@PlsqlBlock` runs a few lines
of PL/SQL of your own, and Penitent still takes care of the binding and the types. Reach for it when you need:

- **an OBJECT type's member method,** which cannot be called as `package.routine`;
- **a local variable first,** to build a value or to convert one, before the call;
- **a cursor over a query of your own,** opened with `OPEN :result FOR`;
- **a few statements in one round trip,** around or instead of a call.

For a plain routine call, [Calling routines](routines.md) is simpler: no PL/SQL to write.

## A first block

The `postal_address_t` type from [Types](types.md#composite-types) has a member method:

<!-- snippet: fixture -->
```sql
CREATE TYPE postal_address_t AS OBJECT (
    street   VARCHAR2(100),
    city     VARCHAR2(60),
    zip_code VARCHAR2(9),

    MEMBER FUNCTION formatted RETURN VARCHAR2
);
```

A member method cannot be called as `package.routine`, so the block calls it:

<!-- snippet: blocks/first -->
```java
public interface AddressBlocks {

    @PlsqlBlock("declare l postal_address_t := :address; begin :result := l.formatted(); end;")
    String format(@PlsqlType("POSTAL_ADDRESS_T") Address address);
}
```

<!-- snippet: blocks/first-call -->
```java
AddressBlocks blocks = PlsqlPackages.create(AddressBlocks.class, dataSource);

blocks.format(new Address("Rua das Flores 10", "Fortaleza", "60000000"));   // "Rua das Flores 10, Fortaleza 60000000"
```

- **Parameters go in by name,** as `:name`, matching the Java parameter's name.
- **The return value comes out through `:result`.**
- **No annotation on the interface:** an interface made only of `@PlsqlBlock` methods needs neither `@PlsqlPackage`
  nor `@PlsqlSchema`.

<div class="admonition tip" markdown>
<p class="admonition-title">Compile with -parameters</p>

A `:name` matches the Java parameter's name, which is in the class file only when compiling with `-parameters`. The
Spring Boot parent already turns it on.

</div>

### A parameter the block does not use

Every parameter of the method must reach the block, through its `:name`. One that no placeholder uses would be left
out of the call without a word, its value dropped: a placeholder forgotten, misplaced in a comment or a string
literal, which are not placeholders, or one the block stopped using. So the method is refused, before the call and
by [`validate`](validation.md), naming the parameter and the placeholders the block has:

<!-- snippet: block-unused-parameter -->
```text
nameOf(long, Locale): parameter locale matches no placeholder of the block, which has [:id]; use it, as :locale, remove it, or mark it @PlsqlTransient if the block is meant to leave it out
```

A parameter the block is meant to leave out, as one added to the method before the block uses it, or one the block
stopped using while callers still pass it, says so with `@PlsqlTransient`:

<!-- snippet: blocks/transient -->
```java
public interface CustomerBlocks {

    // the block does not use locale yet: @PlsqlTransient leaves it out, and nothing checks it
    @PlsqlBlock("begin select name into :result from customers where id = :id; end;")
    String nameOf(long id, @PlsqlTransient Locale locale);
}
```

Its value reaches nothing, and nothing checks its type, so it needs neither a name in the class file nor a type
Penitent carries. Once the block uses it, remove the mark: a `@PlsqlTransient` parameter that the block uses is
refused, and so is one together with `@PlsqlParam`, `@PlsqlType` or `@PlsqlConvert`, which would say something of
a value that goes nowhere. A routine's call passes every parameter of the method, so on a routine's method
`@PlsqlTransient` is refused too.

## Declare what the dictionary would say

For a routine, the dictionary says which Oracle type each parameter has. A block has no signature in the dictionary,
so for composites and collections, the annotations say it instead:

<!-- snippet: blocks/types -->
```java
public interface AddressBlocks {

    // a collection parameter declares its Oracle type
    @PlsqlBlock("declare l tag_list_t := :tags; begin :result := l.count; end;")
    int countTags(@PlsqlType("TAG_LIST_T") List<String> tags);

    // a collection :result declares its type in resultType
    @PlsqlBlock(value = "begin :result := customers_pkg.tags_of(:customerId); end;", resultType = "TAG_LIST_T")
    List<String> tagsOf(long customerId);

    // a cursor opened with OPEN :result FOR needs nothing else
    @PlsqlBlock("begin open :result for select id, total, status from orders where customer_id = :customerId order by id; end;")
    List<OrderRow> ordersOf(long customerId);
}
```

- **`@PlsqlType`** goes on the parameter, or on the class of a composite. It names an OBJECT, a RECORD
  (`PACKAGE.RECORD`), a `TABLE%ROWTYPE` or a collection, and the dictionary says which of them it is. The name is
  resolved as PL/SQL resolves it: in the session's schema, then through a private synonym and a public one, or in the
  schema it names, as `OTHER.TYPE_T`, `OTHER.PKG.RECORD_T` or `OTHER.TABLE%ROWTYPE`. In `A.B`, a package `A` of the
  session's schema comes before a schema `A`, as in PL/SQL. A `null` goes as a `NULL` of that type.
- **`@PlsqlParam` or `@PlsqlType`:** the first says which `:name` a parameter is, the second which Oracle type its
  value has. [Routines](routines.md#plsqlparam-or-plsqltype) has when to use each.
- **Scalars need nothing:** a `String`, a `long` or a `LocalDate` is bound as it is.
- **A composite `:result`** takes its type from `resultType` or, without it, from `@PlsqlType` on its class, as a
  parameter does: see [below](#a-composite-result-typed-by-its-class).
- **A collection `:result`** becomes a `List<T>`, and a `NULL` one `null`, as for a routine, or an empty
  `Optional` with `Optional<List<T>>`: see [NULL and an empty collection](types.md#null-and-an-empty-collection).
- **A cursor `:result`** is read into a `List<T>` as for a routine. When the block assigns a cursor variable to
  `:result` instead of opening it, declare `resultType = "SYS_REFCURSOR"`. An `OPEN :result FOR` inside a comment or
  a string literal does not count.

Forget the type, and the method fails before the call, with a message that says what to add, instead of the
driver's `ORA-17004`:

<!-- snippet: block-without-type -->
```text
countTags(List): parameter tags is a List; in a block, declare its Oracle type with @PlsqlType, as in @PlsqlType("NAME_LIST_T")
```

The same goes for a `List`, array, `record` or JavaBean parameter without `@PlsqlType`, for a `List` `:result`
without `resultType` and without `OPEN :result FOR`, and for a `record` or JavaBean `:result` with neither
`resultType` nor `@PlsqlType` on its class.

### A composite `:result` typed by its class

A class with `@PlsqlType` says its Oracle type wherever it goes, so a block that returns it needs no `resultType`:

<!-- snippet: blocks/result-class -->
```java
@PlsqlType("POSTAL_ADDRESS_T")
public record PostalAddress(String street, String city, String zipCode) {
}

public interface AddressBlocks {

    // no resultType: the class's @PlsqlType names the type of :result
    @PlsqlBlock("begin :result := postal_address_t(:street, :city, :zipCode); end;")
    PostalAddress addressOf(String street, String city, String zipCode);
}
```

With both `resultType` and `@PlsqlType` on the class, they must name the same type. With neither, the method is
refused before the call, and by [`validate`](validation.md), instead of reaching the database to fail with
`PLS-00382`:

<!-- snippet: block-result-without-type -->
```text
addressOf(String, String, String): :result is Address, a composite; in a block, declare its Oracle type with resultType, as in resultType = "ADDRESS_T", or with @PlsqlType on Address
```

### A `Map` needs a converter

A `Map`, as a parameter or as `:result`, is refused unless a [converter](converters.md) of the application's says
what it is. It could be JSON text, Oracle's `JSON` type or something else, and a block has no dictionary to say which:

<!-- snippet: block-map -->
```text
skuOf(Map): parameter document is a Map, which says nothing of the Oracle type it is, and a block has no dictionary to say it: declare a String, with the JSON text, and convert it in the block, as in json_object_t(:document), or declare a converter, with @PlsqlConvert
```

For a JSON document, declare a `String` with its text, which the block converts itself: `json_object_t(:document)`
going in, `:result := o.to_clob` coming back. From Oracle 21c on, a [`PlsqlJson`](#json-in-a-block) is another way.

### JSON in a block

A [`PlsqlJson`](types.md#as-a-plsqljson) says, by its type, that the bind is a JSON document. In a block it is always
Oracle's `JSON` type, as a `boolean` is a `BOOLEAN`, both as a parameter and as `:result`, `null` included:

<!-- snippet: blocks/plsql-json -->
```java
public interface OrderBlocks {
    @PlsqlBlock("begin :result := json_value(:doc, '$.sku'); end;")
    String skuOf(PlsqlJson doc);

    @PlsqlBlock("begin :result := json_object('sku' value :sku returning json); end;")
    PlsqlJson orderOf(String sku);
}
```

The block uses it as a `JSON` value. PL/SQL converts neither text into `JSON` nor `JSON` into text on its own, so a
block that parses it with `json_object_t.parse`, or assigns `o.to_clob` to a `PlsqlJson` `:result`, does not compile,
with `PLS-00306` or `PLS-00382`, and nothing runs.

The `JSON` type crosses from Oracle 21c on, with driver 21 or later. On 19c, or with driver 19, a `PlsqlJson` in a
block is refused before the call, and the block never runs. There, declare a `String` with the JSON text, and convert
it in the block. Penitent does not bind it as text instead: that would guess what the block expects, and Penitent
never rewrites a block. In a routine, the dictionary says the type, and a `PlsqlJson` works on 19c and with driver 19.

### Binds have no type of their own

A routine's parameter has its Oracle type in the dictionary, so Penitent converts a value for it in Java, the same on
every machine ([Types](types.md#a-value-of-another-kind-than-its-oracle-type)). A block's bind has none: Penitent
sends and reads it as its Java type, and where the block uses it decides. When the two kinds differ, Oracle converts,
by the session's NLS settings, which the driver takes from the JVM's locale. The same block then answers differently
on another machine:

<!-- snippet: blocks/text -->
```java
public interface CustomerBlocks {

    // a String: Oracle writes the DATE into it by the session
    @PlsqlBlock("begin select born_on into :result from customers where id = :id; end;")
    String bornOnAsText(long id);

    // the type it is
    @PlsqlBlock("begin select born_on into :result from customers where id = :id; end;")
    LocalDate bornOn(long id);

    // a text in a format of your own, stated in the block
    @PlsqlBlock("begin select to_char(born_on, 'YYYY-MM-DD') into :result from customers where id = :id; end;")
    String bornOnIso(long id);
}
```

<!-- snippet: blocks/text-call -->
```java
CustomerBlocks blocks = PlsqlPackages.create(CustomerBlocks.class, dataSource);

blocks.bornOnAsText(1);   // "12-APR-90" on a JVM in the United States, "12/04/90" on one in Brazil
blocks.bornOn(1);         // 1990-04-12, on every machine
blocks.bornOnIso(1);      // "1990-04-12", on every machine
```

A `String` `:result` gets the text Oracle writes, the same as plain JDBC on that session. Measured on a session in the
United States and one in Brazil:

| The value | United States | Brazil |
|---|---|---|
| A `DATE`, 2026-11-28 13:45:07 | `28-NOV-26`: the time and the century lost | `28/11/26` |
| A `TIMESTAMP` | `28-NOV-26 01.45.07.000000000 PM` | `28/11/26 13:45:07,000000000` |
| A `NUMBER`, -0.25 | `-.25` | `-,25` |
| A `BINARY_DOUBLE` NaN, infinity | `Nan`, `Inf` | `Nan`, `Inf` |
| An `INTERVAL DAY TO SECOND` | `+000000001 02:03:04.500000000` | the same |
| A `VARCHAR2`, `28/11/2026`, into a `LocalDate` | an error, `ORA-01843`, as the month 28 | `2026-11-28` |

The way out is the same in both directions:

- **Declare the type it is,** a `LocalDate`, a `LocalDateTime`, a `BigDecimal`, for a `:result` as for a parameter:
  Penitent then reads it as it reads a routine's, the same on every machine.
- **Or state the format in the block,** whose SQL is yours: `to_char(born_on, 'YYYY-MM-DD')` to write a text,
  `to_number(:amount, '999999.99', 'NLS_NUMERIC_CHARACTERS=''.,''')` or `to_date(:day, 'YYYY-MM-DD')` to read one.

A composite with `@PlsqlType` follows the rules of its attributes, as everywhere: they have their types in the
dictionary.

## Validation

[`PlsqlPackages.validate`](validation.md) checks a block's placeholders against the method: each `:name` needs a
Java parameter with that name, and each parameter a `:name`, unless it is
[`@PlsqlTransient`](#a-parameter-the-block-does-not-use). It also refuses what the first call would refuse before running: a composite or a
collection without its Oracle type, a `Map` without a converter, and an Oracle type, in `resultType` or in
`@PlsqlType`, that does not exist or does not fit the Java type, as a collection read into a record, a composite sent
from a `String` or a class that does not cover the type's attributes. The PL/SQL itself is only compiled by Oracle
when the block runs.

## See also

- [Types](types.md): the Java types that go with each Oracle type, in blocks as in routines.
- [Calling routines](routines.md): when what you need is a `package.routine` call.
