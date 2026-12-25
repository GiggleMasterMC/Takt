# Takt with and without server performance mods

[Benchmarks](README.md) · [Tested mod versions](mod-versions.md#server-performance-mods)

## Test setup

Start with Fabric API and Carpet. For the second setup, add Lithium, C2ME, FerriteCore, ModernFix and VMP.
Run each setup with and without Takt. Keep the default patches on and gameplay rules off

Use the same prepared world for all runs. Copy the fixture before adding the five JARs. Update the copy's
`takt-bench-fixture.json` with the added JAR names and SHA-256 hashes. Keep the world hash and server settings
identical. The runner checks both the world and the JARs before starting

Use five Carpet players. Two walk separate routes, one fights husks, one harvests wheat and one places blocks.
Check both waypoint counts, kills, harvests and placements for each run

## Run both modes

Use the [benchmark runner](README.md#compare-builds-under-load) with the same tick probe, three physical cores and
an 8 GiB heap. Start a fresh JVM for each run. Run the control first, then Takt. Reverse the order for the second
pair. Use a separate output directory per setup and mode

```sh
python scripts/server_benchmark.py --java /jdk/bin/java --cpus 0,2,4 run \
  --fixture /bench/fixture --output /bench/capped \
  --probe build/libs/takt-benchmark-probe.jar \
  --without-takt --variant takt=/bench/takt.jar \
  --warmup 7200 --ticks 2400 --repeats 2
```

- **Capped** uses the normal 20 TPS target. The warm-up takes six minutes at that rate. Compare p99, the longest tick,
  ticks over 50 ms, CPU time and allocations per tick
- **Uncapped** adds `--sprint` for both warm-up and measurement. Divide measured ticks by elapsed seconds for TPS.
  Compare both run orders and check whether faster runs also had longer spikes

## Planned comparisons

| Setup                     | At 20 TPS     | Uncapped      |
| ------------------------- | ------------- | ------------- |
| Fabric API and Carpet     | Takt off / on | Takt off / on |
| Add five performance mods | Takt off / on | Takt off / on |

See the [full-pack results](full-pack.md) for the 152-JAR setup and the [Piglin Donjon test](piglin-donjon.md) for
the structure index
