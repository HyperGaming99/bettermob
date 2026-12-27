# Fabric and Quilt

This guide covers the Fabric mod for Minecraft **1.21.11**, **26.3**, **26.4** and **26.4.1**, including singleplayer and dedicated servers. Fabric support is still in early access; use a test world and keep a backup before upgrading a production server.

For Paper or Folia, use the plugin JAR and follow [Installation](Installation). Do not put the Paper plugin JAR in a Fabric `mods/` folder.

## Support matrix

| Minecraft | Java | Fabric API used for the build | BetterMob release artifact |
|---|---:|---|---|
| 1.21.11 | 21 | 0.141.6+1.21.11 | `bettermob-fabric-mc1.21-<version>.jar` |
| 26.3 | 25 | 0.165.0+26.3 | `bettermob-fabric-mc26-<version>.jar` |
| 26.4, 26.4.1 | 25 | 0.170.1+26.4.1 for the tests | The same `mc26` file |

There is one file for 1.21.11 and one for 26.3 to 26.4.1. Minecraft 26.4 and 26.4.1 need BetterMob v1.4.0 or a dev build; v1.3.0 stops there with an error, because Minecraft changed its command classes. Fabric API needs Fabric Loader 0.19.3 or newer on 26.3 and 0.20.0 or newer on 26.4 and 26.4.1; the tests run with 0.20.1. Fabric Loader and Fabric API must also match that Minecraft version. The v1.3.0 release was built with Fabric Loader 0.20.1. Quilt users need the Quilt Loader and its Fabric API compatibility layer for the matching Minecraft version; check Quilt compatibility for that game build before deploying.

BetterMob is in early access on Fabric. [Feature parity](Feature-Parity) lists every trigger, mechanic, targeter and condition with its state on Paper and Fabric. The v1.3.0 release is the latest published release; the `dev` branch for v1.4.0 has additional Fabric mechanics that are not in v1.3.0 yet.

## Install

1. Back up the world and stop the game or server.
2. Install Fabric Loader for the Minecraft version in the support matrix. Use Java 21 for Minecraft 1.21.11 and Java 25 for Minecraft 26.3 and newer.
3. Install the matching Fabric API mod.
4. Download the matching `bettermob-fabric-...jar` from the [GitHub Releases](https://github.com/HyperGaming99/bettermob/releases) page and put it in `mods/` next to Fabric API.
5. Start the game or server once. BetterMob creates `config/bettermob/`, the `mobs/` and `skills/` folders, and sample mob definitions. Create `items/` and `droptables/` when you add files; `spawners.yml` and `config.yml` are optional.

For singleplayer, install the mods into the `mods/` folder of the Fabric game instance you launch. For a dedicated server, install them on the server. BetterModel is optional; install the Fabric version of BetterModel on the sides required by its own instructions if you want model rendering. ModelEngine, WorldGuard and PlaceholderAPI are Bukkit/Paper integrations and do not provide those features on Fabric.

## Data folders

Fabric reads BetterMob data from `config/bettermob/` relative to the game or server directory:

```text
config/bettermob/
├── mobs/
├── skills/
├── items/
├── droptables/
├── packs/
├── config.yml       # optional; DisabledPacks
└── spawners.yml     # optional
```

Mob definitions are read from `mobs/`; named skill definitions from `skills/`; item definitions from `items/`; and drop tables from `droptables/`. A pack is a directory under `packs/` with any of those content folders inside it. Folder names are case-insensitive, YAML files are discovered recursively, and duplicate IDs keep the first definition loaded. The top-level folders load before packs; pack folders load alphabetically.

Example pack layout:

```text
config/bettermob/packs/ruins/
├── Mobs/guardian.yml
├── Skills/guardian_skills.yml
├── Items/relic.yml
└── DropTables/guardian.yml
```

To disable a pack, add its folder name to `DisabledPacks` in `config/bettermob/config.yml`:

```yaml
DisabledPacks:
  - ruins
```

`/bettermob packs` lists detected packs and whether they are enabled.

## YAML examples

### Mob and inline skill lines

Fabric runs mechanics directly from a mob's `Skills:` list and loads reusable named skills from `skills/` and pack `Skills/` folders. For example, save this as `config/bettermob/mobs/ruins_guardian.yml`:

```yaml
Type: ZOMBIE
Display: '&6Ruins Guardian'
Health: 32
Damage: 6
Skills:
  - sound{s=entity.zombie.ambient;p=1.0;v=1.0} @self ~onSpawn
  - damage{amount=4} @target ~onAttack
  - loot{table=guardian_drops} @self ~onDeath
  - skill{s=guardian_burst;hit=6} @target ~onAttack
```

Save this as `config/bettermob/skills/guardian_burst.yml`:

```yaml
guardian_burst:
  Cooldown: 3
  Arguments:
    hit: 4
  Skills:
    - damage{amount=<arg.hit>} @target
    - delay 10
    - sound{s=entity.zombie.ambient;p=1.0;v=1.0} @self
```

`skill{s=guardian_burst;hit=6}` calls the named skill and overrides its default `hit` argument. Named skills can call other named skills, use inline skills such as `skill{s=[ - sound{s=entity.zombie.ambient} @self ]}`, and use `Conditions`, `TargetConditions` and `Cooldown`. `delay <ticks>` pauses the remaining lines and resumes them on a later server tick.

Fabric supports a subset of the Paper mechanics, triggers, conditions and targeters. `setblock` and `breakblock` act on the block at the target location; `breakblock` drops nothing unless `usetool=true`. `teleport` moves the caster to an entity in the same dimension and keeps its facing. A mechanic or targeter that Fabric does not know is logged once and skipped. Check [Feature parity](Feature-Parity) before you move a complex pack.

### Custom item definition

Save as `config/bettermob/items/relic.yml`:

```yaml
ancient_relic:
  Id: PRISMARINE_SHARD
  Display: '&bAncient Relic'
  Model: 0
  Lore:
    - '&7Recovered from the ruins'
```

`Id` is a vanilla item ID (a namespace such as `minecraft:` is optional). `Model` sets custom model data; the matching client resource pack is still required for a custom appearance. Item definitions can be referenced by Fabric drop tables. Item-trigger skills are not executed by the current Fabric item implementation.

### Drop table

Save as `config/bettermob/droptables/guardian.yml`:

```yaml
guardian_drops:
  MinItems: 0
  MaxItems: 2
  Drops:
    - ancient_relic 1 0.35
    - minecraft:rotten_flesh 1to3 0.75
    - exp 2to5 1
```

Each line is `item amount chance`. Amount can be a number or range such as `1to3`; chance can be a decimal from 0 to 1 or a percentage. Use a custom item ID from `items/`, a Minecraft item ID, or `exp`/`experience` for experience. The table can be used by a mob's `Drops:` field or the `loot{table=...}` mechanic.

### Spawner

Spawner definitions live in `config/bettermob/spawners.yml`. The `world` value is the namespaced dimension ID, for example `minecraft:overworld`:

```yaml
ruins_guard:
  mob: ruins_guardian
  world: minecraft:overworld
  x: 120
  y: 64
  z: -30
  radius: 5
  interval: 30
  max: 3
  player-range: 32
```

The mob ID must exist in `mobs/` or an enabled pack. A spawner waits until its chunks are loaded and a player is within range.

`max` counts every living mob of the spawner, also those whose chunk is currently unloaded. The count is kept like this:

| Case | What happens to the count |
|---|---|
| A chunk unloads and loads again | Unchanged. The mob carries the tag `bettermob.spawner.<id>` and is never counted twice |
| The mob dies, despawns or is removed, also by its own `~onSpawn` skill | It is taken off the count at once |
| `/bettermob reload` | Count and remaining interval are kept, also when the reload is rejected |
| A spawner is removed from `spawners.yml` and added again later | Its mobs in loaded chunks are searched by tag and counted before it spawns anything; the others count again when their chunk loads |
| The server stops, or you switch the singleplayer world | The count is cleared and rebuilt from the tags as mobs load. Mobs that wandered away from the spawner only count again once their chunk loads, so there can be more than `max` for a while |

## Commands and reloads

Fabric provides `/bettermob` and `/bm`:

- `/bettermob spawn <mob>` spawns a loaded mob definition at the command source.
- `/bettermob packs` lists packs.
- `/bettermob reload` reloads mobs, skills, items, drop tables and spawners.
- `/bettermob reload verbose` prints the detailed reload report.

A reload is all or nothing. BetterMob reads every file first and only then swaps mobs, skills, items, drop tables and spawners together. If one of them has an error, nothing changes: the last valid state stays active, spawner counters included, and the command lists each error with its file, the path inside the file and the reason (the first five, or all of them with `verbose`; the server log always has all):

```text
BetterMob was not reloaded: 2 error(s). The last valid state stays active.
  ! skills/burst.yml: expected <block end>, but found '<block mapping start>' (line 4, column 4)
  ! spawners.yml [camp.world]: is required
```

| Rejects the reload | Only logs a warning |
|---|---|
| A YAML file that cannot be read or parsed, `config.yml` included | An invalid skill or drop line; the rest of the definition loads |
| A file whose top level is text or a list instead of keys | An ID that is defined twice; the first one wins |
| An ID without indented fields below it, usually an indentation mistake | |
| A mob with an empty `Type`, an item with a missing, empty or unknown `Id`, a drop table without a `Drops` list, a spawner without `mob` or `world` | A mechanic, targeter or condition Fabric does not know (logged when the skill runs) |

At server start there is no earlier state to keep, so BetterMob logs the same errors, skips the broken parts and loads the rest.

There is no Fabric `/bettermob validate` command yet. Check the server log after startup and reload for parse errors, duplicate IDs, unknown item IDs and unsupported skill lines.

## Models with BetterModel

BetterModel is the only optional mod BetterMob works with on Fabric. Without it, everything else works the same; the mobs just look like their vanilla `Type`. BetterMob only calls BetterModel when the mod is installed, and an error in BetterModel is logged and does not stop the mob or its skills.

| Case | What happens | In the log, once |
|---|---|---|
| BetterModel is not installed, or its JAR is disabled | Vanilla look | `BetterModel is not installed. Mobs appear without a model` |
| The installed version does not fit | Vanilla look | `BetterModel <version> does not fit this version of BetterMob (...)` |
| The model does not exist or loads later | Vanilla look. BetterMob tries again every 5 seconds, so the model appears as soon as BetterModel has it | `BetterModel has no model '<id>' or has not loaded it yet` |
| BetterModel fails while it looks up or shows a model | Vanilla look, the mob and its skills go on | `BetterModel could not ...` with the error |
| BetterModel is reloaded | The mob shows its model again within 5 seconds | |
| `/bettermob reload` changes `Model` | Living mobs switch to the new model | |
| A phase has its own `Model`, or a skill runs `model{mid=...}` | It replaces the model of the mob. A mob shows one model at a time | |
| A chunk or the server is loaded again | The mob shows the model of its definition or phase. A model from `model{mid=...}` is not kept; use `~onLoad` to set it again | |

A mob without a `Model` line uses its own ID as the model ID. If there is no such model, nothing is logged, and BetterMob leaves models alone that another mod gave to it.

Tested with BetterModel 2.2.0 on Minecraft 1.21.11 and 3.9.0 on 26.3. Both need Fabric Language Kotlin and Polymer. Models are not tested on 26.4 and 26.4.1 yet, because there is no stable BetterModel release for them.

## Mob lifecycle

A BetterMob carries the tag `bettermob.mob.<id>`, so it stays a BetterMob after the world is saved and loaded. Skill state means cooldowns, the global cooldown, auras and entity variables.

| Case | The mob | Its skill state |
|---|---|---|
| Death, `remove`, despawn | Taken off the list of active mobs | Cleared once the entity has left the world |
| Chunk unload | Taken off the list | Cleared |
| Chunk load, server start | Registered once, `~onLoad` runs once and the phase is restored without its start skills | Starts empty |
| Change of dimension | Registered again in the new dimension, `~onLoad` runs | Kept |
| Server stop | All mobs are taken off the list | Cleared |

Lines behind a `delay` still run after the mob has died, so a `~onDeath` skill can last longer than the mob. When the mob is removed, unloads or changes the dimension, its waiting lines are dropped within a second. Everything that is still waiting is dropped when the server stops.

A mechanic that fails is logged once with its error. The other lines and the server go on.

## Moving a Paper setup to Fabric

1. Stop both servers and back up the Paper world and `plugins/BetterMob/` folder.
2. Install the correct Fabric mod and dependencies as described above.
3. Copy supported `mobs/`, `items/`, `droptables/` and `packs/` content from `plugins/BetterMob/` into `config/bettermob/`. Copy `spawners.yml` only after updating each `world` to the Fabric dimension ID, such as `minecraft:overworld`.
4. Keep a test copy of the pack first. Copy `skills/` and pack `Skills/` folders too; replace Paper-only mechanics, targeters, conditions, integrations and mob options. Fabric supports named skills and direct mob skill lines, but only the supported Fabric subset.
5. Start the Fabric server, run `/bettermob packs`, `/bettermob reload verbose`, and `/bettermob spawn <mob>`, then test each trigger in a disposable world.

Paper configuration is not a drop-in Fabric configuration. Do not copy Paper's `config.yml` or assume that model integrations, AI goals, item event skills, permission nodes, placeholders, WorldGuard regions or Paper commands carry over.

## Current Fabric limitations

- Fabric runs the shared core skill engine, not the full Paper skill registry. [Feature parity](Feature-Parity) shows what is missing.
- Custom item definitions can be used for drops, but item trigger skills are not wired up yet.
- Model support is through BetterModel-Fabric when installed. ModelEngine, WorldGuard, PlaceholderAPI and Folia are Paper/Bukkit integrations.
- The Fabric mod does not expose Paper's `/bettermob validate` or Paper plugin commands and permissions.
- Mob AI goals, plugin integrations and some Paper mob options do not have Fabric equivalents; check them on the [Feature parity](Feature-Parity) page and in a test world.

If the mod fails to load, first confirm the Minecraft version matches the JAR, Fabric API and Loader. Then check Java (`java -version`), the server log, and that BetterMob is in `mods/` rather than `plugins/`. For content issues, confirm IDs and folder names, run `/bettermob reload verbose`, and test one mob definition without optional features.
