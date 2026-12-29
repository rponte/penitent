# Anonymous blocks

Not everything you need from the database is a `package.routine` call. For the rest, `@PlsqlBlock` runs a few lines
of PL/SQL of your own, and Penitent still takes care of the binding and the types. Reach for it when you need:

- **an OBJECT type's member method,** which cannot be called as `package.routine`;
- **a local variable first,** to build a value or to convert one, before the call;
- **a cursor over a query of your own,** opened with `OPEN :result FOR`;
- **a few statements in one round trip,** around or instead of a call;
- **more than one value back,** through [`PlsqlOut`](#outputs-besides-result) parameters.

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
- **The return value comes out through `:result`,** and any other output through a
  [`PlsqlOut`](#outputs-besides-result).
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
- **Scalars need nothing:** a `String`, a `long` or a `LocalDate` is bound as it is. A scalar may declare its Oracle
  type too, to have it checked by it: see [below](#a-scalars-oracle-type).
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

### A scalar's Oracle type

A block has no dictionary, so Penitent knows a scalar only by its Java type: a `String` is bound as text, and the
block decides where it goes, a `VARCHAR2(10)`, a `CLOB` or a `PLS_INTEGER`. Penitent checks nothing a routine's
parameter gets from its type, and an output is registered and read by the Java type, a `String` as a `VARCHAR2`.
A `java.sql.Clob` or a `java.sql.Blob` is the LOB it names: bound, registered and read as a `CLOB` or a `BLOB`, past
32,767 bytes, as if `@PlsqlType` declared it ([#135](https://github.com/rponte/penitent/issues/135)).

A scalar may declare its Oracle type, with `@PlsqlType` on the parameter or `resultType` for `:result`, spelled as
PL/SQL spells it, as in `VARCHAR2(10 CHAR)`, `NVARCHAR2(5)`, `RAW(16)`, `NUMBER(10,2)`, `PLS_INTEGER`,
`BINARY_DOUBLE`, `TIMESTAMP(6) WITH TIME ZONE` or `CLOB` ([#602](https://github.com/rponte/penitent/issues/602)).
Penitent then treats it as a routine's parameter of that type:

- **Checked as it is sent, before the call.** PL/SQL's 32,767 bytes for a `VARCHAR2` or a `RAW`, a fraction refused
  for an integer type, which PL/SQL would round, an exact value for a `BINARY_DOUBLE`, a national text by its own
  count.
- **Its declared length too,** a text's or a `RAW`'s, as an OBJECT's attribute is checked: characters for `CHAR`,
  the database's bytes for `BYTE`, the default, UTF-16 for an `NVARCHAR2`. A number's precision and scale are not
  checked: Oracle rounds the extra decimals of a `NUMBER(p,s)`
  ([#659](https://github.com/rponte/penitent/issues/659)).
- **Registered and read by it.** A `CLOB` `:result` comes back whole, past 32,767 bytes, and an `NVARCHAR2` is read as
  a national text.
- **The Java type is checked against it** by [`validate`](validation.md) and before the first call, as for a routine.
  So is the spelling: a name PL/SQL does not spell, as `VARCHAR2(abc)`, or a part beyond what PL/SQL declares, a
  length from 1 to 32,767, a `NUMBER`'s precision from 1 to 38 and scale from -84 to 127, a `FLOAT`'s from 1 to 126,
  is refused with the forms it takes. SQL's `NUMBER(*,s)` is no PL/SQL type, and a block that declares one does
  not compile. `STRING`, `CHARACTER VARYING`,
  `CHARACTER`, `SIMPLE_FLOAT` and `SIMPLE_DOUBLE`, other names `STANDARD` declares, are read as the types they are.
  So is
  a name that is neither a scalar type nor one the dictionary has, as a misspelled `VARCHAR3(10)`. A `VECTOR` or a
  `BFILE` is refused as a routine's is: Penitent does not carry them.
- **With what else says how a value crosses.** An empty `PlsqlOut` is registered and read by the declared type. A
  `PlsqlJson` declared a `CLOB` or a `VARCHAR2` goes as its text, as to a routine's. `@PlsqlBoolean`'s literals go
  into the declared text. A converter, on the parameter or in the settings, is checked on its database side. A record
  or a collection declared as a scalar type, and a class whose own `@PlsqlType` names a scalar's, are refused: a
  class's `@PlsqlType` names the composite it is.
- **Only on a block.** A routine's parameter takes its type from the dictionary, and a scalar's `@PlsqlType` on it is
  refused, as it was.

<!-- snippet: blocks/scalar-type -->
```java
public interface NoteBlocks {

    // the block holds the note in a VARCHAR2(10): a longer one is refused before the call
    @PlsqlBlock("declare v_note varchar2(10) := :note; begin :result := upper(v_note); end;")
    String shout(@PlsqlType("VARCHAR2(10)") String note);

    // a CLOB :result, registered and read as one, past PL/SQL's 32,767 bytes
    @PlsqlBlock(value = "declare c clob; begin for i in 1 .. :times loop c := c || :note; end loop; :result := c; end;",
            resultType = "CLOB")
    String repeat(String note, int times);
}
```

A note longer than the block holds is refused before the block runs, where PL/SQL would fail with `ORA-06502`:

<!-- snippet: block-scalar-too-long -->
```text
shout(String): :note of the block of NoteBlocks.shout is a VARCHAR2(10 BYTE), and the value has 13 bytes in the database's character set, more than it holds: shorten it in Java, as the block expects, or declare it longer
```

Without a declared type, nothing of this applies, and a scalar goes as before.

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
every machine ([Types](types.md#a-value-of-another-kind-than-its-oracle-type)). A block's bind has none, unless it
[declares one](#a-scalars-oracle-type): Penitent sends and reads it as its Java type, and where the block uses it
decides. When the two kinds differ, Oracle converts,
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

## Outputs besides `:result`

A block can give back more than one value. Each output is a [`PlsqlOut`](routines.md#out-and-in-out-parameters)
parameter, as on a routine, written by the block at its placeholder:

<!-- snippet: blocks/outputs -->
```java
public interface ProfileBlocks {

    // two outputs of one block: each PlsqlOut at its placeholder
    @PlsqlBlock("begin select name, born_on into :name, :bornOn from customers where id = :id; end;")
    void profileOf(long id, PlsqlOut<String> name, PlsqlOut<LocalDate> bornOn);

    // an output with :result
    @PlsqlBlock("begin :total := :amount * 1.1; :result := 'with tax'; end;")
    String withTax(BigDecimal amount, PlsqlOut<BigDecimal> total);
}
```

<!-- snippet: blocks/outputs-call -->
```java
ProfileBlocks blocks = PlsqlPackages.create(ProfileBlocks.class, dataSource);

PlsqlOut<String> name = new PlsqlOut<>();
PlsqlOut<LocalDate> bornOn = new PlsqlOut<>();
blocks.profileOf(1, name, bornOn);

name.get();     // "Ana Lima"
bornOn.get();   // 1990-04-12
```

- **`OUT` or `IN OUT`, by what it holds:** an empty `PlsqlOut` is an output only, and reaches the block as `NULL`.
  One made with `PlsqlOut.of(value)` sends its value too, at the same placeholder, and gets back what the block
  leaves there, as when it hands it to a routine's `IN OUT`: `begin pkg.adjust(:total); end;`.
- **With `:result` or without it:** each output has its own placeholder, and a `void` method may have only
  `PlsqlOut` parameters.
- **Its type is declared as for `:result`:** a scalar by its Java type, `@PlsqlBoolean` and converters included,
  or by the Oracle type `@PlsqlType` declares, which then checks what an `IN OUT` sends
  ([above](#a-scalars-oracle-type)); an OBJECT, a RECORD, a `%ROWTYPE` or a collection by `@PlsqlType` on the
  parameter, or on the class of a composite; an `INDEX BY` too, which is read but never sent.
- **A cursor** is a `PlsqlOut<List<T>>` that the block opens, with `OPEN :name FOR`, or that `@PlsqlType("SYS_REFCURSOR")`
  names, when the block hands it to a routine. It is read and closed during the call, and never sent: one holding a
  value is refused.
- **SQL `NULL` is `null`,** as for a routine: a `NULL` collection is `null` and an empty one an empty list, a
  cursor the block does not open and an `INDEX BY` nothing assigns are empty lists. A RECORD placeholder the block
  never hands to anything is `null` too, since no PL/SQL variable stands behind it, unlike a routine's RECORD, which
  starts with null fields.
- **If the call fails,** every `PlsqlOut` keeps the value it had. The driver cannot read an output after the error,
  so none is read.

### An output takes a single placeholder

Each `:name` in the block is a bind of its own. Used twice, an output would be two variables, one written and one
read, and which of them is the output would be a guess. Binding by name does not help: the driver refuses a name used
twice. So a `PlsqlOut` whose placeholder appears more than once is refused, before the call and by
[`validate`](validation.md):

<!-- snippet: block-output-repeated -->
```text
withTax(PlsqlOut): parameter total is a PlsqlOut, and the block uses :total 2 times; an output takes a single placeholder, since each one is a bind of its own: use :total once, and read the input from another parameter, as in :total := :current + 1
```

The way out is an input and an output: `:total := :amount * 1.1`, with `BigDecimal amount, PlsqlOut<BigDecimal> total`,
as `withTax` above. A `PlsqlOut` cannot be [`@PlsqlTransient`](#a-parameter-the-block-does-not-use) either: it is an
output, which the block always writes.

### An output is written whole

Oracle does not carry back a field, an attribute or an element of a placeholder. Written, it comes back `null`, without
a word for a RECORD's field, or fails, with `ORA-06530` for an OBJECT's attribute and `ORA-06531` for an element; read,
it fails with `ORA-17021`. So does plain JDBC, on 26ai and 19c, with drivers 23 and 19. Oracle's PL/SQL reference
names a placeholder, `:host_variable`, as the target of an assignment whole, and a field or an element only of a
variable. So a block that reaches into an output, a `PlsqlOut` or `:result`, as in `:address.city` or `:names(1)`, is
refused, before the call and by [`validate`](validation.md):

<!-- snippet: block-output-reached-into -->
```text
moveTo(PlsqlOut): parameter address is a PlsqlOut, and the block reaches into it with :address.city, which Oracle does not carry back: a field or an element of a placeholder, written, comes back null or fails with ORA-06530 or ORA-06531, and read, fails with ORA-17021. Assign it whole, as in :address := type(...), or hand :address to a routine that fills it, as in pkg.fill(:address)
```

The block is read as Oracle reads it: a comment or a blank between the parts, as in `:address . city`, a quoted field
and a field of a field count, and a comment or a literal does not. The ways out:

- **Assign it whole,** built in the block, or in a variable of the block first:
  `declare a postal_address_t := :current; begin a.city := 'Recife'; :address := a; end;`, with the input in a
  parameter of its own.
- **Hand it to a routine** that fills it, `OUT` or `IN OUT`: `begin pkg.move(:address); end;`.

What Oracle does carry back is not refused: a method called as a statement of its own, a collection's, as in
`:names.extend(2);` or `:names.delete(1);`, or an OBJECT's member procedure that changes it, a field's
too; and a field of an element, as in `:addresses(1).city := 'Recife'`. An input's fields are read as always, as in
`:result := :address.city`.

### An input is read, never written

An input, a parameter that is not a `PlsqlOut`, is bound `IN` only, and each `:name` is a bind of its own. What the
block writes into one reaches neither the caller nor a later `:name`, which reads the value sent, without a word:
`:price := :price * 1.1; :result := :price` returns the price sent. So does plain JDBC, on 26ai and 19c, with drivers
23 and 19. So a block that writes into an input is refused, before the call and by [`validate`](validation.md):

<!-- snippet: block-input-written -->
```text
withTax(BigDecimal): parameter price is an input, and the block writes into it with :price :=, which goes nowhere: an input is bound IN only, and each :price is a bind of its own, so neither the caller nor a later :price sees what the block wrote. Declare it a PlsqlOut if the value should come back, or write into a variable of the block, as in declare v number := :price; begin v := v + 1; ... end;
```

What is refused is a write for certain: an assignment, whole or to a field or an element, as in `:price :=` or
`:order.total :=`; an `INTO` target, of a `SELECT`, a `FETCH`, a `RETURNING` or an `EXECUTE IMMEDIATE`, `BULK
COLLECT` too; and an `OUT` bind of `EXECUTE IMMEDIATE`, as in `using out :price`. The block is read as Oracle reads
it, past comments, blanks and literals, the dynamic statement's own placeholders included.

An input handed to a routine is not refused, an `IN OUT` argument too, nor one handed to a method called as a
statement of its own, as in `:order.save;`, nor `using in out :price`: each may only feed what it is handed to, and
which it does would take the routine's signature. What such a routine writes into the input is lost all the same:
hand it a `PlsqlOut` if the value should come back.

## A routine that takes a cursor

Penitent reads a cursor whole during the call, into a `List<T>`, and never sends one. A routine that takes a cursor,
`IN` or `IN OUT`, weak or strong, is refused before the call and by [`validate`](validation.md), whatever the Java
type:

<!-- snippet: routine-cursor-in -->
```text
totalOf(List): P_ORDERS of SHOP.ORDER_TOTALS_PKG.TOTAL_OF is an IN cursor, which Penitent reads but never sends: open it in a @PlsqlBlock and hand it to the routine, as in declare c sys_refcursor; begin open c for select ...; :result := pkg.routine(c); end;, or send the rows as a TABLE OF collection and open the cursor over table(:rows) in the block
```

A block opens the cursor, over a query of its own or over rows sent from Java as a collection, and hands it to the
routine:

<!-- snippet: blocks/cursor-in -->
```java
public interface OrderTotals {

    // the routine takes a cursor: the block opens it over a query and hands it over
    @PlsqlBlock("declare c sys_refcursor; begin open c for select id, total from orders"
            + " where customer_id = :customerId; :result := order_totals_pkg.total_of(c); end;")
    BigDecimal totalOfCustomer(long customerId);

    // or over rows sent from Java, as a TABLE OF collection
    @PlsqlBlock("declare c sys_refcursor; begin open c for select id, total from table(:lines);"
            + " :result := order_totals_pkg.total_of(c); end;")
    BigDecimal totalOfLines(@PlsqlType("ORDER_LINE_LIST_T") List<OrderLine> lines);
}
```

- **The collection** is a `TABLE OF` an OBJECT, or a package's `TABLE OF` a RECORD or a `%ROWTYPE`, declared with
  `@PlsqlType`. Its values travel as typed binds, so dates and decimals arrive the same on every machine.
- **A strong cursor** (`REF CURSOR RETURN orders%ROWTYPE`) is declared with that type in the block, and opened over
  columns that match it.
- **An `IN OUT` cursor** is read back through `:result`, with `resultType = "SYS_REFCURSOR"`, or a
  [`PlsqlOut`](#outputs-besides-result): `pkg.routine(c); :result := c;`.
- **A `CURSOR(...)` expression is SQL only.** `begin select pkg.routine(cursor(select ...)) into :result from dual; end;`
  works, while `:result := pkg.routine(cursor(select ...))` does not compile, with `PLS-00405`.

A block's own parameter named `@PlsqlType("SYS_REFCURSOR")` is refused the same way: the block opens the cursor
itself. Sending rows by value to a routine's cursor, without a block, is
[#364](https://github.com/rponte/penitent/issues/364).

## Validation

[`PlsqlPackages.validate`](validation.md) checks a block's placeholders against the method: each `:name` needs a
Java parameter with that name, and each parameter a `:name`, unless it is
[`@PlsqlTransient`](#a-parameter-the-block-does-not-use), and a [`PlsqlOut`](#outputs-besides-result) a single one.
It also refuses what the first call would refuse before running: a composite or a
collection without its Oracle type, a `Map` without a converter, and an Oracle type, in `resultType` or in
`@PlsqlType`, that does not exist or does not fit the Java type, as a collection read into a record, a composite sent
from a `String` or a class that does not cover the type's attributes. The PL/SQL itself is only compiled by Oracle
when the block runs.

## See also

- [Types](types.md): the Java types that go with each Oracle type, in blocks as in routines.
- [Calling routines](routines.md): when what you need is a `package.routine` call.
