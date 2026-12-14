# Settings

Some choices apply to every interface of an application: binding by name, the converters of your domain types, a
translator for your exceptions. Instead of repeating them in each `create`, put them in one `PlsqlSettings` and
pass it to every interface:

<!-- snippet: settings/settings -->
```java
PlsqlSettings settings = PlsqlSettings.defaults()
        .withBind(PlsqlBind.BY_NAME)
        .withConverters(PlsqlConverters.of(
                PlsqlConverter.ofNullable(TaxId.class, String.class, TaxId::value, TaxId::new)));

OrderSearch search = PlsqlPackages.create(OrderSearch.class, dataSource, settings);
CustomerLookup lookup = PlsqlPackages.create(CustomerLookup.class, dataSource, settings);
```

`PlsqlSettings` is immutable: each `with...` returns a new object. "Global" means one object you pass to every
`create`, not static state, so an interface never changes behavior after it is created.

With Spring Boot, the starter builds it for you, from `application.yaml` and from your `PlsqlSettingsCustomizer`
beans; see [Spring and Spring Boot](spring.md#converters-and-translator-in-code):

<!-- snippet: untested -->
```yaml
penitent:
  bind: BY_NAME
```

## What can be set

| Setting | Method | Default |
|---|---|---|
| How parameters are bound: see [By position or by name](routines.md#by-position-or-by-name) | `withBind(PlsqlBind.BY_NAME)` | `BY_POSITION` |
| Converters of your types | `withConverters(PlsqlConverters.of(...))` | none |
| Exception translator | `withExceptionTranslator(translator)` | `DefaultPlsqlExceptionTranslator`, or the Spring translator with `penitent-spring` |
| A [feature](#features), on or off | `withFeature(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR, false)` | each feature's own |

## Features

A feature is a behavior you turn on or off with a boolean. Each one carries its default, the one that suits most
applications, and `withFeature` takes the value itself, so a value read from the environment goes straight in:

<!-- snippet: untested -->
```java
PlsqlSettings settings = PlsqlSettings.defaults()
        .withFeature(PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR, config.followSynonyms());
```

With Spring Boot, each one is a property under `penitent.features`, in kebab-case, or an environment variable, as
`PENITENT_FEATURES_FOLLOW_SYNONYMS_ON_ERROR=false`. A name that is not a feature stops the context:

<!-- snippet: untested -->
```yaml
penitent:
  features:
    follow-synonyms-on-error: false
```

| Feature | Default | What it does |
|---|---|---|
| `FOLLOW_SYNONYMS_ON_ERROR` | on | When a package, a routine or a type is not found, follows the synonyms of its name in `ALL_SYNONYMS` to say where they point: to another database, to a name that is not there, or into a cycle |
| `CHECK_NOT_NULL_RECORD_FIELDS` | on | Refuses a `null` in a package RECORD's `NOT NULL` field, in the field alone or in the whole record, in all that Penitent sends and in what a mock returns, since a routine may read it as not NULL |

**`FOLLOW_SYNONYMS_ON_ERROR`** costs one query per synonym followed, and only when a name fails. A failing name is not
cached, so each call that meets it pays again. That is a few milliseconds on 19c and 26ai, but about 60 ms per failing
name on 21c, where `ALL_SYNONYMS` is slow, and about 42,000 blocks per synonym on 12.2. Before 19c the query is read
with `NLS_COMP` and `NLS_SORT` in binary, and the session's own values put back, since in a session that compares
linguistically 12.2 read about 660,000 blocks for it. Turn it off to fail fast with no extra query, as when many instances start
together and meet the same broken names. The error is then the generic one, with a hint:

<!-- snippet: untested -->
```
answer(): package APP.ORDERS_SYN does not exist or is not visible to this user. If it is a synonym, enable
PlsqlFeature.FOLLOW_SYNONYMS_ON_ERROR (penitent.features.follow-synonyms-on-error) to have Penitent say where it points
```

It applies alike to calls, to `PlsqlPackages.validate` and to the stubs of `penitent-test`, so the first call and the
validation at startup fail with the same message. A name with `@link` written in it is still refused as behind a
database link, since that takes no query.

**`CHECK_NOT_NULL_RECORD_FIELDS`** refuses a `null` in a package RECORD's `NOT NULL` field, because a routine may read
that NULL as if it were not NULL, with no error. Turn it off only if your routines read it right, which depends on
the `PLSQL_OPTIMIZE_LEVEL` they were compiled at: on 21c and later, at 2, the default, or at 3; on 12.2 and 19c, only
at 0. Off, Penitent sends the NULL as PL/SQL itself would, and asks the database nothing about the fields.
[Compatibility](compatibility.md#a-null-in-a-records-not-null-field-refused) has the details.

## What is closer to the call wins

| Setting | From strongest to weakest |
|---|---|
| Binding | `@PlsqlPackage(bind)` or `@PlsqlSchema(bind)` → `PlsqlSettings` → `BY_POSITION` |
| Converters | `@PlsqlConvert` → `PlsqlSettings` → built-in conversions |
| Exceptions | `PlsqlSettings` → the default of the `create` you call |

So an interface that declares its own `bind` keeps it, whatever the settings say:

<!-- snippet: settings/positional -->
```java
@PlsqlPackage(value = "ORDERS_PKG", bind = PlsqlBind.BY_POSITION)
public interface PositionalOrders {

    long countOrders(long customerId, String status);   // still by position
}
```

The annotations' default is `PlsqlBind.DEFAULT`, which means "use the settings".

<div class="admonition warning" markdown>
<p class="admonition-title">A global <code>BY_NAME</code> applies to every interface that does not declare <code>bind</code></p>

Their parameters must then match the routine's by name, with `@PlsqlParam` or with Java names that follow the
convention. An interface written for binding by position fails on its first call, with a message that lists the
routine's parameters, so turn it on with [`validate`](validation.md) in a test.

</div>

## Adding to the global converters

To give one interface a converter on top of the global ones:

<!-- snippet: settings/adding -->
```java
PlsqlSettings mine = settings.withConverters(settings.converters().with(PlsqlConverters.of(tierConverter)));
```

For the same Java type, the converter passed to `with` wins.

The `create` overloads that take converters or a translator directly are shortcuts for
`PlsqlSettings.defaults().with...`.

A [`PlsqlTransactions`](transactions.md#without-spring-plsqltransactions) takes the same settings, for their
exception translator only: with `PlsqlTransactions.of(dataSource, settings)`, or `SpringPlsqlTransactions.of` with
`penitent-spring`, a failed commit arrives as the interfaces' failures do.

A mock of `penitent-test` describes a routine with the settings of the application's proxy it stands for, as it binds
and converts: see [Stubbing a routine](testing.md#stubbing-a-routine).
