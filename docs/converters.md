# Converters

Your domain has types that the database does not know: a `TaxId` value object, a `Tier` enum stored as a one-letter
code, a date that a routine keeps as text in a format of its own. A converter teaches Penitent to carry them, so your
interfaces speak your domain's types instead of `String`s.

## The problem

The customers table stores a tax id as a `VARCHAR2`:

<!-- snippet: fixture -->
```sql
FUNCTION find_by_tax_id(p_tax_id VARCHAR2) RETURN NUMBER;
```

And the domain has a value object for it, which the interface declares:

<!-- snippet: converters/value-object -->
```java
public record TaxId(String value) {
}

@PlsqlPackage("CUSTOMERS_PKG")
public interface Customers {

    Long findByTaxId(TaxId taxId);
}
```

Penitent knows how to send a `String` to a `VARCHAR2`, but not a `TaxId`, so the call is refused before it runs, and
by [validation](validation.md):

<!-- snippet: converter-unknown-type -->
```text
findByTaxId(TaxId): P_TAX_ID of SHOP.CUSTOMERS_PKG.FIND_BY_TAX_ID is a VARCHAR2, and TaxId is not a type Penitent carries: declare a converter, as PlsqlConverter<TaxId, String>, with @PlsqlConvert or in a registry
```

A converter is what tells Penitent how to turn one into the other.

## Writing a converter

A converter is a class that implements `PlsqlConverter<J, D>`, with two types:

- **`J`, the Java type:** the one your interface declares, here `TaxId`.
- **`D`, the database type:** a type Penitent already carries to the routine's Oracle type, here `String`, for the
  `VARCHAR2`. [Types](types.md) lists them. For a class kept as a JSON document, it is `PlsqlJson`, as
  [Types](types.md#with-your-own-classes) shows with Jackson.

And two methods, one per direction:

<!-- snippet: converters/converter -->
```java
public class TaxIdConverter implements PlsqlConverter<TaxId, String> {

    // Java -> database: what goes to the routine
    @Override
    public String toDatabase(TaxId taxId) {
        return taxId == null ? null : taxId.value();
    }

    // database -> Java: what comes back from it
    @Override
    public TaxId fromDatabase(String value) {
        return value == null ? null : new TaxId(value);
    }
}
```

- **`toDatabase` runs before the call,** on each value you send: a parameter, an attribute, an element.
- **`fromDatabase` runs after it,** on each value that comes back: a return value, an `OUT`, an attribute, a cursor's
  column.
- **Both receive `null` for SQL `NULL`,** and decide what it means. Here it stays `null`; see
  [Rules worth knowing](#rules-worth-knowing).

## Using it on one method

Annotate the parameter with `@PlsqlConvert`, and the converter applies there only:

<!-- snippet: converters/annotation -->
```java
@PlsqlPackage("CUSTOMERS_PKG")
public interface Customers {

    Long findByTaxId(@PlsqlConvert(TaxIdConverter.class) TaxId taxId);
}
```

<!-- snippet: converters/annotation-call -->
```java
OneMethod.Customers customers = PlsqlPackages.create(OneMethod.Customers.class, dataSource);

customers.findByTaxId(new TaxId("12345678901"));   // 1
```

`@PlsqlConvert` goes on what holds the value: a parameter, the method for its return value, or a record's component
or a bean's field for an attribute or a cursor's column. The converter class needs a constructor without arguments.

## Using it on every method

When `TaxId` appears all over an interface, register the converter once, in a `PlsqlConverters`, and give it to the
interface when you create it:

<!-- snippet: converters/registry -->
```java
PlsqlConverters converters = PlsqlConverters.of(new TaxIdConverter());

Customers customers = PlsqlPackages.create(Customers.class, dataSource, converters);

customers.findByTaxId(new TaxId("12345678901"));   // 1
```

The interface is the one from [The problem](#the-problem), without any annotation. The registry applies wherever a
`TaxId` goes, in a parameter, a return value, an `OUT`, an attribute, a cursor's column, a block, and to each element
of a `List<TaxId>` or a `TaxId[]`. So it also reads the `TAX_ID` attribute of a `%ROWTYPE`:

<!-- snippet: converters/rowtype -->
```java
public record Customer(Long id, String name, TaxId taxId, Tier tier,
                       @PlsqlBoolean(trueValue = "S", falseValue = "N") boolean vip,
                       LocalDate bornOn, LocalDateTime createdAt) {
}

Customer findCustomer(long id);   // customers.findCustomer(1).taxId() is TaxId[value=12345678901]
```

## Without a class of its own

A converter as simple as `TaxIdConverter` fits in an expression. `PlsqlConverter.of` takes the same four things the
class declares, `J`, `D` and one function per direction:

<!-- snippet: converters/of -->
```java
PlsqlConverter<TaxId, String> taxIds = PlsqlConverter.of(
        TaxId.class,                                     // J: the type your code declares
        String.class,                                    // D: the type Penitent carries to the VARCHAR2
        taxId -> taxId == null ? null : taxId.value(),   // toDatabase: J -> D
        text -> text == null ? null : new TaxId(text));  // fromDatabase: D -> J
```

Its functions receive `null` for SQL `NULL`, as the class's methods do. When `NULL` should just stay `null`,
`PlsqlConverter.ofNullable` does that for you, and calls the functions only with a value:

<!-- snippet: converters/lambdas -->
```java
PlsqlConverters converters = PlsqlConverters.of(
        PlsqlConverter.ofNullable(TaxId.class, String.class, TaxId::value, TaxId::new));
```

## Several converters, and which one wins

A registry takes as many converters as the interface needs, one per Java type:

<!-- snippet: converters/several -->
```java
PlsqlConverters converters = PlsqlConverters.of(
        new TaxIdConverter(),
        PlsqlConverter.enumByCode(Tier.class, String.class, Tier::code));
```

When more than one could apply to a value, the closest one wins:

1. **`@PlsqlConvert`,** on the parameter, the method or the component;
2. **the registry** the interface was created with, or the one in [Settings](settings.md), for every interface;
3. **the built-in conversions** of [Types](types.md).

- **One converter per Java type.** Two for the same type, even to different `D`s, are refused when the registry is
  made, so which one applies never depends on their order:

  <!-- snippet: converter-duplicate -->
  ```text
  PlsqlConverters.of has two converters for TaxId, TaxIdConverter and the converter of TaxId to String: keep one, or add the other with PlsqlConverters.with, which replaces the converter of the same type
  ```

  To replace one, as an interface that needs another format than the global one, add it with `with`, whose converters
  win for the same type:

  <!-- snippet: converters/with -->
  ```java
  PlsqlConverters mine = converters.with(PlsqlConverters.of(
          PlsqlConverter.ofNullable(TaxId.class, String.class, taxId -> taxId.value().strip(), TaxId::new)));
  ```

- **A converter applies to its exact type.** One for an interface, as `Identifier`, does not apply to a `TaxId` that
  implements it, nor the other way around: register the type the methods declare.
- **A converter for a type Penitent already carries replaces its built-in conversion everywhere.** A registry with a
  `LocalDate` to `String` converter sends every `LocalDate` as text, so a method that sends one to a `DATE` is then
  refused, as a `String` to a `DATE` is. To convert such a type at one point only, use `@PlsqlConvert`.

## A time of day

Oracle has no type for a time of day alone, so a routine keeps one in a form of its own: an
`INTERVAL DAY TO SECOND`, the time since midnight, or a text, as `'18:30'`. A `LocalTime` is refused without a
converter, since Penitent cannot tell which:

<!-- snippet: fixture -->
```sql
FUNCTION opens_at(p_id NUMBER) RETURN INTERVAL DAY TO SECOND;   -- a time of day, as the time since midnight
FUNCTION closes_at(p_id NUMBER) RETURN VARCHAR2;                -- a time of day as text, '18:30'
```

<!-- snippet: converter-time-of-day -->
```text
opensAt(long): the return value of SHOP.CUSTOMER_DATES_PKG.OPENS_AT is an INTERVAL DAY(2) TO SECOND(6), and LocalTime is not a type Penitent carries: declare a converter, as PlsqlConverter<LocalTime, Duration>, with @PlsqlConvert or in a registry
```

A converter states the form, one for each:

<!-- snippet: converters/time-of-day -->
```java
public class TimeSinceMidnight implements PlsqlConverter<LocalTime, Duration> {

    @Override
    public Duration toDatabase(LocalTime time) {
        return time == null ? null : Duration.ofNanos(time.toNanoOfDay());
    }

    @Override
    public LocalTime fromDatabase(Duration interval) {
        return interval == null ? null : LocalTime.ofNanoOfDay(interval.toNanos());
    }
}

public class HourMinute implements PlsqlConverter<LocalTime, String> {

    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    @Override
    public String toDatabase(LocalTime time) {
        return time == null ? null : time.format(FORMAT);
    }

    @Override
    public LocalTime fromDatabase(String text) {
        return text == null ? null : LocalTime.parse(text, FORMAT);
    }
}

@PlsqlPackage("CUSTOMER_DATES_PKG")
public interface OpeningHours {

    @PlsqlConvert(TimeSinceMidnight.class)
    LocalTime opensAt(long id);    // 09:00, from the INTERVAL +00 09:00:00

    @PlsqlConvert(HourMinute.class)
    LocalTime closesAt(long id);   // 18:30, from '18:30'
}
```

The same goes for an `OffsetTime` and a `java.sql.Time`. In a `DATE`, a time of day needs a date to go with it:
declare a `LocalDateTime`.

## Enums by code

By default, an enum goes to the database by its `name()`, as the `OrderStatus` of [Types](types.md#cursors) does. When
the database stores a code instead, such as `'G'` for `Tier.GOLD`, use `PlsqlConverter.enumByCode`:

<!-- snippet: converters/tier -->
```java
public enum Tier {
    GOLD("G"), SILVER("S");

    private final String code;

    Tier(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
```

<!-- snippet: converters/registry-with-tier -->
```java
PlsqlConverters converters = PlsqlConverters.of(
        PlsqlConverter.enumByCode(Tier.class, String.class, Tier::code));
```

<!-- snippet: converters/tier-methods -->
```java
Tier tierOf(long id);         // customers.tierOf(1) is GOLD
int countByTier(Tier tier);   // customers.countByTier(Tier.SILVER) sends 'S'
```

On a single method, extend `PlsqlEnumCodeConverter` and use it with `@PlsqlConvert`:

<!-- snippet: converters/tier-converter -->
```java
public class TierConverter extends PlsqlEnumCodeConverter<Tier, String> {
    public TierConverter() {
        super(Tier.class, String.class, Tier::code);
    }
}
```

- **Strict:** two constants with the same code, or a constant without a code, fail when the converter is created.
  Reading a code that no constant has is a `PlsqlMappingException` that lists the known codes.
- **`NULL` stays `null`** in both directions. To give `NULL` a meaning, write a converter with `PlsqlConverter.of`.
- **Codes as the database returns them:** a text code ignores trailing spaces, as a `CHAR` column pads it, and a
  `BigDecimal` code ignores its scale.

## Rules worth knowing

### NULL goes through the converter

In a legacy database, `NULL` often means something, such as "not provided", so Penitent hands it to your converter.
With `PlsqlConverter.ofNullable`, `null` stays `null` without calling your functions. With `PlsqlConverter.of` and in a
class of your own, your code receives it, and forgetting that fails with a message that names the converter, the
value and the parameter:

<!-- snippet: converter-null -->
```text
findByTaxId(TaxId): P_TAX_ID of SHOP.CUSTOMERS_PKG.FIND_BY_TAX_ID: the converter of TaxId failed to write NULL: java.lang.NullPointerException
```

A whole collection that is `null` does not go through the converter.

### D is checked against the routine's type

Penitent checks `D`, not `J`, against the dictionary: a converter is accepted where a value of type `D` would be, and
refused where it would be. That is what makes a converter the place to state a format. A routine that keeps a date as
text, in a format of its own:

<!-- snippet: fixture -->
```sql
FUNCTION last_order_on(p_id NUMBER) RETURN VARCHAR2;          -- '28/11/2026'
FUNCTION customers_since(p_day VARCHAR2) RETURN NUMBER;      -- p_day as 'DD/MM/YYYY'
```

A converter with `D = String` states that format, and the interface declares `LocalDate`:

<!-- snippet: converters/date-as-text -->
```java
public class DayMonthYear implements PlsqlConverter<LocalDate, String> {

    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("dd/MM/uuuu");

    @Override
    public String toDatabase(LocalDate day) {
        return day == null ? null : day.format(FORMAT);
    }

    @Override
    public LocalDate fromDatabase(String text) {
        return text == null ? null : LocalDate.parse(text, FORMAT);
    }
}

@PlsqlPackage("CUSTOMER_DATES_PKG")
public interface CustomerDates {

    @PlsqlConvert(DayMonthYear.class)
    LocalDate lastOrderOn(long id);

    int customersSince(@PlsqlConvert(DayMonthYear.class) LocalDate day);
}
```

<!-- snippet: converters/date-as-text-call -->
```java
DatesAsText.CustomerDates dates = PlsqlPackages.create(DatesAsText.CustomerDates.class, dataSource);

dates.lastOrderOn(1);                            // 2026-11-28, from '28/11/2026'
dates.customersSince(LocalDate.of(1990, 1, 1));  // 1, sending '01/01/1990'
```

Without the converter, the same `LocalDate lastOrderOn(long id)` is refused before the call, since the text's format
is stated nowhere:

<!-- snippet: converter-date-on-text -->
```text
lastOrderOn(long): the return value of SHOP.CUSTOMER_DATES_PKG.LAST_ORDER_ON is a VARCHAR2, and a LocalDate would be read from its text by a format the text does not state, which only you know: declare a String and parse it in Java with that format, as LocalDate.parse(text, DateTimeFormatter.ofPattern("dd/MM/yyyy")), or declare a converter with @PlsqlConvert; or declare the value a DATE, if the routine is the application's
```

The same check, for other pairs:

| The routine's type | `D` | Sent | Read |
|---|---|---|---|
| `VARCHAR2` | `String` | ✅ The converter writes the format | ✅ The converter reads the format |
| `VARCHAR2` | `LocalDate`, or another date | ❌ Refused: the text would be written by a format no one stated | ❌ Refused: the text would be read by a format no one stated |
| `DATE` | `String` | ❌ Refused: Oracle would read the text by the session's format | ✅ The converter receives the ISO 8601 text Penitent writes, as `1990-04-12T00:00:00` |
| `TIMESTAMP` | `LocalDateTime`, from an `Instant` | ✅ The time zone dropped on purpose | ✅ |
| `TIMESTAMP` | `OffsetDateTime` | ❌ Refused: a `TIMESTAMP` keeps no time zone | ❌ Refused |

[A value of another kind than its Oracle type](types.md#a-value-of-another-kind-than-its-oracle-type) has every pair.
`D` is also what picks the version of an overloaded routine.

### D says the Oracle type

`D` is what the value is in Oracle, so it cannot be `Object`, which says nothing of it: such a converter is refused as
it is registered, or as an annotation names it ([#441](https://github.com/rponte/penitent/issues/441)). A
`PlsqlConverter<UUID, Object>`:

<!-- snippet: converter-of-object -->
```text
TextOfUuid converts it to an Object, which says nothing of the Oracle type it is: D must be the type the value has in Oracle, as String for a VARCHAR2, BigDecimal for a NUMBER or LocalDateTime for a DATE, not Object
```

Declare `PlsqlConverter<UUID, String>` for a `VARCHAR2`. For `J`, declare a type of the application, an interface
if it must take several classes, not `Object`.

### Scalar values only

A converter does not replace a whole OBJECT, RECORD or cursor row: each attribute or column has its own. A collection
must have a scalar element, and not be a collection of collections: a converter of the innermost elements of one, as
`List<List<TaxId>>`, is refused on every path, naming the way out, its database type in Java, as
`List<List<String>>`, which your code then converts ([#612](https://github.com/rponte/penitent/issues/612)). A converter on the element of a cursor, as in `List<TaxId>`, makes it a cursor of
that scalar, read from its only column.

## See also

- [Types](types.md): what Penitent converts without a converter.
- [Settings](settings.md): converters for every interface.
