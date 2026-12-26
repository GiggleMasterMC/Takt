# Takt with and without server performance mods

[Benchmarks](README.md) · [Tested mod versions](mod-versions.md#server-performance-mods)

Prepare the [mixed workload](README.md#compare-builds-under-load) with Fabric API and Carpet. Copy the fixture and
add Lithium, C2ME, FerriteCore, ModernFix and VMP to the copy. Add their filenames and SHA-256 hashes to its
`takt-bench-fixture.json`. Keep the world and server settings identical

Run each fixture with and without Takt in both orders. Keep the default patches on and gameplay rules off.
Use the same probe and a separate output directory per fixture and mode

```sh
python scripts/server_benchmark.py --java /jdk/bin/java --cpus 0,2,4 run \
  --fixture /bench/fixture --output /bench/capped \
  --probe build/libs/takt-benchmark-probe.jar \
  --without-takt --variant takt=/bench/takt.jar \
  --warmup 7200 --ticks 2400 --repeats 2
```

Check the five players' waypoint counts, kills, harvests and placements. At 20 TPS, warm-up takes six minutes.
Compare p99, the longest tick, ticks over 50 ms, CPU time and allocations per tick

Add `--sprint` to uncap warm-up and measurement. Divide measured ticks by elapsed seconds for TPS.
Check both pairs for longer spikes in the faster runs
