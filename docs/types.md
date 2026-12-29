# Types

You never write an Oracle type name in Java. The dictionary already says which type each parameter, attribute and
return value has, so your method only declares the Java type, and Penitent checks that the two fit before the call.
This page shows which Java types go with each Oracle type, from a `NUMBER` to a cursor of records.

The examples use the orders package from [Getting started](getting-started.md) and a customers package, shown in each
section. The [compatibility table](compatibility.md) lists every pair of types that is tested.

## Scalars

| Oracle type | Java types |
|---|---|
| `NUMBER`, `BINARY_INTEGER`, `PLS_INTEGER` | `BigDecimal`, `BigInteger`, `Integer`, `Long`, `Short`, `Byte`, `Double`, `Float`, and their primitives |
| `BINARY_DOUBLE`, `BINARY_FLOAT`, `FLOAT` | `Double`, `Float`, `BigDecimal`, and the other numbers above |
| `VARCHAR2`, `CHAR`, `NVARCHAR2` | `String`, `Character`, an enum by its `name()`, `UUID`; `PlsqlJson`, for JSON kept as text |
| `ROWID` | `String` |
| `CLOB` | `String`, `Character`, an enum, `UUID`, `java.sql.Clob`; `PlsqlJson`, for JSON kept as text |
| `BLOB` | `byte[]`, `java.sql.Blob` |
| `RAW` | `byte[]` only |
| `LONG`, `LONG RAW`, Oracle's legacy types | `String` for a `LONG`, `byte[]` only for a `LONG RAW`: see [Limits](#limits-of-oracles-types) |
| `DATE` | `LocalDate`, `LocalDateTime`, `java.sql.Date`, `java.sql.Timestamp`, `java.util.Date` |
| `TIMESTAMP` | `LocalDateTime`, and the others of a `DATE` |
| `TIMESTAMP WITH TIME ZONE`, `TIMESTAMP WITH LOCAL TIME ZONE` | `OffsetDateTime`, `ZonedDateTime`, `Instant` |
| `INTERVAL DAY TO SECOND` | `Duration` |
| `INTERVAL YEAR TO MONTH` | `Period` |
| `BOOLEAN` | `boolean`, `Boolean` |
| `JSON`, from Oracle 21c on | `PlsqlJson`, `String`, the JSON text, or `Map<String, Object>`, `List<Object>`, a number or `Boolean`: see [JSON](#json) |

Each Oracle type takes the Java types of its row, and refuses every other one by [validation](validation.md) and
before the call, on every path ([#507](https://github.com/rponte/penitent/issues/507)): a `Character` for a `NUMBER`,
a `Duration` for a `VARCHAR2`, an `Integer` for a `BOOLEAN`, a `Period` for an `INTERVAL DAY TO SECOND`. The driver
let such a pair through, and some arrived as another value without an error, as an `Integer` 42 in a `BOOLEAN`
`IN OUT` as `FALSE` on 12.2. The message names the types to declare:
`is a NUMBER, which takes a number, and a Character is not one: declare BigDecimal, Long or Integer, or a converter
with @PlsqlConvert whose database type is one of them`. Besides its row, a text takes an integer, written as its
digits, and a `Boolean`, by its [literals](#booleans); a number takes a numeric text and a `Boolean` of numeric
literals; an interval takes its text, as [below](#a-value-of-another-kind-than-its-oracle-type). Read, a `String`
takes any of them, in [one form](#a-value-of-another-kind-than-its-oracle-type), but bytes and a `BOOLEAN`, whose text
the driver gave as `true` for a parameter and `1` for an attribute: declare a `Boolean`, or a converter whose database
type is `Boolean`, as a `PlsqlConverter<String, Boolean>` that writes the text you choose. A
[converter](converters.md) is checked by its database type only: converting is the application's.

A `BINARY_DOUBLE` or a `BINARY_FLOAT` is binary floating point, as Java's `double` and `float`, and holds a decimal
only approximately: a `BINARY_DOUBLE` whole numbers up to 2⁵³ and about 15 to 17 significant digits, a
`BINARY_FLOAT` whole numbers up to 2²⁴ and about 7 ([#508](https://github.com/rponte/penitent/issues/508)). A
number sent to one goes as the `double` or the `float` it holds when the type holds it exactly, or when it is the
shortest decimal of that value, as `0.1`, which is what the routine would get from the literal `0.1`. Any other is
refused before the call, on every path, as it would arrive as another value without an error, an identifier of 18
digits with other last digits: `is a BINARY_DOUBLE, binary floating point, which does not hold 9007199254740993 and
would get 9007199254740992 instead, silently: send a Double, as value.doubleValue(), if the approximation is meant,
or declare it a NUMBER in PL/SQL, if it is the application's`. A `Double` to a `BINARY_DOUBLE` and a `Float` to
either always go, `NaN` and the infinities too, and a `BINARY_FLOAT` takes the `Double` whose shortest decimal it
holds, as `0.1`, but not `1e300`, which it would get as an infinity. Read into an integer type, a `Long`, an
`Integer`, a `Short`, a `Byte` or a `BigInteger`, a whole value is the one the type holds, 2⁶⁰ as `1152921504606846976`, on every path
([#520](https://github.com/rponte/penitent/issues/520)); read into a `BigDecimal`, it is its shortest decimal, `0.1`
as `0.1`.

`Object` is none of them. It says nothing of the value, and would leave its Java type to the driver: a
`java.sql.Date` for a `DATE`, a driver's proxy for a `CLOB`. Penitent refuses it wherever Oracle has a value, a
parameter, a return value, an attribute, a cursor's column or a collection's element, by `validate` and before the
call, and names the type to declare:
`is a DATE, and Object would leave its Java type to the driver; declare LocalDateTime or LocalDate, not Object`.
`Object` inside a JSON document is another matter: see [As a Map or a List](#as-a-map-or-a-list).

An interval keeps its type's precision, which Penitent reads from the dictionary. A parameter declared without one
has Oracle's defaults, `DAY(2) TO SECOND(6)` and `YEAR(2)`. A `Duration` that does not fit is refused before the call,
naming the precision, as `up to 99 days`: one with more digits of a second's fraction than the type keeps, which
Oracle would round, or with more days or years than it holds, which Oracle would refuse as the routine's error, or
worse in an attribute or an element. A `Period` of 12 months or more goes as a year and the months left, `P14M` as
`P1Y2M`, as Oracle reads the text `P14M`.

A `NULL` is `null`, and a date stays the date you sent, whatever the JVM's time zone:

<!-- snippet: fixture -->
```sql
FUNCTION born_on(p_id NUMBER) RETURN DATE;          -- NULL for a customer without a birth date
FUNCTION created_at(p_id NUMBER) RETURN TIMESTAMP;
```

<!-- snippet: types/date-methods -->
```java
Optional<LocalDate> bornOn(long id);
LocalDateTime createdAt(long id);
```

<!-- snippet: types/date-calls -->
```java
customers.bornOn(1);      // Optional[1990-04-12]
customers.bornOn(2);      // Optional.empty
customers.createdAt(1);   // 2025-01-15T09:30
```

- **`NULL` is `null`.** A primitive cannot hold `null`, so a `NULL` read into an `int` or a `boolean` is a
  `PlsqlMappingException`, never a made-up `0` or `false`. Declare the wrapper type, or `Optional<T>`, as above.
- **`Optional<T>` as a return value** is empty on `NULL`, a collection's too. As a parameter it is rejected, and
  inside a `PlsqlOut` as well: a parameter that may be absent is just `null`, and an `OUT` holds `null` for `NULL`.
- **A value that does not fit fails,** such as `300` read into a `byte` or a fraction into a `BigInteger`. It is
  never rounded.

<div class="admonition note" markdown>
<p class="admonition-title">Oracle's own limits</p>

A number beyond `NUMBER`'s range and a date beyond Oracle's, from 4712 BC to 9999, are refused before the call, with
a message that names the value. [Limits of Oracle's types](#limits-of-oracles-types) has the details, and how large
LOBs cross.

</div>

For a type of your own, such as a `TaxId` value object, write a [converter](converters.md).

### CHAR and NCHAR

A `CHAR` is a text of fixed length: Oracle pads it with blanks to its length, and compares two `CHAR`s without the
trailing blanks. Where the length is declared, as a column's `CHAR(5)`, the padding is the value, and Penitent gives
it as Oracle does. A routine's `OUT` or `IN OUT` `CHAR` parameter has no length of its own: PL/SQL gives it the
length of the bind, 32,767 characters, and pads it to that as soon as the routine assigns it, so that `'ab'` and
`'ab  '` are the same 32,767 characters before they leave the routine. Penitent takes those blanks off, and only blanks
([#216](https://github.com/rponte/penitent/issues/216)):

| The routine | You get | Why |
|---|---|---|
| `p_code := 'ab'`, an `OUT CHAR` | `"ab"` | the padding, 32,765 blanks, is taken off |
| `p_code := 'ab  '`, an `OUT CHAR` | `"ab"` | its own blanks and the padding are the same bytes: no way of calling it tells them apart |
| `p_code := '  ab'` | `"  ab"` | leading blanks are the value's |
| `p_code := 'ab'` followed by a `CHR(9)`, a `CHR(10)`, a `CHR(13)` or a no-break space | `"ab\t"`, `"ab\n"`, … | only blanks, U+0020, are padding |
| `p_code := '   '` | `""` | a text of blanks; a `CHAR` of blanks is not `NULL` |
| `p_code := NULL`, or `''` | `null` | `''` is `NULL` in Oracle |
| `p_code := 'abcdefg'`, `p_code` declared as `customers.code%TYPE`, a `CHAR(5)` | `"abcdefg"` | never cut: PL/SQL does not hold a parameter to its declared length |
| an `IN OUT CHAR` sent as `"ab  "` and left as it is | `"ab"` | as an `OUT` |
| an `OUT NCHAR` | as a `CHAR` | padded and taken off the same way, up to 16,383 characters |
| `RETURN 'ab  '`, a function returning `CHAR` | `"ab  "` | a return value is not padded: what the routine returns |
| an attribute, a field, an element or a cursor's column `CHAR(5)` holding `'ab'` | `"ab   "` | its length is declared: the padding is Oracle's value |
| an `OUT` read as a `Character`, an enum or with `@PlsqlBoolean` | `'x'`, `CE`, `true` | converted after the blanks are off |

In an [anonymous block](anonymous-blocks.md), a bind passed straight to a routine's `OUT CHAR` comes back with its
32,767 characters: a bind that declares no type tells Penitent nothing of a `CHAR` or a `VARCHAR2`. Take the blanks
off in the block, as `:result := RTRIM(v, ' ')`. To keep trailing blanks that mean something, declare the parameter
a `VARCHAR2`, which PL/SQL does not pad.

### National text: NVARCHAR2, NCHAR and NCLOB

An `NVARCHAR2`, an `NCHAR` and an `NCLOB` hold their text in the national character set, `AL16UTF16` by default, apart
from the database's. Penitent sends them and reads them in it, with `setNString` and a temporary `NCLOB`, as Oracle
recommends: sent in the database's character set, a text is converted there first, and "data loss would happen if
the database character set is not UTF8 or AL32UTF8", a `中` becoming a `?` without an error
([#215](https://github.com/rponte/penitent/issues/215)). So, as a routine's parameter, an attribute or an element:

- **Any character goes whole,** whatever the database's character set: CJK, accents, an emoji.
- **What PL/SQL holds is counted in the national character set:** 32,767 bytes, which in `AL16UTF16` is 16,383
  characters, an emoji counting two. Above it, a parameter is refused before the call, naming an `NCLOB`.
- **The stubs of `penitent-test`** write the text as a national literal and record it as its own bytes, so that
  `verify` tells `'中'` from `'日'` in any database.

Two things Penitent cannot do for you: a [block's](anonymous-blocks.md) bind that declares no type is sent in the
database's character set, so that a national text passed through a block to an `NVARCHAR2` goes through it, and is
refused there if the set cannot hold it (see below), unless the bind declares the national type, as
`@PlsqlType("NVARCHAR2(10)")` ([#602](https://github.com/rponte/penitent/issues/602)): then it goes as one; and a national character set `UTF8`, deprecated by Oracle, is not
measured.

### A character the database's character set cannot hold

A text that goes in the database's character set, as a `VARCHAR2`, a `CHAR` or a `CLOB` does, is refused
before the call if it has a character the set cannot hold
([#460](https://github.com/rponte/penitent/issues/460)): an emoji, a `€` or a Chinese character in `WE8DEC`, a `€` in
`WE8ISO8859P1`. Oracle would put its own replacement in its place, as `¿`, silently. Measured on 12.2 in `WE8DEC`, it
happened at every point a text goes: a parameter, `IN` and `IN OUT`, an attribute, a field, a column of a `%ROWTYPE`,
a collection's element, a [block's](anonymous-blocks.md) bind, and a stub of [penitent-test](testing.md). The message
names the point, the character and the set, as `P_NAME of SHOP.CUSTOMERS_PKG.SAVE is a VARCHAR2, and the database's
character set, WE8DEC, has no '€' (U+20AC): Oracle would put '¿' in its place, silently. Send it to an NVARCHAR2, an
NCHAR or an NCLOB, which the national character set holds, or leave it out in Java`.

A database in `AL32UTF8` holds every character, and nothing is checked there; neither is a text of ASCII only, nor an
`NVARCHAR2`, an `NCHAR` or an `NCLOB`. What the set holds, as `ç`, `ã` and `Œ` in `WE8DEC`, goes as it is. The
character is looked up as the driver converts the text, measured alike with drivers 19 and 23, with no round
trip.


### A value of another kind than its Oracle type

Legacy code often keeps a number as a `String`, or sends a `BigDecimal` to a routine that takes a `VARCHAR2`. Oracle
would convert such a value itself, by the session's NLS settings, which the Oracle driver takes from the JVM's
locale and time zone when it connects: the same call would then answer differently by where the JVM runs, `1,5` a
number on one machine and an error on another, `1.5` written as `1,5`, a date as `28-NOV-26` or `28/11/26`, a
decimal rounded into an integer without a word. So Penitent never leaves it to the session. It knows every target's
type from the dictionary, and converts in Java where there is one conversion, the same on every machine, or refuses
before the call, saying how to state the format, where only you know it:

| You send | to | Penitent |
|---|---|---|
| a numeric text: `"1.5"`, `"-0.25"`, `" 42 "`, `"1e3"`, `"007"` | a `NUMBER`, a `FLOAT`, a `BINARY_DOUBLE` | reads it as `BigDecimal` reads it, a point as the decimal separator, an optional sign and exponent, the blanks at its ends ignored |
| an empty text, `""` | a number | sends `NULL`, as Oracle takes it |
| any other text: `"1,5"`, `"1.234,5"`, `"1 000"`, `"abc"`, `"NaN"` | a number | **refuses it**: a comma is a decimal separator on some sessions only. Send a `BigDecimal`, or a `Double` for a NaN or an infinity |
| a decimal, as a text or a number: `1.5` | an integer, `PLS_INTEGER`, `BINARY_INTEGER`, `INTEGER`, `NUMBER(p,0)` | **refuses it**, rather than let Oracle round it. Round it in Java as you mean it, as `value.setScale(0, RoundingMode.HALF_UP)` |
| an integer, as a text or a number: `42`, `42.00`, `1E+25` | an integer | sends it |
| an integer: `42`, `1234567` | a `VARCHAR2`, a `CHAR`, an `NVARCHAR2`, a `CLOB` | writes its digits, `42`, the same on every session |
| a decimal: `1.5`, `0.25` | a text | **refuses it**: its text needs a decimal separator, which the routine may read back by its own session |
| a date or a time: `LocalDate`, `LocalDateTime`, `OffsetDateTime`, `Date`, `Timestamp` | a text | **refuses it**: the routine expects a format of its own, which only you know |
| a `String` | a `DATE`, a `TIMESTAMP`, one `WITH (LOCAL) TIME ZONE` | **refuses it**: send a `java.time` value, parsing the text in Java with its format |
| a `String` | a `RAW` | **refuses it**: Oracle would read it as hexadecimal, `"1A"` as one byte. Send a `byte[]` |
| anything but a `byte[]`: an enum, a `Boolean`, a `UUID`, a number, a date, a `Blob` | a `RAW`, a `LONG RAW` | **refuses it**, sent and read: an enum went as its text, read as hexadecimal, `CAFE` as `0xCAFE`. Send a `byte[]`, or declare a converter whose database type is `byte[]` |
| a `String` | a `BOOLEAN` | **refuses it**: send a `Boolean`, or declare the text's literals with [`@PlsqlBoolean`](#booleans) |
| a text in Oracle's literal, `"+01 02:03:04.5"`, `"-01-02"`, or in ISO 8601, `"P1DT2H3M4.5S"`, `"PT26H"`, `"P14M"` | an `INTERVAL DAY TO SECOND`, an `INTERVAL YEAR TO MONTH` | reads it as Oracle reads it, the same on every session: hours, minutes and seconds of the literal up to 23 and 59, its months up to 11; ISO 8601 in upper case, a fraction on the seconds only, a field carried into the next, `PT26H` as a day and 2 hours. An empty text is `NULL` |
| any other text: `"02:03:04"`, `"1 day"`, `"04,5"`, `"P1W"`, `"p1d"`, `"1 24:00:00"`, `"01-12"` | an interval | **refuses it**, where Oracle would refuse it as the routine's error, in the session's language. Write one of the two forms, or send a `Duration` or a `Period` |
| more days or years than the type's leading precision holds: `"P100D"` to a `DAY(2)` | an interval | **refuses it**, naming the precision, as `up to 99 days` |
| more digits of a second's fraction than the type keeps: `"PT0.1234567S"` to a `SECOND(6)` | an `INTERVAL DAY TO SECOND` | **refuses it**, rather than let Oracle round it |
| days or a time: `"P1Y2M3D"`, `"PT1H"` | an `INTERVAL YEAR TO MONTH` | **refuses it**, rather than let Oracle drop them, which makes `"P1Y2M3D"` a year and two months, and `"PT1H"` zero |
| anything else of another family: a `Character`, a `UUID` or a date to a number, a `Duration`, a `Period` or a `byte[]` to a text, a number to a `BOOLEAN`, a `Period` to an `INTERVAL DAY TO SECOND` | any type | **refuses it** ([#507](https://github.com/rponte/penitent/issues/507)): some arrived as another value, as a `byte[]` in a `VARCHAR2` element as its `toString()`. Declare a type of the target's row in [Scalars](#scalars), or a converter to one |

The rules are the same wherever the value goes: a parameter, an `IN OUT`, an attribute of an OBJECT, a field of a
RECORD, a collection's element, and a stub of [penitent-test](testing.md). A pair refused whatever the value, as a
`LocalDate` sent to a `VARCHAR2`, is refused by [validation](validation.md) too, before any call; one refused by its
value, as `"1,5"`, on the call, which does not run. The message names the parameter or the attribute, its Oracle
type and the value, as `P_AMOUNT of SHOP.ORDERS_PKG.PAY is a NUMBER, and '1,5' is not a number read the same way on
every session: write it with a point as the decimal separator and no group separator, as 1.5, or send a BigDecimal`.

A text or bytes longer than an attribute of an OBJECT, a field of a RECORD, a column of a `%ROWTYPE`
([#431](https://github.com/rponte/penitent/issues/431)) or a collection's element
([#458](https://github.com/rponte/penitent/issues/458)) declares is refused before the call, `IN` and `IN OUT` alike,
the same on every character set. It is counted as Oracle counts it:

| Declared | Counted | Fits | Refused |
|---|---|---|---|
| `VARCHAR2(10 CHAR)`, `CHAR(5 CHAR)` | characters, an emoji one | 10 accented letters, 10 emojis | 11 characters |
| `VARCHAR2(10 BYTE)`, `CHAR(5)` by default | bytes in the database's character set | 10 letters; 6 accented ones in `WE8DEC`, one byte each | 6 accented ones in `AL32UTF8`, two bytes each |
| `NVARCHAR2(5)`, `NCHAR(5)` | characters of UTF-16, an emoji two | 2 emojis | 3 emojis |
| `RAW(4)` | bytes | 4 bytes | 5 bytes |

Blanks at the end count too. The message names the attribute, its declaration and the value's length, as
`VC of SHOP.CUSTOMER_T is a VARCHAR2(10 CHAR), and the value has 18 characters, more than it holds: shorten it in
Java, as the routine expects, or declare it longer`. An element is named by its position, counted from 1, and its
collection, as `element 3 of SHOP.CODES_T is a VARCHAR2(3 CHAR), and the value has 4 characters`, or, in a collection
attribute, `element 2 of TAGS of SHOP.ORDER_T`. Before, the driver counted bytes only: in `AL32UTF8`, where a
`VARCHAR2(10 CHAR)` takes up to 40 bytes, 18 characters reached the routine, held by an attribute of 10, and an
element of a `TABLE OF VARCHAR2(3 CHAR)` took `'abcd'`; in a single-byte set such as `WE8DEC`, and for the other
types everywhere, the driver refused them with `ORA-17072`, naming nothing, a `RAW` as `OracleTypeRAW@...`. Nothing
was ever cut: the value was refused or arrived whole.

A parameter has no length PL/SQL holds it to: a `customers.code%TYPE` parameter takes a longer value, and so does
Penitent. Where the driver still refuses a value with `ORA-17072`, Penitent keeps its code and says what it means.

A number beyond a `NUMBER(p,s)` that an attribute of an OBJECT, a field of a RECORD, a column of a `%ROWTYPE`, a
collection's element or a block's `@PlsqlType` declares is refused before the call too
([#659](https://github.com/rponte/penitent/issues/659)):

| Declared | Goes | Refused |
|---|---|---|
| `NUMBER(10,2)` | `1.55`, `1.5500`, trailing zeros losing nothing; up to 8 digits before the point | `1.555`, which needs a scale of 3; `123456789.5`, 9 digits before the point |
| `NUMBER(5)` | up to 5 digits | `123456`; a fraction, as before |
| `NUMBER(5,-2)` | multiples of 100, up to 7 digits | `12345`, which Oracle would round to `12300` |
| `NUMBER`, `FLOAT(b)` | any value | nothing: a `FLOAT`'s precision is binary, and is not checked |

Measured on 26ai, such a value reached the routine whole, `1.555` and `123456789.5` alike: the routine held a value
its own type says it cannot hold, which Oracle rounds where it is stored or assigned, or refuses there with
`ORA-01438` or `ORA-06502`, far from where it was sent. A block's variable declared `NUMBER(10,2)` rounded `1.555` to
`1.56`, silently. The message names the point, its declaration and the value, as `AMOUNT of SHOP.ORDER_T is a
NUMBER(10,2), and 1.555 needs a scale of 3, beyond its 2: Oracle would round it, silently, where it is stored or
assigned. Round it in Java as it is meant, as value.setScale(2, RoundingMode.HALF_UP)`. A `double` is checked by
the decimal it goes as, `1.555` by its shortest text. A parameter keeps no precision in PL/SQL, so it takes any
number, as Oracle's PL/SQL Language Reference says of a subtype's: "the actual parameter inherits the range of the
subtype, but not the precision or scale".

When a value is refused, state its format, one of these ways, best first:

1. **The Java type of the Oracle type:** a `BigDecimal` or a `Long` for a number, a `LocalDate` for a `DATE`, a
   `String` for a `VARCHAR2`. Nothing is converted at all.
2. **The routine's type, when the routine is yours:** a date taken as a `VARCHAR2` with no need is better declared a
   `DATE`, for every caller, PL/SQL ones included.
3. **Formatted in Java, and sent as a `String`:** `date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))`, or a
   number with the separator the routine reads. A `String` to a `VARCHAR2` is not converted, so nothing is refused.
4. **A [converter](converters.md#using-it-on-one-method) on the parameter, with `@PlsqlConvert`:** a
   `PlsqlConverter<LocalDate, String>` that formats and parses with the routine's format, the method keeping its
   type. On the parameter, not in the registry: the registry applies a converter by its Java type, everywhere, a
   `DATE` parameter's `LocalDate` too. What fits the registry is a value object of your own, used only where a routine
   expects that format.
5. **An [anonymous block](anonymous-blocks.md) that converts in PL/SQL**, as `to_char(:day, 'DD/MM/YYYY')`.

Fixing the session's NLS, as below, does not lift a refusal: it happens in Java, before the database.

**Reading, the other way,** a value read into a `String`, from a return value, an `OUT`, an attribute, a field, a
collection's element or a cursor's column, is written in one form whatever its path and its session:

- **a `DATE`, its time kept,** as `2026-11-28T13:45:07`, midnight as `2026-11-28T00:00:00`, a year before Christ as
  ISO 8601 numbers it, Oracle's `-0044` as `-0043`;
- **a `TIMESTAMP`, its fraction when it has one,** as `2026-11-28T13:45:07`, `2026-11-28T13:45:07.12` or
  `2026-11-28T13:45:07.123456789`;
- **a `TIMESTAMP WITH TIME ZONE`, its offset and its region,** as `2026-11-28T13:45:07-03:00`,
  `2026-11-28T13:45:07Z` for an offset of zero, `2026-11-28T13:45:07-03:00[America/Sao_Paulo]`;
- **a `TIMESTAMP WITH LOCAL TIME ZONE`, an instant, in UTC,** as `2026-11-28T16:45:07Z`, not in the session's zone,
  which is the JVM's;
- **an interval, as `Duration` and `Period` write it,** as `PT26H3M4.5S` and `P1Y2M`;
- **a `NUMBER`, its digits,** as `1.5` and `0.0000001`, never `1E-7`; a `BINARY_DOUBLE` as `Double` writes it, as
  `1.0E300`, `NaN` and `Infinity`.

A time is never moved by the JVM's zone, not even one its clocks skip, as `02:30` on the day they jump to `03:00`.

**The other way around, a text read into a date or a time is refused,** as a date sent to a text is: a `VARCHAR2`, a
`CHAR`, an `NVARCHAR2`, an `NCHAR`, a `CLOB` or an `NCLOB` read into a `LocalDate`, a `LocalDateTime`, an
`OffsetDateTime`, a `ZonedDateTime`, an `Instant`, a `Date` or a `Timestamp`. Only you know the text's format, so
Penitent does not guess it. The refusal is by the type, whatever the text, `NULL` included:

- **before the call, and by [validation](validation.md),** for a return value, an `OUT`, an `IN OUT`, an attribute, a
  field and a collection's element, whose types the dictionary has;
- **as a cursor opens,** for its column, whose type is known only then, with rows or none.

Read it as a `String`, and parse it in Java with its format, or declare a [converter](converters.md) with
`@PlsqlConvert`, a `PlsqlConverter<LocalDate, String>`, which does the same at a single point. A converter whose
database type is itself a date, as `PlsqlConverter<LocalDate, LocalDate>`, is refused too.

- **A decimal with more places than a `NUMBER(p,s)` keeps**, as `1.234` in a `NUMBER(15,2)`, is rounded by Oracle, as
  a column with a scale is meant to be: Penitent refuses a fraction for an integer only, where rounding changes what
  the value means.
- **An interval's precision is its type's,** from the dictionary: `INTERVAL DAY(5) TO SECOND(9)` for an attribute
  declared so, and for a parameter declared without one, Oracle's defaults, `DAY(2) TO SECOND(6)` and `YEAR(2)`.
- **In an [anonymous block](anonymous-blocks.md#binds-have-no-type-of-their-own),** a bind has no type in the
  dictionary, so Penitent sends it as its Java type, unless it
  [declares its Oracle type](anonymous-blocks.md#a-scalars-oracle-type), and the block's SQL is where to convert it, as
  `to_number(:amount, '999999.99', 'NLS_NUMERIC_CHARACTERS=''.,''')`.
- **Your own SQL and routines, on the same connections,** still convert by the session: fix their NLS settings, if
  they rely on them, with the pool's connection init SQL, as `spring.datasource.hikari.connection-init-sql`, knowing
  what your routines expect. Penitent does not change the session: it is the connection's, and the routines' own
  conversions would change with it.

## Booleans

Oracle 23ai has a native `BOOLEAN`, and it maps to a Java `boolean` with no setup. Older schemas store booleans as
flags, in a text or a number, and Penitent follows the type in the dictionary.

### The literals, by type

Each point a boolean crosses, a parameter, an attribute, an element or a cursor's column, takes the literals of its
Oracle type, once, as its type is described. A literal that is not a number, declared for a cursor's `NUMBER` column,
is refused as the cursor opens, before any row, naming the column
([#457](https://github.com/rponte/penitent/issues/457)).

| Oracle type | `true` / `false` without `@PlsqlBoolean` |
|---|---|
| a text: `VARCHAR2`, `CHAR`, `NCHAR`, `NVARCHAR2`, `CLOB`, `NCLOB` | `Y` / `N` |
| a number: `NUMBER`, `INTEGER`, `PLS_INTEGER`, `BINARY_INTEGER`, `FLOAT` | `1` / `0` |
| `BOOLEAN` | no literals: `TRUE` / `FALSE` |

- **Reading** compares a text ignoring case and the blanks around it: `'y'` and `' Y '` are `Y`. A value that is
  neither literal is refused, rather than read as `false`, which would hide invalid data.
- **Writing** sends the literal as declared, and `null` as `NULL`.
- **A collection** follows its element's type, as an attribute does: a `TABLE OF NUMBER` holds `1`/`0`. Drivers 19
  and 21 send each element of a package `TABLE OF BOOLEAN` that is not null as `TRUE`, whatever the Java value, so
  sending one is refused with them: see [A collection of BOOLEAN](#a-collection-of-boolean). Reading one is right with
  every driver.
- **`NULL` is `null`**, and an error into a primitive `boolean`: see [NULL in a legacy flag](#null-in-a-legacy-flag).

If your schema uses other literals, such as `S`/`N`, declare them with `@PlsqlBoolean`, on the parameter, on a record
component or, for the return value, on the method. A literal left out is the type's. A number's must be a number,
compared as one, so `"1.0"` reads `1`; one that is not, such as `"S"` on a `NUMBER`, is refused by `validate` and
before the first call runs:

<!-- snippet: fixture -->
```sql
FUNCTION is_vip(p_id NUMBER) RETURN BOOLEAN;
FUNCTION vip_flag(p_id NUMBER) RETURN VARCHAR2;     -- 'S' or 'N'
```

<!-- snippet: types/boolean-methods -->
```java
boolean isVip(long id);

@PlsqlBoolean(trueValue = "S", falseValue = "N")
boolean vipFlag(long id);
```

Without `@PlsqlBoolean`, reading an `S` fails, instead of turning into `false`:

<!-- snippet: boolean-literal -->
```text
vipFlag(long): the return value of SHOP.CUSTOMERS_PKG.VIP_FLAG: cannot convert 'S' to boolean: expected 'Y' or 'N'. Use @PlsqlBoolean to declare other literals.
```

Writing cannot fail the same way: without the annotation, the database receives `Y` or `N`, whatever your schema
expects. So declare `@PlsqlBoolean` wherever a flag uses other literals.

A literal is declared without blanks around it, even for a `CHAR`: `trueValue = "TRUE"` for a `CHAR(5)`, which Oracle
pads on writing, and which reads back without its pad. A literal with blanks around it, as `"TRUE "` or `" 1 "`, or
of blanks only, as `" "`, is refused by `validate` and before the first call
([#554](https://github.com/rponte/penitent/issues/554)). `""` keeps the type's own literal. A flag stored as blanks,
as `'X'` or `' '` in a `CHAR(1)`, takes a [converter](converters.md) of `Boolean` to `String`, which writes and reads
the text as it is.

### NULL in a legacy flag

A `NULL` flag is `null` by default: "not given" and `false` are two facts. An older schema often means `false` by it,
and its code read it so; say it with `nullAs` ([#197](https://github.com/rponte/penitent/issues/197)):

| `nullAs` | `NULL` read into a `Boolean` | into a `boolean` |
|---|---|---|
| `NullAs.NULL`, the default | `null` | refused: `NULL does not fit in boolean; declare Boolean` |
| `NullAs.FALSE` | `false` | `false` |
| `NullAs.TRUE` | `true` | `true` |

<!-- snippet: fixture -->
```sql
FUNCTION active_flag(p_id NUMBER) RETURN VARCHAR2;   -- 1: 'S', 2: 'N', 3: NULL
```

<!-- snippet: types/boolean-null-as -->
```java
@PlsqlBoolean(trueValue = "S", falseValue = "N", nullAs = NullAs.FALSE)
boolean activeFlag(long id);
```

<!-- snippet: types/boolean-null-as-calls -->
```java
flags.activeFlag(1);   // true
flags.activeFlag(2);   // false
flags.activeFlag(3);   // false: the flag is NULL
```

- **It changes reading only:** a `false` is still written as the false literal, and a `null` as `NULL`.
- **An unknown literal is still refused,** as an `'X'`: `nullAs` speaks of `NULL`, not of invalid data.
- **It applies wherever a flag is read:** a return value, an `OUT`, an `IN OUT`, an attribute, a field, a cursor's
  column, a collection's element and a block's `:result`; and to a `BOOLEAN`'s `NULL` too, which has no literals.
- **With the type's literals,** `@PlsqlBoolean(nullAs = NullAs.FALSE)` alone reads `1`/`0` from a number and `Y`/`N`
  from a text.

### A collection of BOOLEAN

A package `TABLE OF BOOLEAN` is sent as it is with driver 23. Drivers 19 and 21 send each of its elements that is not
`null` as `TRUE`, whatever the Java value, `false` included, so Penitent refuses to send one with them, on the first
call and with `validate`, as a parameter, an `IN OUT`, a field of a RECORD or an attribute. Reading one is right with
every driver, its elements read as a `BOOLEAN`'s, `@PlsqlBoolean`'s literals left aside and its `nullAs` applied
([#556](https://github.com/rponte/penitent/issues/556)).

<!-- snippet: fixture -->
```sql
TYPE answer_list_t IS TABLE OF BOOLEAN;

FUNCTION tally(p_answers answer_list_t) RETURN VARCHAR2;              -- 'yes=2 no=1 blank=1'
```

<!-- snippet: types/boolean-collection -->
```java
String tally(List<Boolean> answers);         // driver 23
```

With any driver, send numbers, which every driver sends right, `true` as `1`, `false` as `0` and `null` as `NULL`,
and build the collection of `BOOLEAN` in PL/SQL. Either through a routine that takes a collection of numbers, such as
Oracle's `SYS.ODCINUMBERLIST`, next to the one that takes the `BOOLEAN`s:

<!-- snippet: fixture -->
```sql
FUNCTION tally_numbers(p_answers SYS.ODCINUMBERLIST) RETURN VARCHAR2; -- 1, 0 or NULL for each answer
```

<!-- snippet: types/boolean-collection-wrapper -->
```java
String tallyNumbers(List<Boolean> answers);  // any driver: TALLY_NUMBERS takes SYS.ODCINUMBERLIST
```

Or through an [anonymous block](anonymous-blocks.md), without a routine of its own:

<!-- snippet: types/boolean-collection-block -->
```java
@PlsqlBlock("""
        DECLARE
          l_answers survey_pkg.answer_list_t := survey_pkg.answer_list_t();
          l_numbers SYS.ODCINUMBERLIST := :answers;
        BEGIN
          FOR i IN 1 .. l_numbers.COUNT LOOP
            l_answers.EXTEND;
            l_answers(i) := CASE l_numbers(i) WHEN 1 THEN TRUE WHEN 0 THEN FALSE END;
          END LOOP;
          :result := survey_pkg.tally(l_answers);
        END;""")
String tally(@PlsqlType("SYS.ODCINUMBERLIST") List<Boolean> answers);
```

<!-- snippet: types/boolean-collection-calls -->
```java
survey.tallyNumbers(answers);   // "yes=2 no=1 blank=1"
blocks.tally(answers);          // "yes=2 no=1 blank=1"
```

Both keep `null` apart from `false`, with every driver.

## Time zones

Choose the Java type by what the Oracle type stores:

| Oracle type | Stores | Java types |
|---|---|---|
| `DATE`, `TIMESTAMP` | a local date and time, with no time zone | `LocalDate`, `LocalDateTime` |
| `TIMESTAMP WITH TIME ZONE` | an instant and its offset or region | `OffsetDateTime`, `ZonedDateTime`, `Instant` |
| `TIMESTAMP WITH LOCAL TIME ZONE` | an instant | `OffsetDateTime`, `ZonedDateTime`, `Instant` |

A region's offset, as `America/Sao_Paulo`'s, is computed by the database's time zone file in the database, and by the
JVM's in Java. Where the two differ, the instant is kept, and the local time is not: Oracle 12.2's file, version 26,
still has the daylight saving time Brazil abolished in 2019, so `2026-11-28 13:45 America/Sao_Paulo` written in PL/SQL
reads in Java as `12:45-03:00`, the same instant, and a `ZonedDateTime` of `10:30` in São Paulo sent from Java is
`11:30` to the routine. Keep the database's file current, with `DBMS_DST`, as Oracle's Globalization Support Guide
describes. [Compatibility](compatibility.md#time-zone-files) lists each version's file.

<!-- snippet: fixture -->
```sql
FUNCTION delivery_deadline(p_ordered_at TIMESTAMP WITH TIME ZONE) RETURN TIMESTAMP WITH TIME ZONE;
```

<!-- snippet: types/time-zone-method -->
```java
OffsetDateTime deliveryDeadline(OffsetDateTime orderedAt);
```

<!-- snippet: types/time-zone-call -->
```java
customers.deliveryDeadline(OffsetDateTime.parse("2025-03-10T18:00-03:00"));   // 2025-03-12T18:00-03:00
```

Crossing the line in either direction would lose information without any error, so Penitent rejects it. A
`LocalDateTime` for a time zone type would lose the time zone:

<!-- snippet: local-on-tstz -->
```text
deliveryDeadline(LocalDateTime): P_ORDERED_AT of SHOP.CUSTOMERS_PKG.DELIVERY_DEADLINE is TIMESTAMP WITH TIME ZONE, and LocalDateTime has no time zone; declare OffsetDateTime, ZonedDateTime or Instant
```

And an `OffsetDateTime`, `ZonedDateTime` or `Instant` for a `DATE` or `TIMESTAMP` would have nowhere to store it. The
same rule applies to the elements of a collection. To drop the time zone on purpose, declare `LocalDateTime` and
convert in Java, as in `value.toLocalDateTime()`.

A few more details:

- **An `Instant` is stored in UTC,** at the offset `+00:00`, and that is what the routine sees in a `TO_CHAR` or an
  `EXTRACT`: `TO_CHAR(p, 'TZR')` is `+00:00`, and `EXTRACT(TIMEZONE_REGION FROM p)` is `UNKNOWN`. An `OffsetDateTime`
  at `Z` is stored the same way, with every driver ([#501](https://github.com/rponte/penitent/issues/501)): driver 19 stored both in the region `UTC`, and drivers 21
  and 23 at `+00:00`. For the region, send a `ZonedDateTime` at `ZoneId.of("UTC")`, which keeps it.
- **The result does not depend on the machine.** A `LocalDateTime` or `LocalDate` crosses the driver as a local date
  and time, never through the JVM's time zone, so a time that the zone skips when daylight saving time starts, such
  as 02:30, arrives unchanged. The session's language and territory, which the driver takes from the JVM's locale, do
  not change any value either.
- **`java.util.Date` and `java.sql.Timestamp` are the exception:** they hold an instant in the JVM's time zone. Prefer
  `java.time`. A `java.sql.Date` goes by its date, as a `LocalDate` does: `java.sql.Date.valueOf("2018-11-04")`, made
  in São Paulo, where that day has no midnight, arrives as `2018-11-04`, not at `01:00`.
- **A time of day alone, `LocalTime`, `OffsetTime` or `java.sql.Time`, is refused in every path,** a block's binds
  and `:result` and a single-column cursor included: Oracle has no type for it, so a `DATE`, an
  `INTERVAL DAY TO SECOND` or a text that keeps one is the application's choice, stated with a
  [converter](converters.md). Sent as it was, the driver gave it a date of its own making, `1970-01-01`.

## JSON

A JSON document lives in Oracle in one of two places: in the `JSON` type, from 21c on, or as text in a `VARCHAR2` or
a `CLOB`, as on 19c, which has no `JSON` type. Either way it reaches Java with no JSON library, as one of these:

| Java type | A `JSON` argument, from 21c on | A `VARCHAR2` or a `CLOB` | A `@PlsqlBlock` |
|---|---|---|---|
| [`PlsqlJson`](#as-a-plsqljson) | the document | the document, its text checked as JSON | Oracle's `JSON` type, from 21c on with driver 21 or later |
| [`String`](#as-text) | the document's text, checked before the call | a plain text, which nothing checks as JSON | a text the block converts itself |
| [`Map`, `List`](#as-a-map-or-a-list) | an object, an array | refused before the call: the text does not say it is JSON | refused before the call |
| a number, `Boolean` | a scalar at the top | not JSON: see [Scalars](#scalars) | a `NUMBER`, a `BOOLEAN` |
| [your class](#with-your-own-classes) | through a converter | through a converter | through a converter |

Which one to declare:

- **`PlsqlJson`, when the content is JSON and the code should say so.** It works wherever the document lives, reads it
  in any form, `text()`, `map()`, `list()` or `value(type)`, and compares by the document, so the same code runs on
  19c and on 21c.
- **`String`, to pass the text along,** or to parse it with your own library.
- **`Map` or `List`, for a `JSON` argument,** when the method's signature should say the document's shape.
- **Your own class,** through a converter, to `PlsqlJson` or to `String`.

<div class="admonition tip" markdown>
<p class="admonition-title">On Oracle 19c</p>

Keep the document in a `VARCHAR2` or a `CLOB`, checked with `IS JSON` in a table, and declare `PlsqlJson`: it goes as
its text, and the text that comes back is checked as JSON. A `Map` does not fit a text, which does not say it is
JSON, and is refused before the call, pointing at `PlsqlJson`.

</div>

The examples use these routines:

<!-- snippet: fixture -->
```sql
FUNCTION echo(p_doc JSON) RETURN JSON;
```

<!-- snippet: fixture -->
```sql
FUNCTION echo_clob(p_doc CLOB) RETURN CLOB;
```

### As text

<!-- snippet: types/json-text -->
```java
@PlsqlPackage("FIXTURE_JSON")
interface Texts {
    String echo(String pDoc);             // FUNCTION echo(p_doc JSON) RETURN JSON
}
```

<!-- snippet: types/json-text-use -->
```java
String back = json.echo("{ \"b\" : 2.50 }");   // {"b":2.5}: Oracle's text, not yours
```

For a `JSON` argument, the text is checked before the call, as the JSON specification says, so a typo such as
`{'a':1}` fails in Java with a message that says where, never in the database. What comes back is written by Oracle
from the document it stored: without your spacing, and with each number by its value, so `24.90` comes back as
`24.9`. For a `VARCHAR2` or a `CLOB`, a `String` is a plain text, which Penitent does not check, and which comes back
as it was written: declare `PlsqlJson` for it to be checked.

### As a Map or a List

Declare the document's own shape, and work with it as with any Java collection:

| The document's top | Java type |
|---|---|
| an object | `Map<String, Object>`, a `LinkedHashMap` that keeps the keys' order |
| an array | `List<Object>`, an `ArrayList` |
| a number | `BigDecimal`, `Long`, `Integer` or another numeric type, converted exactly |
| `true` or `false` | `Boolean` |
| any | `String`, its JSON text |

<!-- snippet: types/json-map -->
```java
@PlsqlPackage("FIXTURE_JSON")
interface Orders {
    Map<String, Object> echo(Map<String, Object> pDoc);   // an object

    @PlsqlRoutine("ECHO")
    List<Object> echoArray(List<Object> pDoc);            // an array

    BigDecimal scalar();                                  // a number at the top
}
```

<!-- snippet: types/json-map-use -->
```java
Map<String, Object> order = new LinkedHashMap<>();
order.put("id", 7);
order.put("total", new BigDecimal("24.90"));
order.put("items", List.of("pen", "ink"));

Map<String, Object> back = orders.echo(order);
Object id = back.get("id");         // BigDecimal 7
Object total = back.get("total");   // BigDecimal 24.9: the value, not its written form
Object items = back.get("items");   // List ["pen", "ink"]
```

Inside the document, an object is a `Map<String, Object>`, an array a `List<Object>`, a string a `String`, and
**every number a `BigDecimal`**, since Oracle stores JSON numbers as `NUMBER`s: read one with
`((BigDecimal) map.get("id")).intValueExact()`.

A `Map` and a `List` are for a `JSON` argument only. A `VARCHAR2` or a `CLOB` holds text, which does not say that it
is JSON, and Penitent does not guess it: a `Map` there is refused before the call, pointing at
[`PlsqlJson`](#as-a-plsqljson), whose `map()` gives the same `Map`.

### As a PlsqlJson

`PlsqlJson`, of `io.github.rponte.penitent.json`, is a JSON document as a value. Its type says that the content is
JSON, where a `String` or a `Map` does not. You read it in the form you need: `text()`, `map()` for an object,
`list()` for an array, or `value()` for any document, a scalar at the top included:

<!-- snippet: types/plsql-json -->
```java
@PlsqlPackage("FIXTURE_JSON")
interface Orders21c {
    PlsqlJson echo(PlsqlJson pDoc);       // FUNCTION echo(p_doc JSON) RETURN JSON
}

@PlsqlPackage("FIXTURE_JSON_TEXT")
interface Orders19c {
    @PlsqlRoutine("ECHO_CLOB")
    PlsqlJson echo(PlsqlJson pDoc);       // FUNCTION echo_clob(p_doc CLOB) RETURN CLOB
}
```

<!-- snippet: types/plsql-json-use -->
```java
PlsqlJson order = PlsqlJson.of("{\"id\": 7, \"total\": 24.90}");

PlsqlJson back = orders.echo(order);
String text = back.text();                 // {"id":7,"total":24.9}, as the database wrote it
Object total = back.map().get("total");    // BigDecimal 24.9
boolean same = back.equals(order);         // true: equal by the document
```

- **Where it binds:**
  - a `JSON` argument, with every driver;
  - a `VARCHAR2` or a `CLOB`, as JSON lives on 19c: the document goes as its text, and the text that comes back is
    checked as JSON, or refused naming where it came from;
  - an `OUT` and an `IN OUT`, a cursor's column, an object's attribute and a collection's element of those types;
  - a [block](anonymous-blocks.md#json-in-a-block)'s parameter and `:result`, always as Oracle's `JSON` type, since a
    block has no dictionary to say otherwise. On 19c, or with driver 19, where that type does not cross, it is
    refused before the call: send a `String` there, and convert it in the block.
- **Given two versions of a routine,** one taking `JSON` and one `VARCHAR2`, a `PlsqlJson` picks `JSON`. A `String` is
  refused as ambiguous.
- **`PlsqlJson.of(text)` checks the text at once,** as one sent is checked, and throws `IllegalArgumentException`
  saying where. `of(map)` and `of(list)` write the text from a `Map` or a `List`, with the values a `Map` takes.
- **Equality is by the document,** not by the text. Key order and whitespace do not count, and numbers compare by
  value: `24.90` equals `24.9`. A document sent and read back is equal to itself, though Oracle rewrites its text. An
  array's order counts, as do a value's type and a key's presence.
- **`map()`, `list()` and `value()` give a new copy on each call,** which you may change: an object is a
  `LinkedHashMap`, an array an `ArrayList`, and every number a `BigDecimal`. `map()` on an array, or `list()` on an
  object, says which one reads it.
- **`value(type)` gives the document as a type you name,** a scalar at the top above all, with the rules of a
  routine's return value: `value(Integer.class)` converts a number exactly and refuses `42.5` rather than rounding it,
  `value(Boolean.class)` takes `true` and `false`, and `value(String.class)` is a JSON string's value, without its
  quotes; the document's text is `text()`. A document of another form says what it is and which method reads it:

  <!-- snippet: types/plsql-json-value -->
  ```java
  int count = PlsqlJson.of("42").value(Integer.class);            // 42, converted exactly
  String sku = PlsqlJson.of("\"MOUSE-81\"").value(String.class);  // MOUSE-81, without the quotes
  Object any = PlsqlJson.of("[1, 2]").value();                    // a List of BigDecimal
  ```

- **SQL `NULL` is a Java `null`,** never a `PlsqlJson`. The JSON `null` is a document, `PlsqlJson.of("null")`, whose
  `value()` is `null`.
- **`Optional<PlsqlJson>`** is for a return value and a block's `:result` only, empty on `NULL`, as for any type. As a
  parameter it is refused: a parameter that may be absent is `null`.

A routine that returns a scalar at the top is read with `value(type)`, and of two versions, one taking `JSON` and one
`VARCHAR2`, a `PlsqlJson` calls the first:

<!-- snippet: fixture -->
```sql
FUNCTION scalar RETURN JSON;                         -- the document 42
FUNCTION kind(p_value JSON) RETURN VARCHAR2;         -- 'JSON'
FUNCTION kind(p_value VARCHAR2) RETURN VARCHAR2;     -- 'VARCHAR2'
```

<!-- snippet: types/plsql-json-scalar -->
```java
@PlsqlPackage("FIXTURE_JSON")
interface Documents {
    PlsqlJson scalar();                  // FUNCTION scalar RETURN JSON, the document 42

    String kind(PlsqlJson pValue);       // two versions: kind(p_value JSON) and kind(p_value VARCHAR2)
}
```

<!-- snippet: types/plsql-json-scalar-use -->
```java
int answer = documents.scalar().value(Integer.class);   // 42, converted exactly
String version = documents.kind(PlsqlJson.of("{}"));   // "JSON": the version that takes JSON
```

A cursor reads JSON kept as text into a `PlsqlJson` too, as a table of 19c holds it:

<!-- snippet: types/plsql-json-rows -->
```java
record Label(BigDecimal id, PlsqlJson doc, PlsqlJson big) {   // VARCHAR2 and CLOB columns
}

@PlsqlPackage("FIXTURE_JSON_TEXT")
interface Labels {
    List<Label> rows();
}
```

### With your own classes

Convert the document with your application's JSON library, in a [converter](converters.md). To `PlsqlJson`, the same
converter serves a `JSON` argument, a `VARCHAR2` and a `CLOB`, whose text Penitent checks as JSON. With Jackson:

<!-- snippet: types/plsql-json-converter -->
```java
public static class OrderJson implements PlsqlConverter<Order, PlsqlJson> {

    private static final tools.jackson.databind.json.JsonMapper JSON =
            tools.jackson.databind.json.JsonMapper.builder().build();

    @Override
    public PlsqlJson toDatabase(Order order) {
        return order == null ? null : PlsqlJson.of(JSON.writeValueAsString(order));
    }

    @Override
    public Order fromDatabase(PlsqlJson json) {
        return json == null ? null : JSON.readValue(json.text(), Order.class);
    }
}
```

<!-- snippet: types/plsql-json-converter-use -->
```java
@PlsqlRoutine("ECHO_CLOB")                          // a CLOB, as on 19c; a JSON argument works the same
@PlsqlConvert(OrderJson.class)
Order echo(@PlsqlConvert(OrderJson.class) Order pDoc);
```

A converter to `String`, as `PlsqlConverter<Order, String>`, works too: for a `JSON` argument the text is checked
before the call, and for a `VARCHAR2` or a `CLOB` it is a plain text.

<div class="admonition warning" markdown>
<p class="admonition-title">With driver 19</p>

A `JSON` parameter, a return value, an `OUT` and an `IN OUT` work with every driver. A cursor's `JSON` column needs
driver 21 or later: see [With driver 19](#with-driver-19).

</div>

<div class="admonition tip" markdown>
<p class="admonition-title">Dates inside a document</p>

JSON has no date type, so a `Map` takes no `LocalDate`: write the date as text, with its seconds, as
[Dates inside a document](#dates-inside-a-document) shows.

</div>

### Good to know

- **The text you send is checked the same way with every driver,** before the call: text that is not JSON, an empty
  text, a key twice in an object, a number beyond `NUMBER`'s range and a lone UTF-16 surrogate are refused, with a
  `PlsqlMappingException` that says what and where. [Moving between drivers and databases](#moving-between-drivers-and-databases)
  lists each message.
- **A number keeps its value, not its written form:** `{"n":1.5e3}` comes back as `{"n":1500}`, and a number of more
  than about 38 significant digits loses the rest, with no error. Keep such a value, such as a large identifier, as
  a JSON string. A `VARCHAR2` or `CLOB` column checked with `IS JSON` keeps the text as written.
- **On the way in,** a `Map` with `String` keys, a `List`, a `CharSequence`, a `Boolean`, a finite number and `null`
  go as they are, at any depth. Anything else, such as a `LocalDate`, is refused before the call, naming where it is,
  as in `$.items[0].when`.
- **A document that does not fit the declared type is refused,** naming what it is: an array read as a `Map`, a
  number read as a `List`, or a JSON string read as anything but `String`, whose text keeps its quotes.
- **Only `Map<String, Object>` and `List<Object>`,** or their wildcards, describe a document. A `Map<String, String>`,
  a `List<String>`, or a `HashMap` is refused before the call, and in a cursor's record, before the row is read.
- **A number beyond the range of `NUMBER`,** about `1e-130` to `1e126`, is refused before the call, in a text or in a
  `Map`. Stored in the database, as 23ai allows, it is read as a `String`, and refused as a `Map`.
- **Not supported, refused before the call:** a collection of `JSON` and a RECORD with a `JSON` field, which no
  driver can describe, and a `%ROWTYPE` of a table with a `JSON` column: read such rows through a cursor. An OBJECT
  cannot have a `JSON` attribute: Oracle itself refuses it. Two versions of a routine, one taking `JSON` and one
  `VARCHAR2`, both fit a `String`, so a method that calls them is refused as ambiguous: declare
  [`PlsqlJson`](#as-a-plsqljson), which picks `JSON`, or call the one you want through an
  [anonymous block](anonymous-blocks.md).

### Dates inside a document

JSON has no date type, so the format is yours, and Oracle reads ISO 8601. Write the seconds: `toString()` leaves them
out at a whole minute, as in `2026-11-24T10:15`, which 23ai reads and 21c refuses with `ORA-40688`:

<!-- snippet: types/json-date -->
```java
// with the seconds, which toString() leaves out at a whole minute, and Oracle 21c then refuses
order.put("when", when.format(DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss")));
```

In PL/SQL, read it with `JSON_VALUE(doc, '$.when' RETURNING DATE PRESERVE TIME ERROR ON ERROR)`:

- **`RETURNING DATE` alone drops the time,** and `PRESERVE TIME` keeps it.
- **Without `ERROR ON ERROR`,** a text Oracle cannot read becomes `NULL`, with no error, as it does with
  `JSON_OBJECT_T`'s `get_date`.
- **An offset, as in `-03:00`,** is kept by `RETURNING TIMESTAMP WITH TIME ZONE`, and converted to UTC by
  `TIMESTAMP` and `DATE`.
- **A year before 1 is read a year later,** with no error, since Java's ISO numbering has a year 0 and Oracle's
  has none: keep such a date out of a document, or write its year yourself.

A date stored in the document by the database, as `JSON_OBJECT('when' VALUE SYSDATE RETURNING JSON)` does, comes
back in a `Map` as a `String` Oracle wrote, the same on every session and with every driver:

- **a `DATE` with its time,** as `"2026-11-28T13:45:07"`, and midnight as `"2026-11-28T00:00:00"`;
- **a `TIMESTAMP` with its fraction,** as `"2026-11-28T13:45:07.123456"`;
- **a `TIMESTAMP WITH TIME ZONE` in UTC,** as `"2026-11-28T16:45:07.000000Z"`: the offset and the region are not kept
  in the document;
- **an interval not at all:** `JSON_OBJECT` writes it as `null`, with no error. Write it in PL/SQL as text, with
  `TO_CHAR`, if the document needs it.

Support for `java.time` values is [#153](https://github.com/rponte/penitent/issues/153).

### With driver 19

Driver 19 does not know the `JSON` type, so Penitent converts the text in the database, where the driver sees only
text: a `JSON` parameter goes as `JSON(?)`, and a `JSON` return value comes back through
`JSON_SERIALIZE(... RETURNING CLOB)`, which the call log shows. That works for a document of any size, by position
and by name, and with a `Map` or a `List` too. Drivers 21 and later bind the type itself, everywhere.

- **An `OUT` or an `IN OUT`** needs a bind of the JSON type itself, which driver 19 cannot make, so Penitent calls the
  routine inside an anonymous block, with a `JSON` variable: `JSON(?)` sets it before the call, for an `IN OUT`, and
  `JSON_SERIALIZE(... RETURNING CLOB)` hands it back after it, of any size. The routine runs once, the other
  arguments go as in a direct call, and the call log shows the block, one statement per line.
- **A cursor with a `JSON` column** fails inside driver 19 itself, while the call runs, before Penitent sees any
  column: Penitent discards the connection, which the failure leaves broken, and its message names the likely type,
  `JSON`, and the way around it. Convert the column in the query, with `JSON_SERIALIZE(doc RETURNING CLOB)`, or use
  driver 21 or later.
- **For a conversion of your own,** call the routine through an [anonymous block](anonymous-blocks.md), with
  `JSON(...)` and `JSON_SERIALIZE` where you want them:

  <!-- snippet: types/json-block -->
  ```java
  interface JsonThroughBlocks {

      // IN: the text becomes JSON in the database, with JSON(...)
      @PlsqlBlock("begin :result := fixture_json.length_of(JSON(:doc)); end;")
      BigDecimal lengthOf(String doc);

      // return value: the JSON becomes text in the database, with JSON_SERIALIZE, of any size as a CLOB
      @PlsqlBlock(value = "begin :result := JSON_SERIALIZE(fixture_json.echo(JSON(:doc)) RETURNING CLOB); end;",
              resultType = "CLOB")
      String echo(String doc);

      // OUT: into a JSON variable of the block, then as text
      @PlsqlBlock("""
              declare
                  v_doc JSON;
              begin
                  fixture_json.out_doc(v_doc);
                  :result := JSON_SERIALIZE(v_doc RETURNING CLOB);
              end;
              """)
      String outDoc();
  }
  ```

  It works with every driver, and a document of any size goes in. A block's `:result` is a `VARCHAR2` unless it
  declares another type, so a document above 32,767 bytes comes back only as a `CLOB`, with `resultType = "CLOB"`,
  as `echo` declares it; without it, it fails with `ORA-06502`
  ([A scalar's Oracle type](anonymous-blocks.md#a-scalars-oracle-type)).

### Moving between drivers and databases

Who parses a JSON text you send depends on the driver: drivers 21 and later parse it themselves, to bind the `JSON`
type, and with driver 19 the database parses it, in `JSON(?)`, and that one is lax by default. So Penitent checks the
text first, the same way with every driver, and refuses before the call, with a `PlsqlMappingException` that says
what and where ([#140](https://github.com/rponte/penitent/issues/140)):

| Case | The message, after the parameter's name |
|---|---|
| Text that is not JSON, by the JSON specification: a leading zero, single quotes, a trailing comma, `True`, `NaN`, a comment, a raw tab in a string, a byte order mark | `the text is not JSON: Unexpected character 'b' at line 1, column 2`, the driver's parser's first sentence, the same in drivers 19, 21 and 23 |
| An empty or a blank text | `the text is empty, which is not JSON: send null for SQL NULL` |
| A key twice in the same object | `$.o has the key "a" twice, and the keys of a JSON object are unique` |
| A number beyond `NUMBER`'s range, which the type stores numbers as | `$.big is 1E+200, beyond the range of Oracle's NUMBER, …: keep such a number as a JSON string` |
| A lone UTF-16 surrogate, such as `\uD800` | `$.s holds a lone UTF-16 surrogate, \uD800, which is no character, and which the driver would store as '?': …` |

Without this check, each driver refused such a text with an error of its own, and with driver 19 the database took
much of it, and corrected it silently: `{"n":01}` became `{"n":1}`, `{'a':1}` became `{"a":1}`, `NaN` became the
string `"Nan"` on 23ai, an empty string became `NULL`, and `1e-200` became `0` on 21c.

**What still depends on the driver and the database** are the limits of the `JSON` type's binary form, which each of
them sets by version. Penitent writes no such limit of its own, so a newer driver or database that raises one just
works. A `@PlsqlBlock`'s parameter is refused as a routine's is
([#600](https://github.com/rponte/penitent/issues/600)):

| Case | Driver 23 | Driver 21 | Driver 19, on 23ai | Driver 19, on 21c |
|---|---|---|---|---|
| A key of 300 bytes | taken | `PlsqlMappingException`: the driver's 256 bytes | taken | `PlsqlRoutineRaisedException`, `ORA-40476` |
| A key of 70,000 bytes | `PlsqlMappingException`: the driver's 65,535 bytes | `PlsqlMappingException`: 256 bytes | `PlsqlRoutineRaisedException`, `ORA-40476` | the same |
| 10,000 levels of nesting | taken | `PlsqlMappingException`: the driver fails | `PlsqlRoutineRaisedException`, `ORA-40475` | the same |
| A number beyond `NUMBER`'s range stored in the database, read as a `String` | `1.0E200` | `1.0E200` | `1E+200` | — |
| `OUT`, `IN OUT` | supported | supported | supported, through an anonymous block: see [With driver 19](#with-driver-19) | the same |
| A cursor's `JSON` column | supported | supported | not supported: see [With driver 19](#with-driver-19) | the same |

With drivers 21 and 23, the driver refuses such a text while binding it, and Penitent passes on its message. With
driver 19, the database refuses it in `JSON(?)`, and the error arrives as the routine's, though the routine never
ran. Everything else that comes back is the same everywhere: the text and the `Map` of a document, with its numbers,
dates, timestamps, `RAW` values and escapes, measured on 23ai and 21c with drivers 19, 21 and 23. So:

- **Keep keys short, and nesting shallow,** if more than one driver or database version may run your code.
- **In a cursor, `JSON_SERIALIZE(doc RETURNING CLOB)` in the query** works with every driver.
- **Run your tests with the driver and the database version of production.**

## Composite types

Oracle has three ways to group values under one name, and Penitent maps all of them to a Java `record` or a JavaBean,
attribute by attribute:

| Oracle | What it is | Declared with |
|---|---|---|
| [OBJECT type](#object) | a type of the schema, with named attributes and, optionally, methods; SQL and PL/SQL both know it, and a table column can be of it | `CREATE TYPE ... AS OBJECT` |
| [`%ROWTYPE`](#rowtype) | a record with one field per column of a table, a view or a cursor, with the same names and types | `customers%ROWTYPE`, where a type is expected |
| [RECORD](#record-with-nested-types) | a type of PL/SQL only, declared in a package spec, with named fields of any type | `TYPE ... IS RECORD (...)` |

A [collection](#collections), many values of one type, maps to a `List`.

### OBJECT

An OBJECT type is Oracle's closest thing to a class: a type created in the schema, with attributes and, optionally,
member functions. Because it lives in the schema, SQL knows it as well as PL/SQL, so it can also be a column's type.
In Java, it is a `record` with the same attributes:

<!-- snippet: fixture -->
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

The record is not named after the type, and nothing in it says `POSTAL_ADDRESS_T`: the dictionary says which type
the parameter has.

### `%ROWTYPE`

`customers%ROWTYPE` is a record with one field per column of the `customers` table, with the same names and types.
It follows the table: a column added to it is a field of the record too. Routines use it to take or return a whole
row, and in Java it is a `record` with the columns you need:

<!-- snippet: fixture -->
```sql
FUNCTION find_customer(p_id NUMBER) RETURN customers%ROWTYPE;
```

<!-- snippet: types/rowtype -->
```java
public record Customer(Long id, String name, String taxId, String tier,
                       @PlsqlBoolean(trueValue = "S", falseValue = "N") boolean vip,
                       LocalDate bornOn, LocalDateTime createdAt) {
}

Customer findCustomer(long id);
```

<!-- snippet: types/rowtype-call -->
```java
customers.findCustomer(1);
// Customer[id=1, name=Ana Lima, taxId=12345678901, tier=G, vip=true, bornOn=1990-04-12, createdAt=2025-01-15T09:30]
```

A cursor's `%ROWTYPE`, `pkg.cursor_name%ROWTYPE`, maps the same way, a field per column of the cursor's query, as a
parameter, a return value, an `OUT` and an `IN OUT`. On Oracle 12.2, whose dictionary does not say which cursor such
a parameter is of, Penitent finds it by its shape among the cursors of the routine's own package, then of the
packages its spec depends on, directly or through a synonym, of another schema too, as one that takes another
package's cursor does. A cursor of a package the user cannot see is refused there, by `validate` and before the first
call.

On 12.2, a table's or a cursor's `%ROWTYPE` is found only when its types match exactly: the same precision, scale and
length, in the same length semantics. The driver passes the row by position, in the precision of the type it is bound
as, so a table or a cursor of the same columns of another precision would round a `NUMBER(10,2)`, cut a timestamp's
fraction or pad a `CHAR`, without an error. A cursor's `FLOAT` is refused there: the dictionary does not give its
precision, so a `FLOAT` of another precision could lose digits. Declare a RECORD type in the package's spec, or an
OBJECT type, for such a parameter. From 18c on, the dictionary names the table or the cursor, and none of this
applies.

### RECORD, with nested types

A RECORD is PL/SQL's own composite: a type declared in a package spec, with named fields of any type, objects and
collections included. Unlike an OBJECT type, it exists only in PL/SQL, so SQL and a table cannot use it. Penitent
maps it the same way, and attributes that are themselves composites or collections work too, at any depth:

<!-- snippet: fixture -->
```sql
TYPE summary_rec IS RECORD (
    customer_id NUMBER,
    name        VARCHAR2(100),
    address     postal_address_t,
    tags        tag_list_t
);

FUNCTION summary(p_id NUMBER) RETURN summary_rec;
```

<!-- snippet: types/record -->
```java
public record CustomerSummary(Long customerId, String name, Address address, List<String> tags) {
}

CustomerSummary summary(long id);
```

A field may also be a table's or a view's `%ROWTYPE`, as `item orders%ROWTYPE`, read as the table's columns, as a
`%ROWTYPE` parameter is: a nested Java record with a property per column. A field of a cursor's `%ROWTYPE`
(`pkg.cursor_name%ROWTYPE`) is read as the cursor's columns, as a parameter of one is. On Oracle 12.2, whose
dictionary names a cursor's columns `ATTR_1`, `ATTR_2`..., their names come from a routine of the package that takes
or returns the RECORD; a RECORD that only a block names is refused there, by `validate` and before the first call:
declare the field as a RECORD of the package, or as a table's `%ROWTYPE`.

### How attributes are matched

- **By name, never by position.** Each Oracle attribute goes to the Java property with the same name, by the
  camelCase → SNAKE_CASE convention (`zipCode` is `ZIP_CODE`), whatever the order of the fields. Matching by
  position would silently swap two attributes of the same type.
- **Other names:** `@PlsqlAttr("POSTAL_CODE")` on a component or property gives the Oracle name. It accepts more
  than one name, for a Java type that shows up with different spellings, such as a RECORD field and a cursor column.
- **Every Oracle attribute needs a property, and every property its attribute.** A missing property is an error,
  since the attribute's value would be lost:

  <!-- snippet: missing-attribute -->
  ```text
  normalizeAddress(Address): Address does not cover attribute(s) of POSTAL_ADDRESS_T: [ZIP_CODE VARCHAR2]. Available properties: [STREET, CITY]. Use @PlsqlAttr to declare the name, or @PlsqlIgnoreAttributes on the class for an attribute it does not map.
  ```

  And so is a property that no attribute has, as after the attribute was dropped or renamed in the database:
  reading, it would come back `null` as if the database had sent one, and writing, its value would be dropped. A
  property of the application's own, a derived getter or a field it keeps for itself, is marked `@PlsqlTransient`,
  and Penitent neither reads nor writes it: a bean keeps its initial value, a record's component gets `null`, or a
  primitive's default. On a block's parameter, it leaves out one the block does not use, as
  [Anonymous blocks](anonymous-blocks.md#a-parameter-the-block-does-not-use) has it.

  <!-- snippet: types/transient -->
  ```java
  record Labeled(String street, String city, String zipCode, @PlsqlTransient String label) { }
  ```

- **All the way down, on the first call.** These rules hold for each nested type and each collection's element, and
  are checked on the method's first call, whatever the values, as [validation](validation.md) checks them: a nested
  class that does not fit is refused then, even while its value is `null`, not on the first row that brings one.
- **JavaBeans** need a no-argument constructor and setters to be read. Inherited properties count. A `boolean` or
  `Boolean` property can be read through `isX()` as well as `getX()`. `@PlsqlBoolean` and `@PlsqlAttr` go on the
  field, preferably, or on the getter or the setter, a superclass's too: **in one place only**. The same annotation in
  two places, even agreeing, is an error, and so is an annotated field that no getter reads by its name, as a field
  `rua` behind `getStreet()`: Penitent finds a property's field by the property's name, and would ignore the
  annotation. Values are always read and written through the getter and the setter, never through the field.

  With both `isX()` and `getX()`, the two may answer differently, as a `boolean` and a `Boolean` that is `null`, so
  the library does not pick one: mark the one that does not map `@PlsqlTransient`, as Hibernate has it, and the other
  one maps the property, with the field's and the setter's annotations; the setter must take that reader's type.
  Neither marked, the class is refused. Both marked, or the mark on the field or on the setter, the whole property is
  the application's own.

  <!-- snippet: types/twin-readers -->
  ```java
  public class CustomerStatus {
      private Boolean active;

      @PlsqlTransient // a convenience of the application's: getActive() maps ACTIVE, null included
      public boolean isActive() { return Boolean.TRUE.equals(active); }

      public Boolean getActive() { return active; }

      public void setActive(Boolean active) { this.active = active; }
  }
  ```

- **Inheritance:** an OBJECT type created `UNDER` another works too.
- **`null`:** a whole OBJECT can be `null`. A RECORD cannot be null in PL/SQL, so it comes back with null fields.
  A RECORD or `%ROWTYPE` field, or a RECORD element of a collection, that is `null` in Java goes as a RECORD of `NULL`
  fields, at any depth, which is what PL/SQL makes of `NULL` assigned to a record. So the routine can write into it
  field by field, and it comes back, as a RECORD of null fields when nothing was written, not as `null`. An OBJECT or
  a collection field stays `null`. An application that means "absent" by `null` can turn an empty one back into
  `null` in the record's compact constructor.
- **A `NOT NULL` field** of a RECORD, written so, of a `NOT NULL` subtype or anchored to a `NOT NULL` item, is refused
  `null` before the call, naming the field and the property, and so is a RECORD sent `null` as a whole that has one
  ([#436](https://github.com/rponte/penitent/issues/436)): a routine may read such a field as if it were not NULL.
  Give it a value, such as the one the record starts with in PL/SQL, or turn
  [`CHECK_NOT_NULL_RECORD_FIELDS`](settings.md#features) off to send it as PL/SQL would, at that risk.
  [Compatibility](compatibility.md#a-null-in-a-records-not-null-field-refused) has the measures and the ways out.
- **A type named through a synonym,** public or private, as a routine names another schema's types, or Oracle's own,
  as `dbms_aq.message_properties_t`, is the type behind the synonym: for a parameter, a return value, an attribute,
  a field and an element, in a call, in `validate` and in a stub
  ([#287](https://github.com/rponte/penitent/issues/287)).
- **`@PlsqlType("POSTAL_ADDRESS_T")`** on the class is optional for a routine, and must agree with the dictionary if
  present. It is required in an [anonymous block](anonymous-blocks.md), which has no signature in the dictionary,
  and it breaks a tie between two overloads that take different OBJECT types. The name is resolved as PL/SQL
  resolves it, from the session's schema, so any name of the type agrees with it
  ([#313](https://github.com/rponte/penitent/issues/313)):

  - a private or a public synonym;
  - the type with its schema, as `OTHER.POSTAL_ADDRESS_T`, a package's record as `OTHER.PKG.RECORD_T`, or a table's
    row as `OTHER.CUSTOMERS%ROWTYPE`.

  A name of another type, or of nothing, is refused, naming both sides.

### A RECORD's NOT NULL field

A RECORD's field that PL/SQL declares `NOT NULL` takes no `null` from Java: a routine may read such a field as if it
were not NULL, which Oracle 12.2 and 19c do by default. Penitent refuses it before the call, naming the field and the
property ([#436](https://github.com/rponte/penitent/issues/436)):

<!-- snippet: fixture -->
```sql
TYPE parcel_t IS RECORD (code VARCHAR2(10), weight NUMBER NOT NULL := 0);
```

<!-- snippet: not-null-field -->
```text
weigh(Parcel): WEIGHT of SHOP.PARCELS_PKG.PARCEL_T is NOT NULL in PL/SQL, and Parcel.weight is null: Penitent would send NULL there. PL/SQL itself refuses a NULL in such a field, at compile time, and a routine may read such a field as if it were not NULL, IS NULL giving false and NVL giving NULL: Oracle 12.2 and 19c do so by default, and 21c and later in a routine compiled at PLSQL_OPTIMIZE_LEVEL 1. Give it a value, the initial value the type declares if the routine expects no other; or turn PlsqlFeature.CHECK_NOT_NULL_RECORD_FIELDS off, to send the NULL at that risk
```

Give it a value: `new Parcel("P1", BigDecimal.ZERO)`, the one the type starts with. For
`DBMS_AQ.MESSAGE_PROPERTIES_T`, `DELAY` 0, `EXPIRATION` -1 and `DELIVERY_MODE` 1. An application that lives with the
risk turns the check off ([#483](https://github.com/rponte/penitent/issues/483)), in Java:

<!-- snippet: types/not-null-switch -->
```java
Parcels atRisk = PlsqlPackages.create(Parcels.class, dataSource,
        PlsqlSettings.defaults().withFeature(PlsqlFeature.CHECK_NOT_NULL_RECORD_FIELDS, false));
```

Or with Spring Boot, in [Settings](settings.md#features):

<!-- snippet: untested -->
```yaml
penitent:
  features:
    check-not-null-record-fields: false
```

### A RECORD the database cannot describe

A RECORD with a field of an integer subtype with a `RANGE`, as `NATURAL`, `POSITIVE` or `SIGNTYPE`, cannot be sent
nor read: the database does not describe it to the driver, `ORA-17060`
([#478](https://github.com/rponte/penitent/issues/478)). Penitent refuses it before the call, and so a routine that
returns one never runs:

<!-- snippet: fixture -->
```sql
TYPE box_t IS RECORD (code VARCHAR2(10), items NATURAL);
TYPE counted_box_t IS RECORD (code VARCHAR2(10), items PLS_INTEGER);
```

<!-- snippet: record-range-field -->
```text
boxOf(String): SHOP.PARCELS_PKG.BOX_T cannot be sent nor read (ORA-17060): its field ITEMS is of an integer subtype with a RANGE, such as NATURAL, POSITIVE or SIGNTYPE, and the database cannot describe such a RECORD to the driver. Declare ITEMS PLS_INTEGER, or build the record in a @PlsqlBlock from scalars, as in declare r PARCELS_PKG.BOX_T; begin r.ITEMS := :items; ... end;
```

`COUNTED_BOX_T`, the same record with `items PLS_INTEGER`, is read as any other.

### Attributes the class does not map

A legacy type is often wider than what the application uses: a table of fifty columns, or an attribute of a type
Penitent does not map, as an `XMLTYPE` or a `REF`. Rather than a property declared only to pass `null`, name those
attributes on the class, as Oracle names them, with `@PlsqlIgnoreAttributes`:

<!-- snippet: types/ignore-attributes -->
```java
@PlsqlIgnoreAttributes("ZIP_CODE")
public record CityAddress(String street, String city) {
}
```

What it does depends on the direction:

| The value is | What happens to `ZIP_CODE` |
|---|---|
| **read**: a return value, an `OUT`, an element read | skipped: it is neither read nor checked, whatever its type, but an `XMLTYPE` (see below) |
| **written**: an `IN`, an `IN OUT`, an element sent | **refused**, since Penitent would have to send `NULL` in it |

Writing is refused because the `NULL` is not harmless: a routine that writes from the value, as
`UPDATE customers SET ROW = p_customer`, would empty the column, and nothing would say so. The call fails before it
runs:

<!-- snippet: ignored-attribute-sent -->
```text
normalizeCity(CityAddress): CityAddress ignores ZIP_CODE of POSTAL_ADDRESS_T, with @PlsqlIgnoreAttributes, so it can be read, but not sent: Penitent would have to send NULL there, and a routine that writes from the value, as UPDATE ... SET ROW, would empty it, without a word. If the routines that receive it expect NULL there, declare @PlsqlIgnoreAttributes(value = { "ZIP_CODE" }, writesNull = true)
```

When the routines that receive it expect `NULL` there, say so, and the value is sent with `NULL` in `ZIP_CODE`:

<!-- snippet: types/ignore-attributes-writes-null -->
```java
@PlsqlIgnoreAttributes(value = "ZIP_CODE", writesNull = true)
public record CityAddressToSend(String street, String city) {
}
```

`validate` says the same as the call: it refuses a method that sends such a class without `writesNull`, at any depth,
and passes one that only reads it.

`writesNull` does not cover a RECORD's `NOT NULL` field: the NULL would go on every call, which PL/SQL refuses to
write there, so such a class is refused by the call and by `validate` all the same, unless
`CHECK_NOT_NULL_RECORD_FIELDS` is off
([#436](https://github.com/rponte/penitent/issues/436)). Map the field, with the value the record starts with, or
build the record in a [`@PlsqlBlock`](anonymous-blocks.md), where it starts at its initial values.

A few rules keep it unambiguous:

- **A name the type does not have is tolerated**, and logged once as a warning. A release ready for an attribute
  before the schema adds it declares it so, as [Deploying](deploying.md#without-downtime) shows for a change without downtime; or the
  name was left behind after the attribute was dropped, and can go. A misspelled name leaves the real attribute
  without a property, which is refused as any other.
- **An attribute both ignored and mapped by a property is refused**: one of the two is a mistake.
- **Its effect is the class's own**, wherever it is used: a nested type, a collection's element, a block's
  `@PlsqlType`. A class nested in another one that is sent is sent too.

`@PlsqlIgnoreAttributes` speaks of the database's attributes. Its counterpart for a Java property the database does
not have is `@PlsqlTransient`, [above](#how-attributes-are-matched).

## Collections

A collection holds many values of one type, as a Java list does. Oracle has three kinds:

| Oracle | What it is | Declared with |
|---|---|---|
| nested table | a list with no fixed size, and the most common kind | `TYPE ... AS TABLE OF ...` |
| `VARRAY` | a list with a maximum size, given when the type is declared | `TYPE ... AS VARRAY(10) OF ...` |
| `INDEX BY` table | an associative array, keyed by a number or a text, of PL/SQL only | `TYPE ... IS TABLE OF ... INDEX BY PLS_INTEGER` |

A nested table or a `VARRAY`, declared in the schema or in a package spec, maps to a `List<T>`. The element can be a
scalar, a composite or another collection:

<!-- snippet: fixture -->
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

- **As a parameter:** `List<T>`, `Set<T>`, `T[]` or a primitive array.
- **As a return value:** `List<T>`, or `Optional<List<T>>`. A `NULL` collection is `null`, an empty one an empty
  list: see [NULL and an empty collection](#null-and-an-empty-collection).
- **Collections of collections:** `List<List<T>>`, or `T[][]` as a parameter, at any depth; also as an attribute of
  an OBJECT, a field of a RECORD or a column of a `%ROWTYPE`, where `T[][]` is read too
  ([#612](https://github.com/rponte/penitent/issues/612)).
- **`INDEX BY PLS_INTEGER` tables** are read into a `List<T>`, in index order, the indexes lost, or into a `Map<Integer,
  V>` with them, in their order ([#227](https://github.com/rponte/penitent/issues/227)): a `LinkedHashMap`, or a
  `TreeMap` for a `SortedMap`. Sent as an `IN` or an `IN OUT`, a `Map` goes at its keys, and a `List<T>` or an array
  from index 1, as a `TABLE OF` is numbered; `null` as an empty one, since an `INDEX BY` is never `NULL` in PL/SQL. The
  driver carries the keys, read and sent through a `Map` ([#643](https://github.com/rponte/penitent/issues/643)). One of
  `DATE` or `TIMESTAMP` is read into a `java.sql.Timestamp`: a `LocalDateTime`, a `LocalDate`, a `String` and a
  `java.sql.Date` are refused, by `validate` and before the call. The driver gives the first two as `null` there, and
  the other two only through the JVM's time zone ([#639](https://github.com/rponte/penitent/issues/639)). A
  RECORD's `INDEX BY` field is read and sent the same way, a `null` one as an empty one; a
  [block](anonymous-blocks.md) reads one into a `List` and sends none. See the
  [roadmap](roadmap.md#index-by-varchar2-of-composites).
- **`INDEX BY VARCHAR2` tables** of a scalar are read and sent as a `Map<String, V>`
  ([#227](https://github.com/rponte/penitent/issues/227)), in Oracle's order of the keys, or sorted for a
  `SortedMap`, as a return value, an `OUT`, an `IN` and an `IN OUT`, never as a `List`, which would drop the keys. No
  driver binds one, so Penitent calls the routine from an anonymous block that fills it from two `DBMS_SQL` tables, one
  of the keys and one of the values. A key is refused before the routine runs if it is `null`, longer than the
  `INDEX BY` declares, or beyond the database's character set, and so are keys the session's `NLS_COMP` and
  `NLS_SORT` make one. One of a RECORD, an OBJECT, a `%ROWTYPE` or a collection is refused so far, as is a RECORD's
  `INDEX BY VARCHAR2` field and one in a block.

### An `INDEX BY` with its keys

An `INDEX BY` keeps its data in its keys, which a `List` would drop: declare a `Map`, `Integer` keys for an
`INDEX BY PLS_INTEGER` and `String` keys for an `INDEX BY VARCHAR2`
([#227](https://github.com/rponte/penitent/issues/227)). This `Map<String, V>` is the collection's, which the
dictionary types: it is not a [JSON document](#as-a-map-or-a-list), whose `Map` is only `Map<String, Object>`.

<!-- snippet: fixture -->
```sql
TYPE quantity_by_id_t IS TABLE OF NUMBER INDEX BY PLS_INTEGER;
TYPE quantity_by_uf_t IS TABLE OF NUMBER INDEX BY VARCHAR2(2);

FUNCTION quantities_by_id RETURN quantity_by_id_t;
FUNCTION total_by_id(p_quantities quantity_by_id_t) RETURN NUMBER;
FUNCTION quantities_by_uf RETURN quantity_by_uf_t;
FUNCTION total_by_uf(p_quantities quantity_by_uf_t) RETURN NUMBER;
```

<!-- snippet: types/index-by-methods -->
```java
Map<Integer, BigDecimal> quantitiesById();                   // QUANTITY_BY_ID_T, INDEX BY PLS_INTEGER

BigDecimal totalById(Map<Integer, BigDecimal> quantities);

Map<String, BigDecimal> quantitiesByUf();                    // QUANTITY_BY_UF_T, INDEX BY VARCHAR2(2)

BigDecimal totalByUf(Map<String, BigDecimal> quantities);
```

<!-- snippet: types/index-by-calls -->
```java
Map<Integer, BigDecimal> byId = stock.quantitiesById();       // {7=3, 42=10}, in the order of its keys
BigDecimal total = stock.totalById(Map.of(7, ONE, -3, TEN));  // sparse and negative keys, sent as they are
Map<String, BigDecimal> byUf = stock.quantitiesByUf();       // {AC=3, SP=9}, in Oracle's order of its keys
```

A key the `INDEX BY` cannot hold is refused before the routine runs, naming the parameter. A `null` one:

<!-- snippet: index-by-null-key -->
```text
totalByUf(Map): P_QUANTITIES of SHOP.STOCK_PKG.TOTAL_BY_UF: it is SHOP.STOCK_PKG.QUANTITY_BY_UF_T, INDEX BY VARCHAR2(2), and the Map has a null key, which it cannot hold: give each value a String key
```

So is a key longer than the `INDEX BY VARCHAR2` declares, one the database's character set cannot hold, and two keys
the session's `NLS_COMP` and `NLS_SORT` make one, which PL/SQL would keep as a single entry.

### A collection of collections as an attribute

An OBJECT's attribute, a RECORD's field or a `%ROWTYPE`'s column may hold a collection of collections, read and sent
as a `List<List<T>>` at any depth ([#612](https://github.com/rponte/penitent/issues/612)):

<!-- snippet: fixture -->
```sql
CREATE TYPE SHELF_ROW_T AS TABLE OF VARCHAR2(20);
CREATE TYPE SHELF_ROWS_T AS TABLE OF SHELF_ROW_T;
CREATE TYPE SHELF_T AS OBJECT (label VARCHAR2(20), shelf_rows SHELF_ROWS_T);
```

<!-- snippet: types/collection-of-collections-attribute -->
```java
@PlsqlType("SHELF_T")
record Shelf(String label, List<List<String>> shelfRows) {   // SHELF_ROWS_T, a TABLE OF SHELF_ROW_T
}

Shelf echoShelf(Shelf shelf);
```

A converter of the innermost elements, as of `List<List<TaxId>>`, is refused: declare `List<List<String>>`, and
convert in your code ([Converters](converters.md#scalar-values-only)).

### A collection of an evolved type

A type changed by `ALTER TYPE`, as an attribute added, keeps a version of itself for each change. The Oracle driver
cannot describe a collection declared in a package whose element is such a type, nor a schema collection evolved with
it by `CASCADE`: it fails with `ORA-01427` whether the collection is sent or read, empty too
([#653](https://github.com/rponte/penitent/issues/653)). Penitent refuses it before the call, by `validate` too:

<!-- snippet: fixture -->
```sql
CREATE TYPE RECIPIENT_T AS OBJECT (name VARCHAR2(30));
ALTER TYPE RECIPIENT_T ADD ATTRIBUTE (address VARCHAR2(100)) CASCADE;

TYPE recipients_t IS TABLE OF RECIPIENT_T INDEX BY PLS_INTEGER;
TYPE notice_t IS RECORD (subject VARCHAR2(60), recipients recipients_t);
```

<!-- snippet: evolved-collection -->
```text
sent(Notice): RECIPIENTS of SHOP.NOTICES_PKG.NOTICE_T: SHOP.NOTICES_PKG.RECIPIENTS_T, a collection declared in a package, of SHOP.RECIPIENT_T, cannot be sent nor read: the driver describes such a collection through the database's DBMS_PICKLER, which fails with ORA-01427 when the element is a type evolved by ALTER TYPE, of which the database keeps a version for each change. Take a schema collection of the same element in a routine of the application, CREATE TYPE ... AS TABLE OF the element, and fill this one from it in PL/SQL; or, if it is a field the call does not need, leave it out of the Java type with @PlsqlIgnoreAttributes
```

A field the call does not need is left out, and the call goes. Oracle's own `DBMS_AQ.MESSAGE_PROPERTIES_T` has such a
field, `RECIPIENT_LIST`, of `SYS.AQ$_AGENT`, which Oracle evolved:

<!-- snippet: types/evolved-collection-ignored -->
```java
@PlsqlIgnoreAttributes(value = "RECIPIENTS", writesNull = true)
record Subject(String subject) {
}

String sent(Subject notice);
```

To send it, take a schema collection of the same element in a package of the application, and fill the field from it
in PL/SQL, as the demo's `ORDER_NOTICES_PKG` does with `SYS.AQ$_RECIPIENTS`.

### NULL and an empty collection

To Oracle, a `NULL` collection and an empty one are two different values, and PL/SQL code often tells them apart:
`NULL` as "not given", empty as "given, and none".

| In PL/SQL | `NULL` collection | empty collection, `tag_list_t()` |
|---|---|---|
| `p_tags IS NULL` | true | false |
| `p_tags.COUNT` | fails, `ORA-06531: Reference to uninitialized collection` | `0` |
| `p_tags.EXTEND` | fails, `ORA-06531` | adds an element |

So Penitent keeps them apart, on every path, both ways ([#213](https://github.com/rponte/penitent/issues/213)):

| Where | `NULL` | empty |
|---|---|---|
| read: a return value, an `OUT`, an `IN OUT`, a block's `:result`, an attribute, a field, a `%ROWTYPE`'s column, an element of a collection of collections | `null` | an empty list |
| read: `Optional<List<T>>`, as a return value or a block's `:result` | `Optional.empty()` | `Optional.of(List.of())` |
| sent: `null` and an empty list or array | `NULL` | an empty collection |

An `INDEX BY` table is never `NULL` in Oracle: one left alone comes back as an empty list.

<!-- snippet: fixture -->
```sql
FUNCTION tags_of(p_id NUMBER) RETURN TAG_LIST_T;              -- 1: ('vip'), 2: an empty list, 3: NULL
FUNCTION tags_given(p_tags TAG_LIST_T) RETURN VARCHAR2;        -- 'NULL', or 'COUNT=n'
```

<!-- snippet: types/null-collection-methods -->
```java
List<String> tagsOf(long id);

@PlsqlRoutine("TAGS_OF")
Optional<List<String>> tagsIfAny(long id);

default List<String> tagsOrNone(long id) {
    return tagsIfAny(id).orElse(List.of());
}

String tagsGiven(List<String> tags);
```

<!-- snippet: types/null-collection-calls -->
```java
tags.tagsOf(1);              // [vip]
tags.tagsOf(2);              // []
tags.tagsOf(3);              // null: the collection is NULL
tags.tagsIfAny(3);           // Optional.empty
tags.tagsIfAny(2);           // Optional[[]]
tags.tagsOrNone(3);          // []
tags.tagsGiven(null);        // NULL
tags.tagsGiven(List.of());   // COUNT=0
```

**To have an empty list where the database has `NULL`,** say so where you read it:

- **A return value:** declare `Optional<List<T>>` and take `.orElse(List.of())`, or keep it in a `default` method
  of the interface, as `tagsOrNone` above.
- **An `OUT` or an `IN OUT`:** a `PlsqlOut` holds `null` for `NULL`; take `.orElse(List.of())`, or its other
  [helpers](routines.md#when-the-out-is-null). An `Optional` inside a `PlsqlOut` is refused, `Optional` being a
  return type only.
- **A record's component,** an OBJECT's attribute, a RECORD's field or a `%ROWTYPE`'s column: in the record's
  compact constructor, which Penitent calls to build it.
- **A JavaBean's property:** in its setter, `this.tags = tags == null ? List.of() : tags`.

<!-- snippet: types/null-collection-record -->
```java
public record CustomerTags(Long customerId, List<String> tags) {
    public CustomerTags {
        tags = tags == null ? List.of() : tags;   // a NULL collection read as an empty list
    }
}

CustomerTags cardOf(long id);
```

**Mind what it sends back:** the empty list goes to the database as an empty collection, no longer `NULL`, and the
routine takes its `COUNT = 0` branch, not its `IS NULL` one:

<!-- snippet: types/null-collection-record-calls -->
```java
tags.cardOf(3).tags();                     // []: the record's constructor made it empty
tags.tagsGiven(tags.cardOf(3).tags());     // COUNT=0: sent back as an empty collection, not NULL
```

A converter does not help here: it applies to a collection's elements, and a whole `NULL` collection does not go
through it.

## Cursors

A `SYS_REFCURSOR`, or a strongly typed `REF CURSOR`, returned by a routine is read whole into a `List<T>`. Each row
becomes a `record` or a JavaBean, matched by column name as for a composite:

<!-- snippet: fixture -->
```sql
FUNCTION orders_of(p_customer_id NUMBER) RETURN SYS_REFCURSOR;
-- OPEN l_cursor FOR SELECT id, total, status FROM orders WHERE customer_id = p_customer_id ORDER BY id;
```

<!-- snippet: types/cursor -->
```java
public enum OrderStatus { OPEN, CANCELLED }

public record OrderRow(Long id, BigDecimal total, OrderStatus status) {
}

List<OrderRow> ordersOf(long customerId);
```

<!-- snippet: types/cursor-call -->
```java
customers.ordersOf(201);
// [OrderRow[id=1, total=100, status=OPEN], OrderRow[id=2, total=40, status=CANCELLED]]
```

The `status` column holds `'OPEN'` and `'CANCELLED'`, so the enum is read by its `name()`. For a code that is not the
constant's name, see [enums by code](converters.md#enums-by-code).

- **Columns without a property are ignored,** since a query often returns more than one screen needs. A row type
  with no column in common with the cursor is an error, and so is a property that no column has, which would come
  back `null` as if read: mark it `@PlsqlTransient` if it is the application's own.
- **A single-column cursor** can be read into a list of a scalar, as in `List<String> names()`.
- **An OBJECT column** can be read into a composite property.
- **A collection column,** a nested table or a `VARRAY`, is not read yet
  ([#408](https://github.com/rponte/penitent/issues/408)), and is refused before any row: select its elements as rows
  of their own, with `TABLE()` and their parent's key, or return it inside an OBJECT column, whose attributes may be
  collections.
- **An `OUT` cursor** is a `PlsqlOut<List<T>>`.
- **The cursor is read and closed during the call,** so the list does not depend on the connection.
- **A column that is itself a cursor,** from a `CURSOR(...)` expression, is read into a `List` property, and costs
  more than it looks: see [A column that is a cursor](#a-column-that-is-a-cursor).
- **A cursor is read, never sent.** A routine that takes one, `IN` or `IN OUT`, is refused before the call and by
  `validate`; a block opens the cursor for it, over a query or over a collection: see
  [A routine that takes a cursor](anonymous-blocks.md#a-routine-that-takes-a-cursor).

### A column that is a cursor

A query can return, for each row, a cursor of its child rows, as `CURSOR(SELECT ... FROM orders o WHERE
o.customer_id = c.id) AS orders`. A `List` property reads it, each child row mapped as a cursor's rows are: a `record`
or a JavaBean matched by column name, or a scalar for a one-column child
([#121](https://github.com/rponte/penitent/issues/121)):

<!-- snippet: types/nested-cursor -->
```java
public record OrderLine(Long id, BigDecimal total, String status) {
}

public record CustomerWithOrders(Long id, String name, List<OrderLine> orders) {
}

@PlsqlBlock("""
        BEGIN
          OPEN :result FOR
            SELECT c.id, c.name,
                   CURSOR(SELECT o.id, o.total, o.status
                            FROM orders o
                           WHERE o.customer_id = c.id
                           ORDER BY o.id) AS orders
              FROM customers c
             WHERE c.id BETWEEN :fromId AND :toId
             ORDER BY c.id;
        END;""")
List<CustomerWithOrders> withOrders(long fromId, long toId);
```

<!-- snippet: types/nested-cursor-call -->
```java
customers.withOrders(411, 412);
// [CustomerWithOrders[id=411, name=Carla Dias, orders=[OrderLine[id=1, total=100, status=OPEN],
//                                                      OrderLine[id=2, total=40, status=OPEN]]],
//  CustomerWithOrders[id=412, name=Davi Melo, orders=[]]]
```

- **A row without children has an empty list.** Oracle never hands a `NULL` cursor there: a `CASE`, a `DECODE` or an
  `NVL` around `CURSOR(...)` fails with `ORA-22902`.
- **A child can have a cursor column of its own,** read the same way, as `List<Order>` where each `Order` has a
  `List<Item>`.
- **Each child is read while its row is current, and closed once read,** on success and on failure.
- **Only a `List` reads it.** A property of any other type, `Object` and `ResultSet` included, is refused before any
  row is read, naming the column: Penitent never hands out the driver's cursor. A child whose rows do not fit their
  type is refused naming the parent's column and the child's, as soon as the first child is read.
- **A failure inside a child,** such as `ORA-01476` from a division in its `SELECT`, fails the call: the database
  reports it only when the child's rows are fetched.

A cursor column the row type leaves out is not read, as any other column. Read or not, it costs, because the
database opens that cursor for every row fetched:

- **Reading a child takes a round trip,** about one per row, whatever the fetch size. Measured in plain JDBC, 1,000
  rows with their children took 1,011 round trips, against 31 for the same rows as one flat cursor fetching 100 at a
  time.
- **Each one counts against the session's `OPEN_CURSORS`,** 50 by Oracle's default, until it is closed. Penitent
  closes each one as its row is read, which costs no round trip.
- **How many are open at once is about the fetch size times the cursor columns,** since each row the driver fetches
  ahead opens its own. Measured: about 13 with the default fetch size of 10, and about 102 with 100. A fetch size
  large enough against `OPEN_CURSORS`, as a pool's `defaultRowPrefetch` of 100 against 50, runs out all the same:
  Penitent then refuses the cursor, naming its cursor columns and the fetch size, rather than leaving the
  `ORA-01000` unexplained.
- **The rows come at the connection's fetch size,** 10 by default. Oracle's driver 23 tunes the fetch size up, to
  250 rows a round trip, which would open about 250 of these cursors at once; Penitent turns that tuning off for
  such a cursor only, at the fetch size it has
  ([#401](https://github.com/rponte/penitent/issues/401)). Every other cursor keeps it.

What the fetch size costs, measured with driver 23 on 26ai, the cursor opened in PL/SQL, its cursor column left out:

| Rows | Cursor | Round trips | Cursors open at most |
|---|---|---|---|
| 1,200 | without a cursor column, the driver's tuning on | 9 | — |
| 1,200 | with a cursor column, the tuning off | 122 | 13 |
| 10,000 | without a cursor column, the driver's tuning on | 44 | — |
| 10,000 | with a cursor column, the tuning off | 1,002 | 13 |

Each round trip costs the network's latency: at 1 ms, the 10,000 rows take about a second more. Against 19c, where
driver 23 did not tune the fetch size, both cursors took the same round trips. The tuning came with driver 23: with
an older driver, every cursor comes at the connection's fetch size.

So leave a cursor column out of the query when the application does not need it. When it does, a `CURSOR(...)` read
into a `List` suits a few rows, as a screen's page. For many, return the child rows from a cursor of their own, with
their parent's key, ordered by it, or aggregate them into JSON text with `JSON_ARRAYAGG`, read as a `String` or a
`PlsqlJson`: one cursor, and the driver's tuning on.

## Types Penitent does not carry

A `BFILE`, a `REF` and a `VECTOR`, as a routine's parameter or its return value, are refused by `validate` and before
the call, naming the way out ([#490](https://github.com/rponte/penitent/issues/490)). A parameter of such a type left
out of the call, with its `DEFAULT`, is not bound, and does not stop it:

<!-- snippet: fixture -->
```sql
FUNCTION photo_size(p_photo BFILE) RETURN NUMBER;
```

<!-- snippet: bfile-refused -->
```text
photoSize(byte[]): P_PHOTO of SHOP.PARCELS_PKG.PHOTO_SIZE is a BFILE, which Penitent does not carry: call the routine from a @PlsqlBlock that names the file with BFILENAME(:dir, :name) to send it, or reads it with DBMS_LOB, as in :result := pkg.routine(BFILENAME(:dir, :name))
```

A block converts it in PL/SQL, from scalars Penitent carries: `BFILENAME` for a `BFILE`, `REF(t)` and `DEREF` for a
`REF`, and `TO_VECTOR` and `FROM_VECTOR` for a `VECTOR`:

<!-- snippet: untested -->
```java
@PlsqlBlock("begin :result := parcels_pkg.photo_size(bfilename(:dir, :name)); end;")
BigDecimal photoSize(String dir, String name);
```

## XMLTYPE

Penitent does not carry Oracle's `XMLTYPE` yet ([#122](https://github.com/rponte/penitent/issues/122)). It is
refused in every place, with a `PlsqlMappingException` that names where it is and how to get the document's text
([#386](https://github.com/rponte/penitent/issues/386)):

| Where | When it is refused | The way out |
|---|---|---|
| a routine's parameter, `IN`, `OUT` or `IN OUT`, or its return value | by `validate`, and before the first call | a `CLOB` or a `VARCHAR2` in a routine of the application, or a `@PlsqlBlock` that converts |
| an OBJECT's attribute, a RECORD's field | by `validate`, and before the first call | a `CLOB` or a `VARCHAR2` in a type of the application, or `@PlsqlIgnoreAttributes` to send the value without it |
| a collection's element, `TABLE OF XMLTYPE` or an `INDEX BY` | by `validate`, and before the first call | a collection of `CLOB` or `VARCHAR2` |
| a cursor's column, of a routine or a block | before any row is read: a cursor's columns are known only once it is open | the column's text, selected as `XMLSERIALIZE(DOCUMENT doc AS CLOB) AS doc` or `t.doc.getClobVal() AS doc` |

A JSON document in Java, a `Map`, a `List` or a `PlsqlJson`, where the routine has no JSON parameter for it, is
refused as JSON, not as XML ([#437](https://github.com/rponte/penitent/issues/437)): on a database before 21c, which
has no JSON type, send it as a `PlsqlJson` to a `CLOB` or a `VARCHAR2`, as [JSON](#json) shows.

An `XMLTYPE` attribute left out with `@PlsqlIgnoreAttributes` is sent `NULL`, with `writesNull`, as any other. Read,
it is not skipped as the others are: Oracle's driver reads every attribute of the value, the ignored ones too, and
cannot read an `XMLTYPE` without Oracle's XML jars, `com.oracle.database.xml:xdb` and `xmlparserv2`, failing with
`ORA-17001`. Without them, the class is refused for reading, by `validate` and before the first call; with them, the
attribute is read by the driver and skipped.

A block converts both ways: `XMLTYPE(:doc)` makes a document of a text, and `getClobVal()` gives a document's text.

<!-- snippet: types/xmltype-block -->
```java
@PlsqlBlock("begin :result := fixture_xmltype.text_of(XMLTYPE(:doc)); end;")
String textOf(String doc);

@PlsqlBlock("begin :result := fixture_xmltype.doc().getClobVal(); end;")
String doc();
```

The block's own placeholders are its PL/SQL, which Penitent does not read for types: `:result := XMLTYPE(...)`, which
does not convert itself to text, stays Oracle's error.

Before, nothing worked, with or without Oracle's XML jars (`com.oracle.database.xml:xdb` and `xmlparserv2`):

- a scalar passed `validate` and failed in the database with `PLS-00306` or `PLS-00382`;
- an attribute, a field or an element was refused as a type that does not exist;
- a cursor's column failed with `NoClassDefFoundError`, a JVM `Error`, or, with the jars, came back as the
  `toString()` of an `oracle.xdb.XMLType`.

## Limits of Oracle's types

What Oracle cannot store is refused before the call, in Java, with one message on every driver:

- **A number beyond `NUMBER`'s range fails before the call,** with a `PlsqlMappingException` that names the value and
  where it is: a `BigDecimal`, a `BigInteger`, a `Double` or a `Float` whose magnitude is above just under `1E+126`, or
  below `1E-130` without being 0. Penitent asks the driver's own conversion, so it refuses exactly what the driver
  would, with one message on every driver instead of each driver's own. A `BINARY_DOUBLE` or a `BINARY_FLOAT`
  parameter, attribute or element holds such a value, and takes it; so does a block's bind that declares one, as
  `@PlsqlType("BINARY_DOUBLE")`, which an undeclared one, sent as a `NUMBER`, needs
  ([#602](https://github.com/rponte/penitent/issues/602)). **Digits beyond 40 are dropped, with no error,**
  as Oracle does: `12345678901234567890123456789012345678909` arrives as `…678900`.
- **Large values:** a `CLOB` above 32 KB is sent in a temporary LOB, freed when the call ends. A `Clob` or `Blob`
  read from the database is a copy in memory, so you can use it after the connection is gone.
- **A temporary LOB that a routine puts in a RECORD cannot be read**
  ([#529](https://github.com/rponte/penitent/issues/529)): Oracle frees it as it hands the RECORD or the `%ROWTYPE` to
  the driver, whatever its duration, and reading it fails with `ORA-22922`, with plain JDBC as well, on every version
  and driver. This holds for a `CLOB`, an `NCLOB` and a `BLOB` field, in a nested RECORD and in a collection inside
  the RECORD. Penitent fails after the call, naming the field and saying so. A LOB read from a table and one the
  application sent are read, as is an OBJECT's LOB attribute. Declare an OBJECT type instead of the RECORD, or hand
  the LOB back in an `OUT` of its own. Reading it from the RECORD is
  [#532](https://github.com/rponte/penitent/issues/532).
- **What a routine's parameter holds** ([#215](https://github.com/rponte/penitent/issues/215)): PL/SQL holds 32,767
  bytes in a `VARCHAR2`, a `CHAR`, a `LONG`, a `RAW` and a `LONG RAW`, a text counted in the database's character set,
  so that 16,384 characters `ã`, of two bytes each in `AL32UTF8`, are already too many; and 32,767 bytes in the
  national character set for an `NVARCHAR2` and an `NCHAR`, 16,383 characters in `AL16UTF16`, whatever they are. Up to it, an `IN`,
  an `IN OUT`, an `OUT` and a return value work; above it, an `IN` and an `IN OUT` are refused before the call, with a
  `PlsqlMappingException` that names the parameter and the size, and says to declare it a `CLOB`, a `BLOB` or an
  `NCLOB`. Penitent counts the bytes as the driver converts the text, only for a text of more than 10,922
  characters, which three bytes each could bring to the limit. A block's binds are not checked: a block may put the
  value in a `CLOB` variable.
- **`LONG` and `LONG RAW` are Oracle's legacy types** for long text and bytes, which Oracle keeps for compatibility
  and advises against: prefer a `CLOB` and a `BLOB`. They still show up in older schemas and in the dictionary, as
  `ALL_VIEWS.TEXT`. Penitent maps a `LONG` to a `String` and a `LONG RAW` to a `byte[]`, as a `VARCHAR2` and a `RAW`,
  with their limits:

  - **a cursor's column, of any size:** a `LONG` or a `LONG RAW` column of megabytes is read whole, with the columns
    after it;
  - **a parameter, a return value, an `OUT` and an `IN OUT`:** up to the 32,767 bytes PL/SQL holds, as a `VARCHAR2`
    and a `RAW`;
  - **a `LONG` field of a RECORD and element of a collection:** up to the 32,760 bytes of a PL/SQL `LONG` variable;
  - **a `LONG RAW` inside a composite:** a RECORD's field is refused both ways, and a collection's element when sent,
    before the call and by `validate`: Oracle fails reading the field with `ORA-00600`, and the driver sending either
    with `ORA-17072`, whatever the value. A collection of `LONG RAW` read works. Declare them `RAW(32767)` or `BLOB`;
  - **an OBJECT's attribute:** Oracle does not allow a `LONG` in an object type.

  A `RAW` or a `LONG RAW` declared as a `String` is refused, sent and read, on every path, before the call and by
  `validate`: Oracle reads a text as hexadecimal and gives the bytes back as hexadecimal, `"CAFE"` as two bytes, where
  you may mean the text's own. Declare a `byte[]`, and convert it as you mean it, `new String(bytes, UTF_8)` or
  `HexFormat.of().formatHex(bytes)`.

  A `RAW` and a `LONG RAW` take only a `byte[]` ([#503](https://github.com/rponte/penitent/issues/503)): any other type, an enum, a `Boolean`, a `UUID`, a number, a
  date or a `java.sql.Blob`, is refused the same way. An enum or a `Boolean` went as its text, which Oracle read as
  hexadecimal, an enum's `CAFE` as the bytes `0xCAFE`, without an error. To keep a type of yours in a `RAW`, as a
  `UUID` in a `RAW(16)`, declare a converter whose database type is `byte[]`: Penitent checks the converter's
  database type, and the conversion is yours.

- **A date beyond Oracle's range fails before the call,** with a `PlsqlMappingException` that names the value and
  where it is: a parameter, an attribute, an element or a block's bind. Oracle's dates go from January 1, 4712 BC to
  December 31, 9999, for `DATE`, `TIMESTAMP` and the types with a time zone; `java.time` counts a year 0, which is
  1 BC, so the first day is `LocalDate.of(-4711, 1, 1)`. A type with a time zone must be within the range both in its
  own time and in UTC, which Oracle stores. Oracle stores whatever bytes it is sent, and does not refuse such a value
  itself: a year after 9999 would be stored as a date Oracle cannot format, or, from the year 15600 on, as another,
  valid date.
- **Before 1582, the fields cross as they are.** Oracle counts the days before October 15, 1582 in the Julian
  calendar, and `java.time` in the Gregorian one, so `LocalDate.of(1500, 3, 1)` arrives as `1500-03-01`, and comes
  back the same, though the two calendars put that day ten days apart. A `java.util.Date`, which is Julian before
  1582 too, made from the same `LocalDate`, arrives as `1500-02-20`. Keep to one of the two types for such dates.

## See also

- [Converters](converters.md): your own Java types, and enums stored by code.
- [Anonymous blocks](anonymous-blocks.md): types in a block, where there is no dictionary signature.
- [Compatibility](compatibility.md): every pair of types and every behavior on this page, with its test.
