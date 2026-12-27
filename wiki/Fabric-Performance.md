# Fabric performance baseline

What BetterMob itself costs on a Fabric server, how it is measured and which values it should stay under. The numbers leave out what Minecraft needs for the entities and what a model mod adds.

## Baseline for v1.4.0

Measured on 27 December 2026 with an AMD Ryzen 5 2600 and 1.5 GB of heap. Each value is the lowest and the highest median of the runs: two on Minecraft 1.21.11 and three on 26.3. A server tick has 50 ms, which is 50,000 µs.

| Per server tick | 1.21.11 | 26.3 | Garbage | Target |
|---|---|---|---|---|
| 500 mobs without skills | 43 to 65 µs | 45 to 50 µs | 16 KB | 150 µs |
| 1000 mobs without skills | 114 to 139 µs | 114 to 136 µs | 32 KB | 300 µs |
| 100 typical mobs | 128 to 156 µs | 102 to 110 µs | 24 to 29 KB | 300 µs |
| 500 typical mobs | 329 to 439 µs | 299 to 389 µs | 183 to 222 KB | 1000 µs |
| 1000 typical mobs | 930 to 1247 µs | 964 to 1220 µs | 453 to 583 KB | 2500 µs |

A typical mob runs a named skill every 20 ticks. The skill has a condition, gives a potion effect, waits 5 ticks and heals up to three entities within 5 blocks. The mob also has `~onDamaged`, `~onHealth` and one phase. 1000 typical mobs need about 2 to 2.5 % of a tick.

| One skill line | Time | Garbage | Target |
|---|---|---|---|
| Any line on `@self`, without the mechanic itself | 0.2 to 2.7 µs | 0.6 KB | 5 µs |
| With `?health{h=>50%}` | 0.8 to 1.6 µs | 0.7 KB | 5 µs |
| On `@EIR{r=5}` with about 40 mobs in the chunk | 5 to 6 µs | 4.5 KB | 15 µs |

| Reload with this many mobs, skills, items and drop tables each | Time | Memory of the definitions | Target |
|---|---|---|---|
| 10 (40 files) | 14 to 26 ms | under 0.1 MB | 50 ms |
| 100 (400 files) | 39 to 50 ms | 0.6 MB | 100 ms |
| 1000 (4000 files) | 278 to 321 ms | 5.8 MB | 600 ms |

A reload runs on the server thread, so a pack with thousands of files causes a short pause. The values are for a warmed-up server; the first reload after a start can take longer.

| Memory and leftovers | Measured | Target |
|---|---|---|
| BetterMob data per living mob | 0.4 to 0.5 KB | 1 KB |
| Heap growth after 110 reloads with 1000 definitions of each kind | under 0.1 MB | 1 MB |
| Waiting tasks, mobs and cooldowns after all mobs are gone | 0 | 0 |
| Waiting tasks during one hour of game time with 30 busy mobs | at most 34 | does not grow |

## What was improved

| Per server tick, before and after | Before | After |
|---|---|---|
| 500 mobs without skills | 157 to 220 µs, 216 KB | 43 to 65 µs, 16 KB |
| 500 typical mobs | 445 to 747 µs, 401 to 439 KB | 299 to 439 µs, 183 to 222 KB |

- Every mob created a text key for its timers in every tick, even without a `~onTimer` line.
- Hits, health changes and other triggers prepared a skill run even if the mob had no line for them.
- Every skill line searched its parameters for `<arg.` in a slow way.

No memory leak was found. The leftovers of earlier versions were fixed with the scheduler and the mob lifecycle, see [Mob lifecycle](Fabric#mob-lifecycle).

## Measure again

```bash
BETTERMOB_BENCHMARK=1 JAVA_TOOL_OPTIONS='-Dfabric-api.gametest.filter=bettermob-gametest:*measure_baseline*' ./gradlew :bettermob-fabric:runGameTest
```

Use `:bettermob-fabric-26:runGameTest` for Minecraft 26.3. A run takes about two minutes and prints lines that start with `Baseline:`.

1. The test starts a dedicated server with a fresh world, loads 25 chunks and builds a pen in each.
2. It spawns 100, 500 and 1000 mobs, first without skills and then typical ones, and runs the BetterMob part of the tick directly: scheduler, timers, health and phases.
3. Every value is warmed up and then taken seven times. The line shows the median, the lowest and the highest value.
4. It measures single skill lines, the memory per mob, and reloads of packs with 10, 100 and 1000 definitions of each kind.

Times are CPU time of the server thread, so other programs disturb them less than the clock. They still vary by about a third between runs; compare several runs, and only on the same computer. The amount of garbage is almost the same in every run and shows a regression more reliably.

Two checks run with every build, on both versions: a mob without skills may create at most 100 bytes per tick, and 100 reloads must not change the number of mobs or definitions. The hour of game time is described on the [Development](Development#fabric-game-tests) page.
