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
- **Scalars need nothing:** a `String`, a `long` or a `LocalDate` is bound as it is.
- **A collection `:result`** becomes a `List<T>`, and a `NULL` one an empty list, as for a routine.
- **A cursor `:result`** is read into a `List<T>` as for a routine. When the block assigns a cursor variable to
  `:result` instead of opening it, declare `resultType = "SYS_REFCURSOR"`. An `OPEN :result FOR` inside a comment or
  a string literal does not count.

Forget the type, and the method fails before the call, with a message that says what to add, instead of the
driver's `ORA-17004`:

<!-- snippet: block-without-type -->
```text
countTags(List): parameter tags is a List; in a block, declare its Oracle type with @PlsqlType, as in @PlsqlType("NAME_LIST_T")
```

The same goes for a `List`, array, `record` or JavaBean parameter without `@PlsqlType`, and for a `List` `:result`
without `resultType` and without `OPEN :result FOR`.

### Binds have no type of their own

A scalar bind of a block has no Oracle type in the dictionary, so Penitent cannot convert it for its target, as it
does for a routine's parameter ([Types](types.md#a-value-of-another-kind-than-its-oracle-type)): it sends it as its
Java type, and where the block uses it decides. A `String` used as a number, or a number written into text, is then
converted by Oracle, by the session's NLS settings, which come from the JVM's locale. The block's SQL is yours, so
convert there, with the format stated: `to_number(:amount, '999999.99', 'NLS_NUMERIC_CHARACTERS=''.,''')`,
`to_char(:day, 'DD/MM/YYYY')`. Or bind the type the block expects, a `BigDecimal` or a `LocalDate`. A composite with
`@PlsqlType` follows the rules of its attributes, as everywhere.

## Validation

[`PlsqlPackages.validate`](validation.md) checks a block's placeholders against the method: each `:name` needs a
Java parameter with that name. The PL/SQL itself is only compiled by Oracle when the block runs.

## See also

- [Types](types.md): the Java types that go with each Oracle type, in blocks as in routines.
- [Calling routines](routines.md): when what you need is a `package.routine` call.
