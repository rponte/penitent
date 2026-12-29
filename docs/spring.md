# Spring and Spring Boot

In a Spring application, a call to the database is expected to do two things: take part in the current transaction,
and fail with Spring's `DataAccessException`, as a `JdbcTemplate` does. Penitent's core knows nothing about Spring,
so two modules add that:

| Module | What it gives you |
|---|---|
| `penitent-spring` | Calls in the current transaction, Spring exceptions, and `@EnablePlsqlPackages` to register interfaces as beans |
| `penitent-spring-boot-starter` | All of the above with no configuration: every interface in the application becomes a bean |

With Spring Boot, the starter is all you need, and it comes first below. With Spring but without Boot, see
[Interfaces as beans](#interfaces-as-beans).

## Spring Boot starter

With Spring Boot, the dependency is all you need. Every interface in your application's packages becomes a bean,
ready to inject, and its calls take part in your `@Transactional` methods:

<!-- snippet: untested -->
```xml
<dependency>
    <groupId>io.github.rponte</groupId>
    <artifactId>penitent-spring-boot-starter</artifactId>
    <version>0.38.0</version>
</dependency>
```

<!-- snippet: untested -->
```java
@Service
class CheckoutService {

    private final Orders orders;

    CheckoutService(Orders orders) {
        this.orders = orders;
    }

    @Transactional
    long checkout(long customerId, BigDecimal total) {
        PlsqlOut<Long> orderId = new PlsqlOut<>();
        orders.placeOrder(customerId, total, orderId);
        return orderId.get();
    }
}
```

There is no `create` to call, and no annotation to add. Two properties cover the usual settings:

<!-- snippet: untested -->
```yaml
penitent:
  bind: BY_NAME            # BY_POSITION (default) or BY_NAME, for the interfaces that do not declare one
  validation:
    enabled: true          # checks every interface against the database at startup; off by default
```

How the starter finds the interfaces and the `DataSource`:

- **Which packages:** the application's, the same ones Spring Data uses. That is the package of the
  `@SpringBootApplication` class and its subpackages, plus any added with
  `@AutoConfigurationPackage(basePackages = ...)`. `scanBasePackages` does not count, because it only feeds component
  scanning.
- **`@EnablePlsqlPackages` still works, and wins:** if the application declares it, the starter does not scan, and the
  annotation's packages are the only ones registered. Use it for interfaces outside the application's packages, or to
  choose a `DataSource` by name.
- **`DataSource`:** a single one, or a primary one. With several and no primary, the starter backs off.
- **A `PlsqlTransactions` bean,** for the blocks of an application that moves to Spring's transactions a piece at a
  time: on the interfaces' `DataSource` and settings, with Spring's exceptions, as
  [Keeping the blocks while you move](transactions.md#keeping-the-blocks-while-you-move) shows. One of the
  application replaces it. New code uses `@Transactional`.
- **`penitent.validation.enabled`** validates every interface of the context at startup, each once, after the
  singletons are created. That includes those the starter's scan or an `@EnablePlsqlPackages` registered, and those
  created by hand as beans with `SpringPlsqlPackages.create`, whether or not `@Transactional` or `@Validated` wraps
  them. A mismatch stops the context, naming the interface and the method. Two kinds of bean are left out, since
  validating them would create them: a lazy bean not created yet, and a bean whose scope is not singleton
  ([#231](https://github.com/rponte/penitent/issues/231)). Up to 0.35.0, an interface created by hand was not
  validated: with the property on, one that does not match the database now stops the application at startup,
  where it used to fail on its first call. The validation logs at `INFO` how many interfaces it validated and in how
  long; at `DEBUG`, on `io.github.rponte.penitent.spring.PlsqlPackagesValidator`, how many it found among how many
  beans and how long looking for them took.

### Converters and translator in code

Declare a `PlsqlSettingsCustomizer`, the Spring Boot way. The starter builds the `PlsqlSettings` from the properties
and applies every customizer, in `@Order`:

<!-- snippet: untested -->
```java
@Bean
PlsqlSettingsCustomizer converters() {
    return settings -> settings.withConverters(PlsqlConverters.of(new TaxIdConverter()));
}
```

`PlsqlSettings` is immutable, so a customizer returns the settings to use instead of changing the ones it receives.

**A `PlsqlSettings` bean of the application wins,** as with any Spring Boot autoconfiguration: the starter does not
build its own, and neither `penitent.bind`, `penitent.features.*` nor the customizers apply. That makes it easy to
replace the settings in a test while the production properties stay in place. Spring Boot would say nothing about the
ignored properties; here, if `penitent.bind` or a `penitent.features.*` is set, a warning at startup names each one not
applied.

## Transactions and exceptions

`SpringPlsqlPackages.create` works like `PlsqlPackages.create`, with Spring's behavior:

<!-- snippet: untested -->
```java
Orders orders = SpringPlsqlPackages.create(Orders.class, dataSource);
```

- **Transactions:** inside a `@Transactional` method, the call uses the transaction's connection. It sees the data
  the transaction has written, and its own changes are committed or rolled back with the rest. See
  [Transactions and connections](transactions.md) for what happens when a call fails inside one.
- **One transaction model:** Spring's. A `PlsqlTransactions` block keeps working outside Spring's transactions. Mixing
  the two, a block inside a Spring transaction or a Spring transaction inside a block, fails with a clear message
  instead of splitting the work in two. See [`PlsqlTransactions` in a Spring application](transactions.md#plsqltransactions-in-a-spring-application)
  and [how to move to Spring's transactions](transactions.md#moving-from-plsqltransactions-to-spring).
- **Blocks while you move:** take them from `SpringPlsqlTransactions`, or inject the starter's `PlsqlTransactions`
  bean, so that a failed commit or a connection that cannot be obtained arrives as Spring's `DataAccessException`, as
  from the interfaces. Use the same `DataSource` object as the interfaces. See
  [Keeping the blocks while you move](transactions.md#keeping-the-blocks-while-you-move).

  <!-- snippet: untested -->
  ```java
  PlsqlTransactions transactions = SpringPlsqlTransactions.of(dataSource);   // or of(dataSource, settings)
  ```

- **Exceptions:** infrastructure failures arrive as `DataAccessException`, with the same classes a `JdbcTemplate`
  would throw. A deadlock, for example, is a `PessimisticLockingFailureException`.
- **Routine errors stay as they are:** an error raised by the routine arrives as `PlsqlRoutineRaisedException`, the
  same exception used without Spring, so you handle it by its code (see [Errors](errors.md)). For that reason, a
  duplicate key inside the routine is not a `DuplicateKeyException`: it is a `PlsqlRoutineRaisedException` with
  `getCode() == 1`.
- **Converters and settings:** `SpringPlsqlPackages.create(type, dataSource, converters)`, or with a
  [`PlsqlSettings`](settings.md).

## Interfaces as beans

Instead of calling `create` in each service, `@EnablePlsqlPackages` registers a bean for each interface found in
the given packages and their subpackages, and your services inject them:

<!-- snippet: untested -->
```java
@Configuration
@EnablePlsqlPackages("com.example.shop")
class PlsqlConfig {
}

@Service
class CheckoutService {

    private final Orders orders;

    CheckoutService(Orders orders) {
        this.orders = orders;
    }
}
```

Each bean is created with `SpringPlsqlPackages.create`, so it takes part in transactions and translates exceptions as
above. It is a singleton, with a single dictionary cache.

### What is registered

- **Interfaces with `@PlsqlPackage` or `@PlsqlSchema`,** and interfaces that declare a `@PlsqlBlock` method, even
  without an annotation on the type. Any other interface in the package is ignored.
- **Only declared methods count:** the scan reads the class files without loading them, so it sees the methods an
  interface declares, not the inherited ones.
- **Nested interfaces are skipped** unless `considerNested = true`, as in Spring Data: an interface nested in a test
  class is usually a fixture, sometimes broken on purpose, and would otherwise stop the context.
- **Bean name:** the interface's fully qualified name.

### When and how

- **The beans are created at startup,** even if nothing injects them, so a mapping error such as a missing package
  stops the context. The methods are still checked against the dictionary on their first call.
- **Validation at startup:** with `@EnablePlsqlPackages(validateOnStartup = true)`, every interface found goes through
  [`PlsqlPackages.validate`](validation.md) once the context's singletons exist. A mismatch stops the context, naming
  every interface and method that does not match. It is off by default, because with it on, the context does not
  start without the database.
- **`DataSource`:** the only one in the context, or the bean named in `@EnablePlsqlPackages(dataSource = "...")`.
  Two databases, even of different versions, as an Oracle AI Database 26ai and an Oracle 12.2, take one
  `@EnablePlsqlPackages` each, naming its `DataSource`, and each set of interfaces joins the transactions of its own
  `DataSource`'s manager ([#440](https://github.com/rponte/penitent/issues/440)). Each call takes its database's path:
  see [Two databases of different versions](compatibility.md#two-databases-of-different-versions).

  <!-- snippet: untested -->
  ```java
  @Configuration
  @EnablePlsqlPackages(basePackages = "com.example.billing.plsql", dataSource = "billingDataSource")
  class BillingPlsql {
  }

  @Configuration
  @EnablePlsqlPackages(basePackages = "com.example.legacy.plsql", dataSource = "legacyDataSource")
  class LegacyPlsql {
  }
  ```

- **Settings:** a `PlsqlSettings` bean, if the context has one, applies to every registered interface. Without a
  translator in it, failures still arrive as Spring exceptions.

  <!-- snippet: untested -->
  ```java
  @Bean
  PlsqlSettings plsqlSettings() {
      return PlsqlSettings.defaults().withConverters(PlsqlConverters.of(new TaxIdConverter()));
  }
  ```

- **Converters for a single interface** cannot be given to a registered bean. Use `@PlsqlConvert` on the parameter,
  or create that interface by hand outside the scanned packages: if it is also scanned, there are two beans of the
  same type, and injecting it is ambiguous.
- **An interface created by hand is validated at startup by `penitent.validation.enabled`,** with Spring Boot.
  `@EnablePlsqlPackages(validateOnStartup = true)` validates only the interfaces it found, so without Boot, or for a
  lazy bean, validate it in its bean method, so that a mismatch stops the context as theirs does:

  <!-- snippet: untested -->
  ```java
  @Bean
  PaymentReports paymentReports(DataSource dataSource) {
      PaymentReports reports = SpringPlsqlPackages.create(PaymentReports.class, dataSource,
              PlsqlConverters.of(new PaymentStatusConverter()));
      PlsqlPackages.validate(reports);
      return reports;
  }
  ```


## Validation and resilience

An interface registered as a bean is a Spring bean like any other, so what Spring applies around beans applies to it
as well. Two are measured, with their usual setup and nothing specific to Penitent.

### Bean Validation

Put `@Validated` on the interface and the constraints on its parameters and return values. Spring Boot sets up method
validation with `spring-boot-starter-validation`; without Boot, declare a `MethodValidationPostProcessor` bean.

<!-- snippet: untested -->
```java
@PlsqlPackage("CUSTOMERS")
@Validated
public interface Customers {

    void rename(@Positive long id, @NotBlank @Size(max = 60) String name);

    void register(@Valid Customer customer);     // checks the record's own constraints

    @PositiveOrZero
    int countCustomers();
}
```

- **An invalid argument never reaches the database:** a `ConstraintViolationException` arrives before the call takes
  a connection, naming each parameter that failed, such as `rename.name`.
- **`@Valid` checks a record's fields,** with their own constraints, such as `register.customer.name`.
- **A constraint on the return value is checked after the call,** on the value the database sent back: the routine
  has run, and the `ConstraintViolationException` is a runtime exception, so a `@Transactional` method it leaves
  rolls back.

### Resilience4j

With `resilience4j-spring-boot4` and `spring-boot-starter-aspectj`, Resilience4j's annotations work on the
interface's methods, configured by name as usual:

<!-- snippet: untested -->
```java
@PlsqlPackage("PAYMENTS")
public interface Payments {

    @Retry(name = "payments")
    void pay(long id);

    @CircuitBreaker(name = "payments")
    void refund(long id);
}
```

- **`@Retry` makes the call again,** up to the attempts configured, and then lets the last failure through. Each
  attempt is a whole call, with a connection of its own.
- **`@CircuitBreaker` opens after the failures configured,** and then refuses with `CallNotPermittedException`,
  without calling the database.
- **Retry what is transient, and nothing else.** An error raised by the routine, a `PlsqlRoutineRaisedException`, is
  the routine's answer, and a retry gets the same one. Failures that may pass, such as a deadlock or a busy resource,
  arrive as Spring's `TransientDataAccessException`, so that is the class to list:

  <!-- snippet: untested -->
  ```properties
  resilience4j.retry.instances.payments.retry-exceptions=org.springframework.dao.TransientDataAccessException
  ```

- **Inside a transaction, retry the transaction, not the call.** After a deadlock, Oracle rolls back the statement,
  but the transaction around it still holds its earlier work and locks. Put `@Retry` on the method that starts the
  transaction instead, so that each attempt is a new one.
- **`@TimeLimiter` needs an asynchronous method,** one that returns a `CompletionStage`, and the interfaces' methods
  are synchronous today: see [Asynchronous calls](roadmap.md#asynchronous-calls). For a time limit on a call, use the
  driver's or the pool's timeouts.

### `@Transactional` on an interface

An interface's methods take `@Transactional` as any bean's do, with every attribute Spring gives it:

<!-- snippet: untested -->
```java
@PlsqlPackage("PAYMENTS")
public interface Payments {

    @Transactional
    void pay(long id);                    // a transaction of its own, or the caller's

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    void audit(long id);                  // always a transaction of its own
}
```

- **Alone, the call runs in a transaction of its own,** committed when it returns.
- **Inside another transaction, it takes part in it,** and that transaction's rollback undoes it.
- **With `REQUIRES_NEW`,** it commits on its own, even when the transaction around it rolls back.
- **Inside a `PlsqlTransactions` block, it is refused,** as any Spring transaction there is: see
  [`PlsqlTransactions` in a Spring application](transactions.md#plsqltransactions-in-a-spring-application).

### Interfaces Spring wraps

For `@Transactional`, `@Validated`, Resilience4j or advice of the application, Spring wraps the interface's bean in a
proxy of its own. That proxy is still the library's interface, all the way through:

- **Validation at startup** and `PlsqlPackages.validate` reach the interface inside Spring's proxy.
- **A view, from `tx.using` or `PlsqlPackages.using`,** keeps every layer Spring put around the bean, in the same
  order, so validation, retries and the application's advice apply to the view as well. Spring's transaction is one
  of those layers, and a view behaves as the bean does:

  - **inside a `PlsqlTransactions` block,** a `@Transactional` method of the view is refused, as any Spring
    transaction there is. Call it outside the block, or leave `@Transactional` off the methods the block uses;
  - **with `PlsqlPackages.using`,** outside a block, Spring begins its transaction on a connection of its own, while
    the call still runs on the connection you gave, in that connection's transaction.

For example, with the `Customers` interface of [Bean Validation](#bean-validation), a view inside a block validates
each call as the bean does, and a refused call rolls the whole block back:

<!-- snippet: untested -->
```java
transactions.run(tx -> {
    Customers inBlock = tx.using(customers);   // the bean, with Spring's validation around it

    inBlock.rename(42, "Ana");                 // validated, then run in the block's transaction
    inBlock.rename(43, " ");                   // ConstraintViolationException, before the call:
});                                            // the block rolls back, and customer 42 keeps its name
```

A `@Retry` on the interface works on a view too, but inside a block it makes only the call again, in the same
transaction, which [Resilience4j](#resilience4j) advises against. Retry the whole block instead, from a method of a
Spring bean of yours, so that each attempt is a new block, with a new transaction:

<!-- snippet: untested -->
```java
@Retry(name = "payments")                       // each attempt runs the block again, from the start
public void pay(long id) {
    transactions.run(tx -> {
        tx.using(payments).pay(id);
        tx.using(ledger).record(id);
    });
}
```

The same holds for `PlsqlPackages.using`, on a connection whose transaction is yours.
