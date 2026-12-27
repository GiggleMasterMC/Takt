# Takt with and without server performance mods

[Benchmarks](README.md) · [Tested mod versions](mod-versions.md#server-performance-mods)

Prepare the [mixed workload](README.md#compare-builds-under-load) with the server performance mods installed.
Use the same fixture for both comparisons. Check that the selected mods can load with the prepared world

```sh
python -m tools bench mixed --minimal --output minimal-capped
python -m tools bench mixed --output pack-capped
python -m tools bench mixed --matrix --plan
```

The minimal setup includes Fabric API and Carpet. The pack setup uses all fixture mods. Both compare a control
without Takt to the current Takt build with its default settings. Use a dedicated test pack if the two setups
would otherwise differ in gameplay or world generation

Check the five players' waypoint counts, kills, harvests and placements. At 20 TPS, warm-up takes six minutes.
Compare p99, the longest tick, ticks over 50 ms, CPU time and allocations per tick

Add `--sprint` to uncap warm-up and measurement. Divide measured ticks by elapsed seconds for TPS.
Check both pairs for longer spikes in the faster runs
