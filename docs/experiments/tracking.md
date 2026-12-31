# Entity tracking

[Experiments](../README.md#experiments)

> Takt aims to preserve vanilla behavior. Where mods change it, their behavior is the baseline.
> Any observed differences are noted below

## VMP player tracking

After VMP removes distant trackers, Takt skips the search for additions if the counts agree.
The [full-pack](../benchmarks/mod-versions.md#full-pack) test pushed 3,000 TNT near one Carpet player

| Shortcut | First scan | Repeat checks | Median tick0 |
| -------- | ---------: | ------------: | -----------: |
| Off      |     90,030 |        90,030 |      1.23 ms |
| On       |     90,030 |             0 |      1.17 ms |

The shortcut reduced checks but showed no consistent speedup. A 70 ms stall included
`NearbyEntityTracking.tick0`, but the trace didn't identify the allocation

## VMP staging

During VMP's first 200 ticks, Takt reuses each tracker's section until it crosses a boundary.
With 3,000 TNT this saved about 72 kB per pass. The timing advantage disappeared in the second half
