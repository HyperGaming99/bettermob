# Development

## Building

```bash
./gradlew build
```

produces `bettermob-paper/build/libs/bettermob-<version>.jar`. Java 21 is required; Gradle comes with the wrapper.

## Tests

```bash
./gradlew test
```

JUnit 5 tests cover the line parsers (skill steps, conditions, mob triggers, drop lines, inline skills), that every former built-in mechanic name stays registered, that the language files match and every message key exists, that the permission nodes in the code match `plugin.yml`, the boss bar title placeholders and the skill statistics. `PackFilesTest` also parses every line of the YAML files shipped in `src/main/resources` and of any pack placed under `src/test/resources/packs/` (use the usual `Mobs/`, `Items/`, `Skills/` and `DropTables/` folder names). The workflow runs `./gradlew test` on every push and pull request, and a failing test stops the build and the release.

## Threads on Fabric

Worlds, entities and inventories may only be used on the server thread. Commands, the `Server...` events of Fabric and `END_SERVER_TICK` already run there, and so does every skill line they start. Events from `api.event.player`, such as `UseEntityCallback`, also run on the client; in singleplayer that is another thread of the same game, so a handler has to return early for a client world. Code that comes from another thread goes through the scheduler:

| Call on `platform().scheduler()` | On the server thread | From another thread |
|---|---|---|
| `runOwned`, `runOwnedAt`, `runGlobal` | Runs at once | Waits for the next tick, then runs on the server thread |
| `runLater`, `runTimer`, `runGlobalTimer` | Runs on the server thread when it is due | The same |
| `runAsync` | Runs on a virtual thread | The same. Do not touch the game there, use `runGlobal` to come back |

- A task that belongs to an entity ends within a second after the entity is gone; `retired` runs once. A `runLater` task of a mob that died still runs, a timer ends.
- `SERVER_STOPPED` drops all tasks. Later calls are ignored until the next server starts, so nothing reaches another singleplayer world.
- A task that throws is logged and does not stop the tick or the other tasks.

## Fabric game tests

```bash
./gradlew :bettermob-fabric:runGameTest :bettermob-fabric-26:runGameTest
```

This starts a real dedicated server for Minecraft 1.21.11 and one for 26.3 with the mod loaded and checks what unit tests cannot: death, chunk unload and reload, a change of dimension, hits, right clicks, commands, scheduled tasks, and spawner counts through chunk reload, removal and self-removing mobs. It uses the Fabric game test server, so no `eula.txt` has to be accepted, and starts with a fresh world each time. Each server takes about a minute and at most 1.5 GB of memory. To run a single test, set `JAVA_TOOL_OPTIONS=-Dfabric-api.gametest.filter=bettermob-gametest:*long_run*`.

The `mc26` JAR is built for 26.3 and also runs on 26.4 and 26.4.1. To test one of them, set `minecraft26`:

```bash
./gradlew :bettermob-fabric-26:runGameTest -Pminecraft26=26.4.1
```

The versions are listed in `bettermob-fabric-26/build.gradle.kts`. Code for them must compile on all of them; what differs between them is in `CommandCompatibility`. For a new version, add it to the list, run the game tests and raise the upper limit in `fabric.mod.json`.

One of the tests keeps 30 mobs busy with timers, delays, hits, deaths, removals, chunk reloads and calls from other threads, and then checks that no mob, task or cooldown is left and that every skill line ran on the server thread. It runs 600 ticks by default. Before a release, run an hour of game time, which takes about two minutes per version:

```bash
BETTERMOB_SOAK_TICKS=72000 ./gradlew :bettermob-fabric:runGameTest :bettermob-fabric-26:runGameTest
```

[Fabric performance](Fabric-Performance) explains how to measure the cost of mobs, skills and reloads.

To run the game tests with BetterModel, put its Fabric JAR, Fabric Language Kotlin and Polymer for the same Minecraft version into `build/run/gameTest/mods/` of the Fabric module. The test for models then checks the real mod; without the JARs it checks that mobs work without it.

`./gradlew build` runs the game tests too, `./gradlew test` does not. The steps are shared in `bettermob-fabric/src/shared/gametest/`; each Fabric module only adds a small class in `src/gametest/` that connects them to its Minecraft version.

## Folia smoke test

The workflow `folia-smoke.yml` starts a real Folia server with the built jar and a small helper plugin (`examples/folia-smoke`) that spawns a BetterMob mob, runs a skill, damages and removes it. It fails when the log contains thread errors such as "off owning region", an exception or `SMOKE-FAIL`, or when the helper plugin never reports `SMOKE-DONE`. Pull requests into `dev`, `main` and `fixes/**` run it, the server log is kept as an artifact.

To run it by hand: build with `./gradlew publishToMavenLocal -x test`, build the helper with `mvn -f examples/folia-smoke/pom.xml -Plocal -Dbettermob.version=<version> package`, put both jars into `plugins/` of a Folia server with `eula=true` and copy `examples/folia-smoke/content/` into `plugins/BetterMob/`.

## Branches and releases

- Work happens on `dev`. Every push builds the jar and replaces the rolling pre-release `dev-build`.
- Merging `dev` into `main` with a new `version` in `build.gradle.kts` (and `plugin.yml`) creates the release `v<version>` and publishes the Maven package.
- Dev builds and releases list every commit since the last release in their notes.
- Every change is its own commit.

## Editing the wiki

The wiki pages live in the repository under `wiki/`. Change them in a pull request like code: when it lands on `dev`, the workflow `wiki-sync.yml` publishes `wiki/` to the GitHub wiki (files that are not in `wiki/` are removed from the wiki). Never edit the wiki on GitHub directly, the next sync would overwrite it. A pull request that changes behaviour updates `wiki/` in the same pull request.

## Code layout

Everything lives under `eu.northsoft.bettermob`:

| Package | Contents |
|---|---|
| (root) | `BetterMobPlugin`, the plugin class that wires everything |
| `api`, `api.event` | The public API (see [Developer API](Developer-API)) |
| `command` | `/bettermob` and its permissions |
| `mob` | Mob definitions, registry, manager (spawn, reload, killall), boss bars and listeners |
| `skill` | The skill engine, `SkillStep` parser, contexts, auras, factions |
| `skill.mechanic` | One class per mechanic behind the `Mechanic` interface |
| `skill.condition` | One class per condition behind `SkillCondition` |
| `skill.target` | One class per targeter behind `Targeter` |
| `ai` | AI goal handling and custom goals |
| `model` | BetterModel and ModelEngine hooks |
| `drop`, `item` | Drop tables and custom items |
| `pack` | Pack scanning and YAML file collection |
| `lang` | Message files and `Language:` handling |
| `debug` | The debug output |
| `stats` | Skill timing for `/bettermob stats` |
| `integration` | PlaceholderAPI |
| `service` | The API implementation |
| `util` | Scheduling helpers (Folia aware) |

## Adding a mechanic

1. Create a class in `skill.mechanic` that implements `Mechanic`. `execute(MechanicCall call)` gets the line (`call.step()`), the `SkillContext`, the resolved `Target` and the parameters (keys lower case, placeholders already replaced). Multi-target lines call it once per target.
2. Register it with its name and aliases in `BuiltinMechanics.registerAll`, for example `registry.register(new IgniteMechanic(), "ignite")`.
3. Add a test line to a pack or parser test, then document the mechanic in README and in [Skills](Skills).

Conditions and targeters work the same way: implement `SkillCondition` or `Targeter` and register it in `ConditionRegistry` or `TargeterRegistry`. Plugins that don't want to touch BetterMob can register their own mechanics through the [Developer API](Developer-API).

## Example plugin

`examples/api-example` is a separate Maven module that uses the public API, see [Developer API](Developer-API#example-plugin). The workflow publishes the build to the local Maven repository and compiles it with `-Plocal` on every push, so an API change that breaks it fails the build.

## Messages

User-facing text goes into `lang/en.yml` and `lang/de.yml`, never into the code. `LangFilesTest` fails when the two files differ or when a key used in the code is missing.
