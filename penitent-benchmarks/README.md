# Penitent benchmarks

JMH benchmarks of a call's own cost ([#160](https://github.com/rponte/penitent/issues/160)): what the library does
per call, apart from the database's work. Not published, and not built by default: the module only exists under the
`benchmarks` profile.

## How they measure

As HikariCP measures its pool, against a driver that does nothing:

1. The proxies describe their routines against a real Oracle, a disposable 23ai container, so that the dictionary is
   read and cached as on a warm application.
2. Then `SwitchableDataSource` hands out the connections of `FakeJdbc`: proxies of Oracle's JDBC interfaces, whose
   statements bind, run and close without a database, and answer each output with a value given in advance. Each
   scenario's result is checked on the fake before it is measured, so a benchmark never measures a call that failed.
3. `CallBenchmark.jdbc` does the same work with JDBC by hand on the same fake: the floor under the library's cost.

## What they measure

| Benchmark | Scenarios |
|---|---|
| `CallBenchmark` | JDBC by hand (the floor), a scalar by position and by name, an `OUT`, a cursor of ten rows |
| `JsonCallBenchmark` | Oracle's `JSON` type sent and read back, and as an `IN OUT`, with drivers 19 and 23 |
| `ScalarTypesBenchmark` | a scalar of each family sent and read back by one call: a `NUMBER`, a `VARCHAR2`, a `DATE`, a `TIMESTAMP WITH TIME ZONE`, an `INTERVAL DAY TO SECOND`, a `BOOLEAN`; and a `NUMBER` `IN OUT` |
| `CompositeBenchmark` | an OBJECT, and a `TABLE OF NUMBER` of 3 and of 1,000 elements, sent and read back |
| `FirstCallBenchmark` | a method's first call against the real database, describe and validation included, for a scalar and an OBJECT, in single-shot mode |

The fake driver answers each output with what Oracle's own driver gave for it against the database, captured as a
benchmark starts, and builds what a call sends of an OBJECT or a collection with Oracle's own connection: the library
reads and writes the driver's own objects, as it does against Oracle.

## Running them

You need Java 21 and Docker. From the repository's root:

```
scripts/benchmark.sh -prof gc
```

The script builds the module, starts the database, runs JMH with the arguments given, and removes the container.
`-prof gc` adds the allocation per call; `-prof jfr` records a profile to look into it. A single benchmark, with fewer
iterations:

```
scripts/benchmark.sh CallBenchmark.scalarByPosition -wi 1 -i 2
```

## A baseline, and a change against it

Each step of [architecture decision 0002](../docs/adr/0002-oracle-types-as-classes.md) and
[0003](../docs/adr/0003-a-call-as-a-compiled-plan.md) is measured against a baseline taken on `main` before it, on the
same machine, with nothing else running ([#516](https://github.com/rponte/penitent/issues/516)):

```
scripts/benchmark-baseline.sh
```

It runs every benchmark three times, each on a new database, with `-prof gc`, and prints for each one the median of
the runs, their spread, which is the noise a change is judged above, and the bytes allocated per call, as the median of
the runs and their range. Run it on `main` and on the change, and compare the two summaries. `RUNS=5` runs it more times; a benchmark's name runs only that one.

A step's budget: no byte more per call on a scalar path, and none per element of a collection or row of a cursor,
beyond the range the same code allocates in from one run to the next, some tens of bytes; at most 10% or 50 ns more
per call, whichever is larger, and only beyond the spread. A first call is expected to cost
less, not more.

## Reading the numbers

They are a single machine's, and only compare with each other: a change is measured before and after on the same
machine. The first baseline and what it found are in #160; the one before the architecture decisions, in #516.
