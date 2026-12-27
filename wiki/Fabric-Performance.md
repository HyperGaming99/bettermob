# Fabric performance baseline

What BetterMob itself costs on a Fabric server, how it is measured and which values it should stay under. The numbers leave out what Minecraft needs for the entities and what a model mod adds.

## Baseline for v1.4.0

Measured on 27 December 2026 with an AMD Ryzen 5 2600 and 1.5 GB of heap, two runs on Minecraft 1.21.11 and two on 26.3, while other programs were running. A range shows the results of the runs. A server tick has 50 ms.

| Average per server tick | 1.21.11 | 26.3 | Garbage | Target |
|---|---|---|---|---|
| 500 mobs without skills | 45 to 70 µs | 48 to 51 µs | 16 KB | 150 µs |
| 1000 mobs without skills | 106 to 130 µs | 101 to 138 µs | 31 KB | 300 µs |
| 100 typical mobs | 132 to 149 µs | 116 to 127 µs | 19 to 22 KB | 300 µs |
| 500 typical mobs | 301 to 363 µs | 321 to 397 µs | 142 KB | 1000 µs |
| 1000 typical mobs | 994 to 1012 µs | 928 to 965 µs | 350 KB | 2500 µs |

| Most expensive tick, all mobs spawned at the same time | 1.21.11 | 26.3 | Target |
|---|---|---|---|
| 1000 mobs without skills | 0.2 ms | 0.1 to 0.2 ms | 0.5 ms |
| 100 typical mobs | 1.2 ms | 1.1 to 1.2 ms | 3 ms |
| 500 typical mobs | 4.3 to 5.7 ms | 5.3 ms | 10 ms |
| 1000 typical mobs | 15 to 21 ms | 16 ms | 30 ms |

A typical mob runs a named skill every 20 ticks. The skill has a condition, gives a potion effect, waits 5 ticks and heals up to three entities within 5 blocks. The mob also has `~onDamaged`, `~onHealth` and one phase.

The two tables belong together: 1000 typical mobs need about 2 % of a tick on average, but the tick in which all their timers run needs 30 to 40 %. Mobs that spawn or load together keep running their `~onTimer` lines in the same tick. In large groups, give them different intervals, for example `~onTimer:20` and `~onTimer:23`, and use `@EIR` in timers sparingly.

| One skill line | Time | Garbage | Target |
|---|---|---|---|
| Any line on `@self`, without the mechanic itself | 1 to 2 µs | 0.5 KB | 5 µs |
| With `?health{h=>50%}` | 0.8 to 1.6 µs | 0.6 KB | 5 µs |
| On `@EIR{r=5}` with 40 mobs in the chunk | 4 to 5 µs | 3.5 KB | 10 µs |

| Reload with this many mobs, skills, items and drop tables each | CPU time | By the clock | Memory of the definitions | Target, CPU time |
|---|---|---|---|---|
| 10 (40 files) | 18 to 27 ms | 20 to 54 ms | under 0.1 MB | 50 ms |
| 100 (400 files) | 48 to 53 ms | 50 to 82 ms | 0.6 MB | 100 ms |
| 1000 (4000 files) | 293 to 391 ms | 303 to 654 ms | 5.7 MB | 600 ms |

A reload runs on the server thread, so a pack with thousands of files causes a pause. The test files are on a RAM disk and the server is warmed up. On a real disk, and for the first reload after a start, the pause can be longer.

| Memory and leftovers | Measured | Target |
|---|---|---|
| BetterMob data per living mob | 0.4 to 0.5 KB | 1 KB |
| Heap growth after 110 reloads with 1000 definitions of each kind | under 0.1 MB | 1 MB |
| Waiting tasks, mobs and cooldowns after all mobs are gone | 0 | 0 |
| Waiting tasks during one hour of game time with 30 busy mobs | at most 34 | does not grow |

## What was improved

| Both versions, before and after | Before | After |
|---|---|---|
| 500 mobs without skills, average tick | 157 to 220 µs, 211 KB | 45 to 70 µs, 16 KB |
| 500 typical mobs, average tick | 445 to 747 µs, 392 to 429 KB | 301 to 397 µs, 142 KB |
| 500 typical mobs, most expensive tick | 7.9 to 10.7 ms | 4.3 to 5.7 ms |
| 1000 typical mobs, most expensive tick | 20 to 35 ms | 15 to 21 ms |

- Every mob created a text key for its timers in every tick, even without a `~onTimer` line.
- Hits, health changes and other triggers prepared a skill run even if the mob had no line for them.
- Every skill line searched its parameters for `<arg.` in a slow way.
- `@EIR` and the other radius targeters built the names of the dimension and the entity type again for every entity.

The values before for the most expensive tick were taken after the first three changes.

No memory leak was found. The leftovers of earlier versions were fixed with the scheduler and the mob lifecycle, see [Mob lifecycle](Fabric#mob-lifecycle).

## Measure again

```bash
BETTERMOB_BENCHMARK=1 JAVA_TOOL_OPTIONS='-Dfabric-api.gametest.filter=bettermob-gametest:*measure_baseline*' ./gradlew :bettermob-fabric:runGameTest
```

Use `:bettermob-fabric-26:runGameTest` for Minecraft 26.3. A run takes about two minutes and prints lines that start with `Baseline:`.

1. The test starts a dedicated server with a fresh world, loads 25 chunks and builds a pen in each.
2. It spawns 100, 500 and 1000 mobs, first without skills and then typical ones, and runs the BetterMob part of the tick directly: scheduler, timers, health and phases.
3. Every value is warmed up and then taken seven times. The line shows the median, the lowest and the highest value. For mobs it also shows the most expensive of 100 ticks.
4. It measures single skill lines, the memory per mob, and reloads of packs with 10, 100 and 1000 definitions of each kind.

Times are CPU time of the server thread, so other programs disturb them less than the clock. They still vary by about a third between runs; compare several runs, and only on the same computer. The amount of garbage is almost the same in every run and shows a regression more reliably.

Two checks run with every build, on both versions: a mob without skills may create at most 100 bytes per tick, and 100 reloads must not change the number of mobs, definitions or waiting tasks. The hour of game time is described on the [Development](Development#fabric-game-tests) page.
