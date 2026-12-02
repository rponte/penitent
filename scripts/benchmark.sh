#!/usr/bin/env bash
# Runs penitent-benchmarks' JMH benchmarks (#160): builds the module under the benchmarks profile, starts a disposable
# Oracle 23ai, whose dictionary the proxies describe before the calls move to a fake driver, and removes it at the end.
# Arguments go to JMH, for instance -prof gc for the allocation per call. Run from the repository's root:
#
#     scripts/benchmark.sh -prof gc
set -euo pipefail

CONTAINER=penitent-benchmarks
PORT=${BENCH_PORT:-15240}

./mvnw -q -B -Pbenchmarks -pl penitent-benchmarks -am package -DskipTests

docker rm -f "$CONTAINER" >/dev/null 2>&1 || true
trap 'docker rm -f "$CONTAINER" >/dev/null 2>&1 || true' EXIT
docker run -d --name "$CONTAINER" -p "$PORT:1521" -e ORACLE_PASSWORD=bench -e APP_USER=bench \
	-e APP_USER_PASSWORD=bench gvenzl/oracle-free:23.26.4-slim-faststart >/dev/null
until docker logs "$CONTAINER" 2>&1 | grep -q "DATABASE IS READY TO USE"; do
	sleep 2
done

export BENCH_URL="jdbc:oracle:thin:@localhost:$PORT/FREEPDB1" BENCH_USER=bench BENCH_PASSWORD=bench
java -jar penitent-benchmarks/target/benchmarks.jar "$@"
