# Takt with and without server performance mods

[Benchmarks](README.md) · [Tested mod versions](mod-versions.md#server-performance-mods)

Use one [mixed workload](README.md#compare-builds-under-load) for both comparisons.
Check that both mod sets can load the world

```sh
python -m tools bench mixed --minimal --output minimal-capped
python -m tools bench mixed --output pack-capped
python -m tools bench mixed --matrix --plan
```

The minimal setup uses Fabric API and Carpet. The full setup loads every fixture mod.
Both compare default Takt settings against a server without Takt. Use a dedicated test pack if
removing mods would change gameplay or world generation

Check the five players' waypoint counts, kills, harvests and placements. At 20 TPS, warm-up takes six minutes.
Compare p99, the longest tick, ticks over 50 ms, CPU time and allocations per tick

Add `--sprint` to uncap warm-up and measurement. Divide measured ticks by elapsed seconds for TPS.
Check both pairs for longer spikes in the faster runs
