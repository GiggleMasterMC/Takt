# World generation and spawning

[Documentation index](../README.md) · [Piglin Donjon benchmark](../benchmarks/piglin-donjon.md)

> Takt aims to preserve vanilla behavior. Where mods change it, their behavior is the baseline.
> Any observed differences are noted below

## Chunk access

The Minecraft 26.3 GameTest server ran Lithium, C2ME, VMP and ScalableLux with Takt's opt-ins enabled

### What a lookup does

Vanilla and Lithium check four cached entries before asking the chunk holder for a future. A cache miss can still
return immediately if the future is ready. C2ME's shortcut applies only off the server thread

During a synchronous wait, `managedBlock` runs other tasks. Time in `getChunk` already includes that work

### Where to cut work

- Both [piston loops](pistons.md#branch-center-reads) reuse the block state tested by `isSticky` to avoid another
  `FULL` request
- [TNT visibility](explosions.md#visibility-between-charges) could reuse a nonempty section within one check. Damage
  callbacks can change the next result
- Lithium already reuses the last chunk for block rays. All 99 slow reads in a
  [separate burst](explosions.md#block-rays-and-chunk-reads) were first requests. The
  [activation trace](#cold-chunk-requests) shows where the time went

### Cold chunk requests

A replay of [1,200 explosions](explosions.md#chunk-activation) traced Nether chunk requests with loading enabled

| Caller and request             |   Calls | Lithium hits | Ready misses | Waits |
| ------------------------------ | ------: | -----------: | -----------: | ----: |
| Rays, 71 chunks                | 224,474 |      222,797 |        1,626 |    51 |
| Structure references, X 27..32 |       6 |            0 |            1 |     5 |
| Same references, same order    |       6 |            0 |            6 |     0 |
| Full chunks after references   |       6 |            0 |            0 |     6 |

Each of the 51 waits promoted a different chunk to `FULL`. No second ray joined a pending request, so Lithium's ray
loop still requests loading

Even with structure references ready, full access required six more promotions. Takt retains the
[structure lookup fallback](#natural-spawning-in-the-full-modpack)

### Work behind the waits

Workers loaded structure starts, converted templates and generated terrain and features during the long waits. Repeat
ticket requests came after each chunk's wait. The blast spread changed during tracing, so the trace can't assign a
cost to each task

### Restoring saved structures

Minecraft restores saved structures while reading chunk data, before `STRUCTURE_STARTS`. Timing that step alone
misses seconds of work on large fortresses and towers

An extra `FULL` request changed decoration order, RNG sequences and six block hashes. The comparison used a fixed
order for `FEATURES` before requesting `FULL`

B added verified dimensions for six fortress halls and three tower templates to `mixin.structurebounds`. Wait
measures one server-thread `FEATURES` request during the route. CPU and allocations cover the process

| Run | Wait ms | Route s | Wall s |   TPS | p95 ms | p99 ms | Max ms | CPU ms/tick | KiB/tick |
| --- | ------: | ------: | -----: | ----: | -----: | -----: | -----: | ----------: | -------: |
| 1 A |   3,250 |   14.72 |  26.79 |  89.6 |  0.356 |  0.746 | 14,783 |       12.58 |    7,718 |
| 1 B |   1,726 |   13.44 |  25.49 |  94.1 |  0.415 |  1.229 | 13,502 |       11.84 |    6,076 |
| 2 B |   1,206 |    9.60 |  21.65 | 110.9 |  0.258 |  0.525 |  9,652 |       11.39 |    5,780 |
| 2 A |   2,884 |   11.18 |  23.22 | 103.3 |  0.266 |  0.518 | 11,228 |       12.01 |    7,618 |

The nine entries avoided nine template loads and cut route time by 8.7% and 14.2%. The p99 rose in both pairs, with
two unexplained spikes outside the route. New chunks still needed the
[Sanctum conversion](#structure-template-conversion)

Every run logged the existing [missing pool](#piglin-camp-junction)

### Lighting and FULL promotion

The two-worker replay timed ScalableLux until chunks became available on the server. It excluded packet delivery

| Light path     | Chunks | Median before task | Median in task | Task time during route |
| -------------- | -----: | -----------------: | -------------: | ---------------------: |
| Saved light    |     27 |           25.41 ms |        0.95 ms |                1.84 ms |
| First lighting |     36 |            0.22 ms |        2.38 ms |              209.10 ms |

Most checks on chunks with saved light finished before the route. Scanning for light sources took only 0.24% of route
time, so the light engine and ticket path stay unchanged

#### C2ME worker count

The same route ran once per worker count on three logical CPUs. The server probe measured timings because Spark timed
out during each long route tick

| Workers | Route s | Wall s |   TPS | p95 ms | p99 ms | Max ms | CPU ms/tick | KiB/tick |
| ------: | ------: | -----: | ----: | -----: | -----: | -----: | ----------: | -------: |
|       1 |   11.61 |  23.93 | 100.3 |  0.336 |  1.099 | 11,816 |       11.82 |    5,980 |
|       2 |   10.25 |  22.49 | 106.7 |  0.355 |  0.795 | 10,482 |       11.94 |    6,098 |
|       3 |    9.29 |  21.44 | 111.9 |  0.278 |  0.470 |  9,443 |       10.38 |    6,044 |

Wait measures the delay before ScalableLux starts. Only edge checks on chunks with saved light needed lock retries

| Workers | Wait at (36, 0) | Max first light | Max edge check wait | Failed locks |
| ------: | --------------: | --------------: | ------------------: | -----------: |
|       1 |        0.073 ms |         0.92 ms |           312.87 ms |            0 |
|       2 |        0.070 ms |         5.62 ms |            31.02 ms |           35 |
|       3 |        0.066 ms |         0.87 ms |            53.22 ms |            3 |

Three workers finished fastest, but earlier two-worker runs varied by more than the gap. The scheduler stays
unchanged

### Structure template conversion

The test measured time in Minecraft's structure data fixer and bytes allocated by each calling thread. Worker times
can overlap and include first-use setup and pauses

| Namespace         | Templates | Worker ms | GiB allocated |
| ----------------- | --------: | --------: | ------------: |
| `incendium`       |         9 |     3,506 |          9.58 |
| `nova_structures` |        50 |     2,611 |          5.23 |
| `mns`             |        11 |       473 |          0.68 |
| `minecraft`       |        50 |       0.1 |         <0.01 |

Another cache would have missed all 120 distinct IDs. Converting `incendium:sanctum/top` alone took 2.33 s and
allocated 6.67 GiB. Older inputs and pack overrides still need Minecraft's data fixes

A failed diagnostic run missed 59 structures without changing the sampled block hashes, placements or RNG sequences.
The report now rejects template load errors in the server log

#### Preconverted Sanctum template

Each fresh JVM loaded the original `sanctum/top.nbt` (A) or the copy preconverted to data version 5023 (B) once. Fix
time covers only that template. CPU and KiB per tick cover the process

| Run | Fix ms | Wall s | p95 ms | p99 ms | Max ms | CPU ms/tick | KiB/tick |
| --- | -----: | -----: | -----: | -----: | -----: | ----------: | -------: |
| 1 A | 2425.8 |  22.57 |  0.195 |  0.318 | 10,581 |       12.19 |    7,777 |
| 1 B | <0.015 |  20.56 |  0.169 |  0.289 |  8,568 |       10.11 |    4,720 |
| 2 B | <0.015 |  19.72 |  0.197 |  0.311 |  7,726 |        9.77 |    4,804 |
| 2 A | 2187.6 |  22.25 |  0.222 |  0.341 | 10,243 |       10.86 |    7,739 |

Preconversion cut allocations for that call from about 6.8 GiB to 72 bytes. The tick requesting the entire region
took 19.0% and 24.6% less time

#### Remaining templates

Of 380 other Incendium templates, 376 needed conversion. Both tables show conversion time and allocations per
template after decompression, excluding placement and generation

| Incendium template             | Median ms | MiB |
| ------------------------------ | --------: | --: |
| `sanctum/bottom`               |       294 | 834 |
| `reactor/bottom_1`             |       209 | 653 |
| `castle/rooms/2x2/throne_room` |       200 | 554 |
| `arena`                        |       148 | 476 |
| `the_lab`                      |       157 | 439 |

Nine Dungeons and Taverns JARs supplied 6,204 distinct templates. The 74 newer than version 5023 stay intact

| Nova Structures template                        | Median ms |   MiB |
| ----------------------------------------------- | --------: | ----: |
| `donjon/frame/donjon_frame_3x3_foundation_1`    |     1,233 | 3,732 |
| `jungle_ruin/jungle_ruins_temple_main_bottom`   |     1,062 | 3,448 |
| `lone_citadel/frame/lone_citadel_frame_lower_1` |       885 | 2,883 |
| `remnant/desert_remnant_basement`               |       649 | 2,312 |
| `lone_citadel/frame/lone_citadel_frame_lower_7` |       538 | 1,625 |

First use can skew the results. One skeleton tower unit allocated 597 MiB on first load but only 9 MiB after warm-up

Counts include first loads of dependencies. Each coordinate marks the start of a 3x3 chunk square on both axes

| Nether route | Incendium | Nova | Largest allocation per namespace    |
| ------------ | --------: | ---: | ----------------------------------- |
| Fixed        |         9 |   50 | Reactor bottom, fortress T-junction |
| 4096         |        61 |   75 | Pipeline elbow, fortress crossing   |
| -4096        |       117 |   25 | Castle floor, piglin camp           |

At -4096, converting two castle floors (`castle/floors/2x2_l3` and `2x2_l3_alt`) allocated 787 MiB

#### Reactor, Arena and Lab

Both builds upgraded Sanctum. B also upgraded `reactor/bottom_1`, `arena` and `the_lab`.
Fix time sums worker calls. CPU and allocations cover the process

| Run | Fix ms | Wall s | p95 ms | p99 ms | Max ms | CPU ms/tick | KiB/tick |
| --- | -----: | -----: | -----: | -----: | -----: | ----------: | -------: |
| 1 A | 922.33 |  19.81 |  0.207 |  0.345 |  7,810 |        9.72 |    4,773 |
| 1 B |  0.015 |  19.23 |  0.248 |  1.872 |  7,237 |        9.14 |    4,001 |
| 2 B |  0.020 |  19.63 |  0.208 |  0.472 |  7,637 |        9.34 |    3,990 |
| 2 A | 817.76 |  19.97 |  0.187 |  0.329 |  7,973 |        9.69 |    4,802 |

Preconversion shortened the longest tick by 7.3% and 4.2%, but p99 rose in both pairs. Only the first B run had an
unexplained 120 ms spike after the load

#### Nether Fortress Overhaul halls

B preconverted five Nether Fortress Overhaul halls. Load time covers two synchronous chunk requests and excludes the
100 ticks between them

| Run | Load s | Fix ms | Wall s | p95 ms | p99 ms | Max ms | CPU ms/tick | KiB/tick |
| --- | -----: | -----: | -----: | -----: | -----: | -----: | ----------: | -------: |
| 1 A |  11.03 |  2,448 |  19.27 |  0.210 |  0.514 |  7,275 |       12.23 |    7,664 |
| 1 B |   9.06 |  0.026 |  18.60 |  0.212 |  0.540 |  6,602 |       10.75 |    5,098 |
| 2 B |   9.18 |  0.021 |  18.65 |  0.218 |  0.855 |  6,649 |       11.20 |    5,057 |
| 2 A |  11.00 |  2,489 |  19.45 |  0.202 |  0.835 |  7,458 |       12.21 |    7,565 |

Preconversion cut combined load time by 17.9% and 16.6% and process allocations by about a third. The p99 rose
slightly in both pairs

B loaded the straight hall on the first route instead of the second. The checks didn't cover template request order
outside the 53 chunks sampled for block hashes

#### First request for the straight hall

Preconversion changed the straight hall's hash but preserved its dimensions. Takt no longer recognized the template
and loaded it in full to restore a saved piece. These runs varied only the hash Takt accepted for the upgraded hall

| Hash for straight | First load | Wall s | p95 ms | p99 ms | Max ms | CPU ms/tick | MiB/tick |
| ----------------- | ---------- | -----: | -----: | -----: | -----: | ----------: | -------: |
| Original          | Saved      |  22.53 |  0.322 |  1.752 | 10,537 |       13.39 |     4.97 |
| Updated           | New        |  20.04 |  0.196 |  0.335 |  8,048 |       12.02 |     5.01 |
| Updated           | New        |  19.17 |  0.227 |  1.055 |  7,169 |       12.02 |     4.98 |
| Original          | Saved      |  18.70 |  0.196 |  0.480 |  6,707 |       11.56 |     4.76 |

Updating the hash delayed the first load until generation. The p99 change reversed with run order, so the early load
didn't consistently predict slower ticks

Takt accepts both verified hashes for the straight and crossing. Unknown bytes, failed reads and world overrides
still use the full loader

#### Piglin Camp junction

Two Piglin Camp templates in Dungeons and Taverns 6.2.0 reference the missing pool `nova_structures:hamlet/jockey`.
Switching to `nova_structures:piglin_camp/jockey` could add a piece and change later RNG draws, so conversion tests
leave the link alone

### Vertical scans

`mixin.environmentscan` reuses a block state when a vertical scan moves to the block it just tested. This requires an
unrestricted `WorldGenRegion` scan with vanilla block tests at the cursor and one step ahead. Other packs may change
those tests

Parallel runs differed in 28 of 44 chunk hashes, so timing runs requested `FEATURES` in a fixed order. Times sum
worker scans and exclude placement callbacks

| Order | Off (ms) |  On (ms) | Time saved |
| ----- | -------: | -------: | ---------: |
| A/B   | 1,709.34 | 1,141.56 |      33.2% |
| B/A   | 1,679.99 | 1,191.85 |      29.1% |

Reusing adjacent states cut block reads by 28.3% and saved time in both orders. It stays on by default

With state reuse enabled, the second comparison tested one chunk lookup per scan for the first two predicates inside
the write zone. Later tests and reads outside the zone still use the region's bounds checks and diagnostics

| Order | Per read (ms) | Per scan (ms) | Time saved |
| ----- | ------------: | ------------: | ---------: |
| A/B   |      1,101.83 |      1,016.09 |       7.8% |
| B/A   |      1,212.54 |        834.38 |      31.2% |

#### Updating only the cursor height

`python -m tools bench vertical` compared the current update with `setY`. Scan time sums worker measurements. The
longest tick includes waiting for the entire region

| Run     | Scan ms | Wall s | p99 ms | Worst tick | Max ms | CPU ms/tick | KiB/tick |
| ------- | ------: | -----: | -----: | ---------: | -----: | ----------: | -------: |
| Current | 1,006.1 |  24.18 |   0.53 |      7,365 | 12,185 |       12.20 |    7,646 |
| setY    |   972.1 |  22.61 |   0.33 |      7,321 | 10,613 |       10.30 |    7,637 |
| setY    | 1,243.9 |  24.52 |   0.39 |      7,318 | 12,521 |       12.78 |    7,749 |
| Current |   996.5 |  22.53 |   0.34 |      7,324 | 10,539 |       12.10 |    7,693 |

`setY` saved 3.4% of worker time in A/B but cost 24.8% in B/A, so the cursor update stays unchanged

#### Repeated block states

Within a scan, B reused the first predicate's result while the state stayed the same and remembered the last state
the second predicate rejected. Later predicates still run because their results can vary by position

| Run | Scan ms | Wall s | p95 ms | p99 ms | Max ms | CPU ms/tick | KiB/tick |
| --- | ------: | -----: | -----: | -----: | -----: | ----------: | -------: |
| 1 A |   830.3 |  22.01 |  0.198 |  0.303 | 10,010 |       11.84 |    7,727 |
| 1 B |   679.3 |  21.59 |  0.171 |  0.313 |  9,592 |       11.48 |    7,806 |
| 2 B |   727.4 |  21.86 |  0.175 |  0.258 |  9,866 |       10.93 |    7,662 |
| 2 A | 1,059.6 |  23.03 |  0.208 |  0.374 | 11,028 |       12.60 |    7,819 |

Reusing predicate results cut worker scan time by 18.2% and 31.4%. Other generation work shared the longest tick.
Allocation and p99 changed direction between pairs

## Saved Nether fortress chunks

A pack reload during a template read could return stale dimensions. The loader now checks the active pack before
returning

Chunky loaded 749 saved chunks with C2ME and the full pack. It generated none

| Cache | Patch | Loads | Conversions | Allocated GB | Audit max MSPT |
| ----- | ----- | ----: | ----------: | -----------: | -------------: |
| Cold  | Off   |   129 |         114 |        16.92 |         132.03 |
| Cold  | On    |    90 |          75 |        12.72 |         207.53 |
| Warm  | On    |     9 |           0 |        12.75 |          23.87 |
| Warm  | Off   |    11 |           0 |        17.24 |          65.80 |

`mixin.structurebounds` avoided 39 cold template loads and conversions and reduced allocations in both orders. Peak
tick time rose with a cold cache and fell with a warm one. No JFR trace covers the cold peak

### Cold load with path and wait tracing

Checking for generated overrides took under 4 ms per patched run. Takt still checks because caching a missing file
could hide a new template. Peak tick time varied with run order

### Carpet approach without Chunky

The fortress chunk loaded well before the Carpet spectator entered it. Neither loading nor entry showed a consistent
gain across runs

### Tick start intervals

Three of four gaps of at least 100 ms between tick starts overlapped GC. The fourth lasted 190.17 ms because the
server woke up late. Neither GC nor a synchronous chunk wait explained the delay

## Structure piece order

Sorting Donjon pieces by Y nearly tripled random lookup time and used about 98 KB per index. Some small synthetic
groups with mostly misses benefited. Alternative bounds checks showed no clear advantage, so the piece order and
checks stay unchanged

## Natural spawning in the full modpack

In the [full-pack sprint](../benchmarks/full-pack.md), `mixin.spawning` raised mean throughput by 6.8% before the
refactor and 8.3% after it. CPU and allocations fell in all four pairs. The refactor itself showed no consistent gain
and the workload couldn't isolate savings on large structures

Takt uses the ready-chunk shortcut only for a narrow set of requests. A broader check helped with four ready chunks
but slowed lookups when all five fell back

## Cartographer explorer maps

Template conversion accounted for most of the first monument and mansion chunk requests. The cost depended on offer
order and first use of Minecraft's data fixer

Each build ran once on a fresh world copy. Offer times are in milliseconds and exclude villager AI and trade
selection

| Offer           | Before | Prepared | Chunk request after | Preview after |
| --------------- | -----: | -------: | ------------------: | ------------: |
| First monument  |  5,753 |      985 |                 712 |           199 |
| First mansion   | 14,237 |    1,573 |               1,197 |           265 |
| Second monument |    461 |      269 |                  45 |           207 |
| Second mansion  |  1,304 |      567 |                 219 |           328 |

### First target chunk

Lithostitched spent 519 ms of the first monument request and 1,080 ms of the first mansion request assembling
Nova Structures pieces. The trace below covers new pack loads during each chunk request on a fresh world
with 160 mod JARs. Times overlap and are in milliseconds

| Offer           | Chunk | Pack loads | Load time | Templates absent from final pieces | Load time | Map preview |
| --------------- | ----: | ---------: | --------: | ---------------------------------: | --------: | ----------: |
| First monument  |   528 |        133 |       440 |                                 38 |       323 |         222 |
| First mansion   | 1,086 |        308 |       840 |                                182 |       735 |         301 |
| Second monument |    66 |          0 |         0 |                                  0 |         0 |         230 |
| Second mansion  |   202 |         22 |        33 |                                 14 |        21 |         354 |

### Compact templates

With `mixin.structurebounds` and `mixin.templateconversion` enabled, Takt reads dimensions and jigsaw connectors
from the shared archive. Minecraft picks the palette, shuffles connectors and loads the full template for placement.
The worker prepared 11,869 layouts across all packs. Minecraft handled 157 newer templates and two empty ones

Each run used a fresh world and JVM with 160 mod JARs. B enabled compact layouts. The server fell behind during
startup in all four runs

| Four offers and first visits |     A |     B |     B |     A |
| ---------------------------- | ----: | ----: | ----: | ----: |
| Full loads during offers     |   468 |     0 |     0 |   468 |
| Full loads during visits     |   400 |   194 |   194 |   401 |
| Offers (ms)                  | 2,989 | 1,640 | 1,424 | 2,290 |
| Target chunks (ms)           | 2,201 | 2,177 | 1,555 | 1,511 |

The first pair differed at 17 and 85 blocks in the mansion chunks. The same differences occurred between the two
B runs and the two A runs respectively. Only two leaf litter blocks fell inside piece bounds

#### Earlier two-pack prototype

The prototype read layouts from separate files. Its first mansion results varied with run order

| Offer (ms)      |     A |     B |     B |     A |
| --------------- | ----: | ----: | ----: | ----: |
| First monument  | 1,816 | 1,037 |   641 | 1,225 |
| First mansion   | 2,341 | 3,747 | 1,166 | 6,306 |
| Second monument |   366 |   597 |   553 |   647 |
| Second mansion  |   722 |   995 |   717 | 1,636 |

### Preparing pack templates at startup

Converting 9,686 templates on the server thread took 192 s. Reusing all 12,028 checks took 406 ms on the live server

`mixin.templateconversion` checks pack bytes at startup and snapshots missing inputs. One low-priority worker
converts them and replaces `cache/takt/structure-templates.zip` atomically. Minecraft loads pending templates as usual

| Smoothed tick time         | Worker                                     |
| -------------------------- | ------------------------------------------ |
| Below 25 ms or game paused | Runs normally                              |
| 25 through 40 ms           | Rests for the time spent on the last entry |
| Above 40 ms                | Pauses between entries                     |

On shutdown Takt keeps up to 256 frequently loaded pack paths in `structure-templates.zip.hot`.
Previous scores halve each time new loads are saved. Up to 8 MiB of priority conversions can serve requests
before the archive is ready

| Local run with 160 mod JARs | Server thread scan | Background work                                       |
| --------------------------- | -----------------: | ----------------------------------------------------- |
| Empty cache                 |           1,572 ms | Stopped during conversion to check cleanup            |
| 487 missing entries         |             439 ms | 487 converted, 11,541 reused in 23.2 s including scan |
| Pack reload                 |             338 ms | All 12,028 checks reused                              |
| Adding layouts to old cache |             475 ms | 16.7 s including scan, no repeat data fixes           |

Spark timed out twice after the cold start. The partial rebuild finished without timeouts

## Structure starts during spawning

After a spawn match, Minecraft skips the predicate but still requests starts for any remaining references. Other
callers can use every start, so a global early exit would be unsafe

In the loaded sprint, no read followed any of the 6,184 matches. The loop stays unchanged. The sprint didn't
reproduce the long wait seen on the live server

### Approaching an Ancient City

Restoring a saved jigsaw piece needs only its template dimensions. Takt added verified sizes for 159 Ancient City
resources. Unknown bytes, world overrides and nonstandard sources still use the full loader

One approach per build timed the first natural spawn request at each crossing in milliseconds. Spawn positions varied
within edge chunks

| Start chunk  | Visit  | Before | Verified sizes |
| ------------ | ------ | -----: | -------------: |
| (-261, -190) | First  | 360.43 |          20.53 |
| (-261, -190) | Reload |   5.26 |          11.19 |
| (-261, -166) | First  |  51.01 |          11.11 |

Verified sizes skipped template loads during restoration. The baseline was faster on the return visit with full
templates cached. Generation and placement can still require template blocks. No trace links the live six-second
spike to a specific structure

### World overrides during piece loading

When the common override directory is missing, Takt skips individual file checks for sibling pieces during one
synchronous load. Existing or inaccessible directories still require individual checks

Both builds used verified sizes. Worker times for file checks and restoration overlap the server's chunk request. All
times are in milliseconds

| Start chunk  | Visit  | Checks before / after |   File checks | Start restore | Chunk request |
| ------------ | ------ | --------------------: | ------------: | ------------: | ------------: |
| (-261, -190) | First  |               253 / 1 | 4.436 / 0.066 |  14.97 / 6.77 | 21.34 / 12.06 |
| (-261, -190) | Reload |               253 / 1 | 4.881 / 0.099 |   9.89 / 2.06 |  20.53 / 6.28 |
| (-261, -166) | First  |               242 / 1 | 2.851 / 0.080 |   6.71 / 2.69 |   8.53 / 4.91 |

One directory check replaced hundreds of file checks per load. Scheduling and other chunk work also affect request
times

A world override added between visits changed the piece dimensions without a pack reload. Removing the file and
running `/reload` restored the original dimensions. The empty directory still triggered every file check

### Nether fortress edge

Verified dimensions for three Nether Fortress Overhaul templates eliminated six lookups and cut the first spawn
request at the fortress edge from 109.26 ms to 33.82 ms

## Duplicate natural-spawn list lookups

Repeated lookups cost an estimated 0.001 to 0.003 ms/tick in the Overworld and 0.009 to 0.010 ms/tick in the Nether.
The sample included probe overhead and only 13 timed fortress duplicates. It excluded the cost of passing results to
validation, so the lookup stays unchanged

## Nether generation

The full pack generated 289 new chunks in 15.77 s. Palette reads, noise and structure work dominated the worker
samples. The profile couldn't isolate the cost of template decoding or Lithostitched

## Structure template cache during exploration

With and without ModernFix, Minecraft cached templates until resource reload. During Nether exploration, no
successful load or conversion repeated an ID, so Takt retains the cache and leaves misses on C2ME workers. Terrain
and template differences prevent isolating the cache's effect on ticks or CPU

One lookup failed. Minecraft rejected the Jigsaw replacement `minecraft:chisled_polished_blackstone` in Dungeons and
Taverns 6.2.0 at `data/nova_structures/structure/hamlet/trialspawner_magma_cube.nbt`
