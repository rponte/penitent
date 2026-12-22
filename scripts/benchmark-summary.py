#!/usr/bin/env python3
"""Summarizes JMH's JSON results of several runs of the same benchmarks (#516).

For each benchmark: the median of the runs' scores, the spread between the lowest and the highest as a percentage of
the median, which is the noise a change is judged above, and the bytes allocated per call (gc.alloc.rate.norm), as
the median of the runs and their range: the same code allocates some tens of bytes more or less from one run to the
next, and a change is judged above that too. Usage: benchmark-summary.py run-1.json run-2.json run-3.json
"""
import json
import statistics
import sys


def main(paths):
    scores = {}
    units = {}
    allocations = {}
    for path in paths:
        with open(path) as file:
            for result in json.load(file):
                name = result["benchmark"].rsplit(".", 2)
                name = name[-2] + "." + name[-1]
                primary = result["primaryMetric"]
                scores.setdefault(name, []).append(primary["score"])
                units[name] = primary["scoreUnit"]
                # "gc.alloc.rate.norm", which JMH before 1.36 spelled with a leading "·"
                norm = next((metric for key, metric in result.get("secondaryMetrics", {}).items()
                             if key.lstrip("·") == "gc.alloc.rate.norm"), None)
                if norm is not None:
                    allocations.setdefault(name, []).append(norm["score"])
    width = max(len(name) for name in scores)
    print(f"{'Benchmark':<{width}}  {'median':>12}  {'unit':<6}  {'spread':>7}  {'B/op':>10}  {'B/op range':>17}  runs")
    for name in sorted(scores):
        values = scores[name]
        median = statistics.median(values)
        spread = (max(values) - min(values)) / median * 100 if median else 0
        allocation = allocations.get(name)
        bytes_per_call = f"{statistics.median(allocation):10.0f}" if allocation else f"{'-':>10}"
        bytes_range = f"{min(allocation):.0f}-{max(allocation):.0f}" if allocation else "-"
        print(f"{name:<{width}}  {median:12.1f}  {units[name]:<6}  {spread:6.1f}%  {bytes_per_call}  {bytes_range:>17}  "
              f"{len(values)}")


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    main(sys.argv[1:])
