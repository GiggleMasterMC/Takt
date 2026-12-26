# Entity tracking

[Experiments](../README.md#experiments)

## VMP player tracking

VMP handles known trackers and removes those outside each player's range. After that pass every retained
tracker belongs to the in-range set. If the sizes match, skip the search for additions. Removing a departing
tracker first handles a simultaneous replacement. Returning from the whole method would skip other players
and position updates

We pushed 3,000 TNT near one Carpet player in the [full pack](../benchmarks/mod-versions.md#full-pack).
After 200 staging ticks and 60 warm-up ticks we alternated the shortcut for 30 ticks per setting in one JVM

| Shortcut | First scan | Repeat checks | Median tick0 |
| -------- | ---------: | ------------: | -----------: |
| Off      |     90,030 |        90,030 |      1.23 ms |
| On       |     90,030 |             0 |      1.17 ms |

All 60 ticks handled the same TNT UUIDs in order. Removing 500 trackers and adding one more also worked.
The first half went from 1.26 to 1.30 ms, the second from 1.20 to 1.16 ms. Only the check count held up

One 70 ms allocation stall included `NearbyEntityTracking.tick0`. That stack doesn't identify the
allocation or show that changing the iterator would help

## VMP staging

New trackers spend 200 ticks in `tickStaging`. Reuse the current section position while all three block
coordinates still map to that section. Fall back on any crossing. Three shifts took 0.82 to 0.93 ns,
XOR took 0.95 to 1.08 ns and packing took 4.30 to 4.55 ns

With the same stack we alternated 50 ticks per variant after 60 warm-up ticks. All 150,050 checks per
variant stayed within the section. Median allocation per pass fell from 1,248,320 to 1,176,200 bytes.
Median time fell from 0.948 to 0.938 ms overall but rose from 0.793 to 0.811 ms in the last 25 samples
