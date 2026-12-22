#!/usr/bin/env bash
# Runs every benchmark of penitent-benchmarks three times, as a baseline or a step of architecture decision 0002 is
# measured (#516): each run on a new database, with the allocation per call (-prof gc), into
# target/benchmarks/run-<n>.json; then prints, for each benchmark, the median of the runs, their spread and the bytes
# per call. Compare two such summaries taken on the same machine, with nothing else running. Arguments go to JMH, for
# instance a benchmark's name to run only it. Run from the repository's root:
#
#     scripts/benchmark-baseline.sh
#     RUNS=5 scripts/benchmark-baseline.sh CallBenchmark
set -euo pipefail

RUNS=${RUNS:-3}
OUT=target/benchmarks
mkdir -p "$OUT"
rm -f "$OUT"/run-*.json

for run in $(seq 1 "$RUNS"); do
	echo "== run $run of $RUNS"
	scripts/benchmark.sh -prof gc -rf json -rff "$OUT/run-$run.json" "$@"
done

python3 scripts/benchmark-summary.py "$OUT"/run-*.json
