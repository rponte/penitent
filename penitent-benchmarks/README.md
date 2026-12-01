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

## Reading the numbers

They are a single machine's, and only compare with each other: a change is measured before and after on the same
machine. The baseline and what it found are in #160.
