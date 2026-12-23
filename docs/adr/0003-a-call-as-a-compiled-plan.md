# 0003. A call as a plan compiled once and run in phases

- **Status:** Accepted, 2026-12-22, after the discussion in [#518](https://github.com/rponte/penitent/issues/518).
  It supersedes the earlier design of a per-method plan in [#225](https://github.com/rponte/penitent/issues/225), and
  is implemented first, in 0.38.0, before decision 0002, whose types its slots will hold: see
  [Order](#order-with-decision-0002).
- **Module:** `penitent-core`, and `penitent-test` through it.
- **Builds on:** [0002. Each scalar Oracle type as a class of its own](0002-oracle-types-as-classes.md).

## Context

A call of a method goes through steps, some on its first call only, some on every call:

| Step | When | Where today |
|---|---|---|
| resolve the method to its routine, describe it from the dictionary | first call, and again when the routine changes ([#165](https://github.com/rponte/penitent/issues/165)) | `RoutineCall.describe`, its caches of routines and signatures |
| validate it: the arity, the `PlsqlOut`s, the types, the composites | first call | `requireToAgree`, `checkTypes`, `resolveComposites`, `RoutineValidation` |
| build its SQL and where each value is bound and read | first call, per driver | `CallPlans`, `CallPlan` ([#160](https://github.com/rponte/penitent/issues/160), [#230](https://github.com/rponte/penitent/issues/230)) |
| convert each argument, Java to JDBC | every call | `RoutineCall.toDatabase`, `ValueEncoder`, `TextConversions.toSend` |
| bind it, and register each output | every call | `RoutineCall.bindValue`, `registerOut` |
| execute | every call | `Jdbc.execute` |
| read the outputs and the return value, JDBC to Java | every call | `readOutParameters`, `ValueDecoder` |
| translate a failure, log the call, join a transaction | every call | `explainChange`, `StaleTypes`, `CallLog`, `TransactionScope` |

The steps are there, but entwined. `RoutineCall.call` does most of them in one method, deciding as it goes: on every
call it reads the method's parameters by reflection, looks up each one's `@PlsqlBoolean`, asks the connection for
its `DriverProfile`, and tells an `IN OUT` from an `IN` and a LOB from a text. `BlockCall` repeats much of it, with
its own variations. `CallPlan` already keeps what a first call decides about the SQL and the positions; nothing else
of what it decides.

Penitent's public API already names the phases a call fails in: `PlsqlFailure.Phase`'s `CONNECTION`, `DICTIONARY`,
`PREPARATION`, `EXECUTION`, `RESULT` and `TRANSACTION`. And `CallLog` already logs a call by its events: the values
sent, executing, the outputs read, completed, failed.

## Decision

Proposed: a call is a plan, compiled once per method and run in phases on every call.

<!-- snippet: untested -->
```java
/** What a method's first call decides, kept for every call after it: compiled again only when the routine changes. */
record CallPlan(CallStatement statement, Slot result, List<Slot> slots) {
}

/**
 * One argument, or the return value, resolved: where it is bound and read, its type and its place (decision 0002),
 * how its Java value becomes the type's D and back, and the literals of a flag.
 */
record Slot(int in, int out, OracleType<?> type, Where where, ToDatabase toDatabase, FromDatabase fromDatabase) {
}

/** Every call: a fixed sequence over the plan, deciding nothing. */
final class PlanRun {
    Object run(CallPlan plan, Object[] arguments, Connection connection, CallListener listener) {
        // convert → bind and register → execute → read → map, each slot by what the plan resolved
    }
}
```

1. **Compiling, once per method.** Resolve, describe, validate, and build a complete plan: each slot with its
   `OracleType`, its `Where` and its converter resolved (decision 0002), its literals, whether it is sent as a LOB from
   its size, its registration. What a call decides today on every call, as the reflection on the method, is decided
   here. A plan is compiled again when the routine changes, as a description is today.
2. **Running, on every call.** A fixed, typed sequence over the plan: convert each argument to its type's `D`, bind it
   and register each output, execute, read each output and the return value, map them to Java. It follows the plan
   and decides nothing: no `if` on a type, no reflection, no lookup.
3. **Phases, as the API names them.** The run's sequence is the phases `PlsqlFailure.Phase` already names:
   `PREPARATION` (convert, bind, register), `EXECUTION`, `RESULT` (read, map). A failure says which, as it does today.
4. **What is around a call listens to the phases,** out of the data's way, as jOOQ's `ExecuteListener`
   (`executeStart`, `bindStart`, `fetchEnd`, `exception`) and Hibernate's event listeners do: a `CallListener`, as
   [below](#the-listener).
5. **One run for a routine and a block.** `RoutineCall` compiles its plan from the dictionary, `BlockCall` from the
   block's text and its binds; the run is the same. What differs is the compiling.
6. **Not layers.** Each step is a method of the run, not a layer that calls the next through a generic abstraction.

### The listener

<!-- snippet: untested -->
```java
interface CallListener {
    // a moment, once per run, named by its side; a fact about one value, once per value, by what happened to it
    void beforeRun(CallPlan plan);                  // the plan's run starts, after it was compiled or kept
    void bound(Slot slot, Object value);
    void beforeRoundTrip(CallPlan plan);            // the statement goes to the database
    void afterRoundTrip(CallPlan plan);             // and comes back: the database's time, apart from the rest
    void outRead(Slot slot, Object value);
    void afterOuts(CallPlan plan);
    void resultRead(Object value);
    void afterRun(CallPlan plan);                   // the run succeeded
    void afterRunFailure(CallPlan plan, RuntimeException e);
}
```

The names were decided as the steps landed ([#544](https://github.com/rponte/penitent/issues/544),
[#548](https://github.com/rponte/penitent/issues/548)). The listener covers a plan's run, not its compiling, whose
diagnostics stay the call log's own. The events take the plan and the slot since step 4
([#550](https://github.com/rponte/penitent/issues/550)), when a routine and a block compile the same plan.

The run's part of `CallLog` becomes the first listener, `RunLog`, beside the plan in the proxy, as it already logged
by these events; `CallLog` keeps what the compiling logs, and the formatting. A block's checks of the types it names
are part of its compiling, as a routine's are. Timing, and the error translation that needs no other step, may
follow. A listener is internal: an application's own listeners are not proposed here.

### Why a plan, and not layers

- **The steps are not independent.** Converting needs the slot's type; binding needs what converting gave; reading
  needs what was registered. A layer that takes and gives an `Object` would lose the types of decision 0002, and pass
  between layers what the plan holds once.
- **The order is fixed.** No call needs a step replaced, reordered or added at run time; a chain that allows it would
  be flexibility no one uses.
- **The cost is on the path every call runs.** A chain of layers per call adds indirections and objects; the budget
  of decision 0002 has no room for them. A plan moves work out of that path instead: what is decided once is not
  decided again.
- **A compiler, not a stack.** The shape is a compiler's: a front end that reads the source, the dictionary or a
  block's text, and checks it, and a back end that runs what it produced. The front ends differ; the back end is one.

## What it changes

- **On every call,** what is decided now once moves out: the reflection on the method, the `@PlsqlBoolean` per
  parameter, the `DriverProfile` per call, the tests of a parameter's mode and size. Measured against the budget of
  decision 0002, it is expected to cost less, not more.
- **A first call** does what it does today, and keeps more of it.
- **`RoutineCall` and `BlockCall`** shrink to their compiling; the run, and what it fixes, is shared.
- **Each phase is tested on its own:** a plan without a database, from a description; a run against `FakeJdbc`, as
  the benchmarks do; a listener by the events it gets.
- **`penitent-test`** may stub a call at the level of its plan, which knows its slots and their types, instead of
  reading the routine again.

## Migration

In steps, each changing no behavior, each guarded by the full battery and measured against the budget of decision
0002 on the benchmarks of [#516](https://github.com/rponte/penitent/issues/516):

1. **The listener.** `CallLog`'s events become `CallListener`'s, and `RoutineCall` and `BlockCall` call it where they
   log today. A structural change, which the call log's tests guard.
2. **The plan holds more.** What a call decides on every call moves into the slot, one thing at a time: the method's
   parameters and their annotations, the driver's profile, the mode, the LOB.
3. **The run.** `RoutineCall`'s sequence becomes `PlanRun`, reading only the plan.
4. **The block.** `BlockCall` compiles a plan of its own, and runs it with `PlanRun`. Until step 5, a slot is of two
   kinds, a routine's, which binds by its description, and a block's, which binds by the type it declares or its Java
   type; the run is one ([#550](https://github.com/rponte/penitent/issues/550)).
5. **The types.** As decision 0002's steps land, a slot holds an `OracleType`, a `Where` and a typed converter.

Resolving `@PlsqlBoolean` per point into a strategy when the method is described
([#457](https://github.com/rponte/penitent/issues/457)), which #225 had planned as its fourth step, comes after steps
3 and 4: each point's strategy then has its final place, the plan's slot for a parameter, a return value and a block's
binds, and the node's description for an attribute, an element and a column, as decision 0002 draws them. Step 2 is
the plan holding what a call resolved on each call ([#546](https://github.com/rponte/penitent/issues/546)).

### Order with decision 0002

This decision is implemented before [0002](0002-oracle-types-as-classes.md): the plan's slot is where a type
resolved once is kept, so 0002's types have one place to go instead of being resolved in an argument, an attribute
and a column, and moved again. The order, each step a pull request of its own, merged before the next one starts:

1. Steps 1 to 4 of this decision: the listener, the plan holding more, the run, the block; then #457.
2. Step 5 of decision 0002, the dialect, brought forward: it does not depend on the types, and is what Oracle 11g,
   in 0.39.0, builds on.
3. Steps 1 to 4 of decision 0002: `refusal`, `checked`, the paths, the nodes; and step 5 of this decision with them.

## Alternatives considered

- **Layers, or an interceptor chain,** each step a link that calls the next, as a servlet filter chain does. It suits
  steps that are independent and replaceable; these are neither, and a chain costs on every call.
- **Keeping it as it is,** with `CallPlan` growing as a cache, one field at a time, when a benchmark finds a cost.
  It is what #160 did, and it works, but each cache is found and added apart, and `RoutineCall` keeps deciding.
- **A public listener, for an application's own,** as jOOQ's `ExecuteListener` is: timing and metrics of an
  application's calls. Not proposed now. An internal listener first, and a public one when an application needs it.
- **A plan compiled into code,** as a generated class per method. It would remove the last indirections, at the cost
  of generating and loading classes at run time; nothing measured asks for it.

## Consequences

- A call's per-call work is only what each call needs, which the plan makes visible and measurable.
- A routine and a block share how they run, and a fix in it holds for both.
- A first call keeps more; a plan is one more thing compiled again when the routine changes, as a description is.
- What is around a call is a listener, and the data's path carries only data.

## Decided after the discussion

- **Where the plan is kept,** and how it is compiled again: in `CallPlans`, as today, per method, per description of
  the routine and per connection profile, the driver's and, with decision 0002's step 5, the database's dialect. A
  plan is compiled again when the description changes, as the description is read again today.
- **A cursor's rows** are read within the `RESULT` phase, as today, without a phase or events of their own. Reading
  rows lazily is not part of this decision.
- **The transaction** stays around the run: `TransactionScope` decides on which connection a call runs, before the
  plan runs, and is not a phase.
- **The `CallListener`** is internal. A public one, for an application's own timing or metrics, waits until an
  application needs it.
