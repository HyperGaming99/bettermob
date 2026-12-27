# Feature parity: Paper and Fabric

This page lists every skill component, trigger, mechanic, targeter and condition of BetterMob and says what works on Paper and what works on Fabric. What a component does and which parameters it takes is described on the [Skills](Skills) page; this page only covers the differences.

| Sign | Meaning |
|---|---|
| ✅ | Works, with the same result as on Paper |
| ⚠️ | Works, but differs from Paper in the way the last column says |
| ❌ | Not available |

## Versions

| Platform | Versions | Skill engine |
|---|---|---|
| Paper and Folia | 1.21 and newer, Java 21 | Full engine. On Folia `settargetscore` does nothing and `score` is always false |
| Fabric | 1.21.11, Java 21 | Shared core engine |
| Fabric | 26.3, 26.4 and 26.4.1, Java 25 | Shared core engine, the same components as 1.21.11 |
| Quilt | As Fabric, through Quilt's Fabric API support | Same JAR as Fabric, not tested separately |

The page describes the `dev` branch for v1.4.0. The Fabric JARs of the v1.3.0 release have less: no named skills, no `skill`, `randomskill`, `sudoskill`, `gcd` or `delay`, and none of the mechanics `remove`, `setname`, `setgravity`, `freeze`, `potionclear`, `setrotation`, `setpitch`, `setblock`, `breakblock`, `teleporty` and `teleport`.

## Read this before you move a Paper pack to Fabric

These cases do not stop with an error. The pack loads and then behaves differently:

- **Unknown conditions count as true.** `damage{a=5} @target ?onground` always runs on Fabric. The log names each unknown condition once.
- **Lines with a trigger Fabric does not have never run**, and nothing is logged. See [Triggers only on Paper](#triggers-only-on-paper).
- **Variables are always `0`**, because the mechanics that set them are missing.
- **`loot` drops the items** at the target instead of putting them into the player's inventory.

## Changed on Fabric in v1.4.0

Until v1.3.0 some lines did something else on Fabric than on Paper. They now do the same. Check packs that were written for Fabric:

| Before, only on Fabric | Now, as on Paper |
|---|---|
| `@EIR` left the caster out and could hit dropped items | Every living entity in range, the caster too. Leave it out with `@EIR{r=5;conditions=[ - isCaster{} false ]}` |
| `@PIR` hit every player within 5 blocks | The nearest player within 10 blocks; more with `limit` |
| `@PlayersInRadius` used 5 blocks by default | 10 blocks |
| `@trigger` without a trigger skipped the line | Uses the caster |
| `~onDamaged` also ran for falling, fire and other damage without an attacker, but not for the killing hit | Runs for every hit by an entity, the killing one too |
| `~onAttack` also ran for projectiles and skill damage, but not for the killing hit | Runs for every melee hit, the killing one too |
| `~onHealth` had the attacker as `@trigger` | It has no trigger |
| A phase kept the mob's own `Skills:` and ran only `~onPhase` of its own | The `Skills:` of the phase replace those of the mob |
| `potion` without `type` gave speed | Slowness |
| `cd=`, `delay=`, `?~condition`, `castinstead` and `cancelskill` had no effect | They work |
| `model{mid=...}` and a phase with a `Model` showed the new model on top of the old one, and after a chunk reload a mob could show two | A mob shows one model, the last one that was set |
| A model that BetterModel loaded after the mob never appeared | It appears within 5 seconds |
| `~onInteract` ran twice per right click on 1.21.11 | It runs once |
| Lines behind a `delay` were dropped when the mob died | They run, for example in a `~onDeath` skill |
| A mob with an unknown `Type` became a pig on 1.21.11 | It does not spawn |

On Paper two things changed as well: the `heal` mechanic now triggers `~onHeal`, `~onHealth` and phases, and `?~condition` tests the trigger for all conditions that describe one entity, for example `?~sneaking`.

## Skill components

| Component | Paper | Fabric | Difference on Fabric | Follow-up |
|---|---|---|---|---|
| Named skills in `skills/` and packs | ✅ | ✅ | | |
| `Cooldown:` | ✅ | ✅ | | |
| `Arguments:` and `<arg.name>` | ✅ | ✅ | | |
| Inline skills `skill{s=[ ... ]}` | ✅ | ✅ | | |
| Calling a skill by its name (`my_skill @target`) | ✅ | ✅ | | |
| Line without a targeter | ✅ | ✅ | | |
| `delay 20` as its own line, `delay=` and `cd=` on a line | ✅ | ⚠️ | Waiting lines are dropped when the mob changes the dimension | [#478](https://github.com/HyperGaming99/bettermob/issues/478) |
| `?condition`, `?!condition`, `?~condition` and `?!~condition` on a line | ✅ | ✅ | | |
| Groups with `\|\|` and `&&`, `castinstead` | ✅ | ✅ | | |
| `Conditions:` | ✅ | ⚠️ | Only the conditions [listed below](#conditions) | [#479](https://github.com/HyperGaming99/bettermob/issues/479) |
| `TargetConditions:` | ✅ | ⚠️ | `health` tests the trigger, on Paper the caster. There is no obstructing block to test | [#479](https://github.com/HyperGaming99/bettermob/issues/479) |
| Variables (`<skill.x>`, `<var.x>`, `<target.var.x>`) | ✅ | ❌ | No mechanic can set them, they are always `0` | [#478](https://github.com/HyperGaming99/bettermob/issues/478) |
| `<caster.name>` and `<target.name>` | ✅ | ⚠️ | Only in `message`, `actionbar` and conditions | [#478](https://github.com/HyperGaming99/bettermob/issues/478) |
| Other placeholders (`<caster.damage>`, `<caster.l.x>`, `<caster.mythic_type>`, `<caster.itemnbt.x>`, PlaceholderAPI) | ✅ | ❌ | Stay in the text as they are | [#478](https://github.com/HyperGaming99/bettermob/issues/478) |
| Phases: `Health`, `Display`, `Model`, `OnStart` and `Skills` | ✅ | ✅ | | |
| Phases: `Options` and `Equipment` | ✅ | ❌ | The mob keeps its own values | [#481](https://github.com/HyperGaming99/bettermob/issues/481) |
| Unknown names | ✅ | ⚠️ | A line with an unknown targeter is skipped; Paper uses the default target | [#479](https://github.com/HyperGaming99/bettermob/issues/479) |
| Custom mechanics, conditions, targeters and triggers from other plugins or mods | ✅ | ❌ | There is no extension API yet | [#480](https://github.com/HyperGaming99/bettermob/issues/480) |

## Triggers

### Triggers on both platforms

| Trigger | Paper | Fabric | Difference on Fabric |
|---|---|---|---|
| `~onSpawn` | ✅ | ✅ | |
| `~onLoad` | ✅ | ⚠️ | Also runs when the mob changes the dimension |
| `~onInteract` (`~onRightClick`) | ✅ | ✅ | |
| `~onDamaged` (`~onHurt`) | ✅ | ⚠️ | Runs after the damage, on Paper before it. A `heal` there cannot save the mob from the killing hit |
| `~onAttack` | ✅ | ⚠️ | Runs after the damage, on Paper before it |
| `~onDeath` | ✅ | ✅ | |
| `~onTimer` | ✅ | ✅ | |
| `~onHealth` | ✅ | ✅ | |
| `~onHeal` | ✅ | ✅ | |
| `~onPhase` | ✅ | ✅ | |

Follow-up for the differences: [#477](https://github.com/HyperGaming99/bettermob/issues/477).

### Triggers only on Paper

A line with one of these triggers loads on Fabric without a warning and never runs. Follow-up: [#477](https://github.com/HyperGaming99/bettermob/issues/477), for the item triggers [#481](https://github.com/HyperGaming99/bettermob/issues/481).

| Area | Triggers |
|---|---|
| Targeting and combat | `~onTarget`, `~onLoseTarget`, `~onEnterCombat`, `~onExitCombat`, `~onKill`, `~onShoot` |
| Other mob triggers | `~onSignal`, `~onDespawn`, `~onMove` |
| Items | `~onUse`, `~onSwing` (`~onLeftClick`), `~onPressF` (`~onSwapHands`), `~onPickup` (`~onItemPickup`), `~onDrop` (`~onItemDrop`), `~onEquip` |

## Mechanics

### Mechanics on both platforms

| Mechanic | Paper | Fabric | Difference on Fabric |
|---|---|---|---|
| `skill` | ✅ | ✅ | |
| `randomskill` | ✅ | ✅ | |
| `sudoskill` | ✅ | ✅ | |
| `cancelskill` | ✅ | ✅ | |
| `gcd` | ✅ | ✅ | |
| `damage` | ✅ | ✅ | |
| `heal` | ✅ | ✅ | |
| `message` (`msg`) | ✅ | ⚠️ | No PlaceholderAPI |
| `actionbar` (`actionmessage`) | ✅ | ⚠️ | No PlaceholderAPI |
| `sound` | ✅ | ✅ | |
| `model` | ✅ | ✅ | Needs BetterModel for Fabric |
| `loot` | ✅ | ⚠️ | Always drops at the target instead of giving to the player; `vanilla`, `lootingmodifier` and `mode` are ignored |
| `velocity` | ✅ | ✅ | |
| `potion` | ✅ | ⚠️ | An unknown effect is not logged |
| `potionclear` (`removepotion`) | ✅ | ✅ | |
| `ignite` | ✅ | ✅ | |
| `freeze` | ✅ | ✅ | |
| `remove` | ✅ | ✅ | |
| `setname` | ✅ | ✅ | |
| `setgravity` | ✅ | ✅ | |
| `setrotation` | ✅ | ✅ | |
| `setpitch` | ✅ | ✅ | |
| `setblock` | ✅ | ⚠️ | An unknown block is not logged |
| `breakblock` | ✅ | ✅ | |
| `teleport` | ✅ | ⚠️ | Only to an entity in the same dimension |
| `teleporty` (`tpy`) | ✅ | ⚠️ | The height is not limited to the world |
| `lightning` | ✅ | ✅ | |
| `fakelightning` | ✅ | ✅ | |

Follow-up for the differences: [#478](https://github.com/HyperGaming99/bettermob/issues/478), for `loot` [#482](https://github.com/HyperGaming99/bettermob/issues/482).

### Mechanics only on Paper

Fabric logs each of these once as unknown and goes on with the next line. Follow-up: [#478](https://github.com/HyperGaming99/bettermob/issues/478).

| Area | Mechanics |
|---|---|
| Skill flow | `cancelevent`, `signal`, `onchat`, `raytraceto`, `totem` |
| Auras | `aura`, `ondamaged`, `onattack`, `ontick`, `ondeath`, `onshoot` |
| Variables and counters | `setvariable`, `variableset`, `setvar`, `addvariable`, `variableadd`, `subtractvariable`, `variablesubtract`, `variablemath`, `variableunset`, `unsetvar`, `unsetvariable`, `killcount`, `settargetscore` |
| Combat | `shoot`, `projectile`, `explosion`, `fakeexplosion`, `stun`, `setnodamageticks` |
| Movement | `throw`, `lunge`, `pull`, `propel`, `recoil`, `spin`, `look`, `teleportto`, `tpt`, `mounttarget`, `dismount`, `dismountall` |
| Entities | `summon`, `setspeed`, `setai`, `scale`, `glow`, `equip`, `addtag`, `removetag`, `brightness`, `displaytransformation`, `setdisplayentityitem` |
| Player display | `title`, `sendtitle`, `bossbar`, `jsonmessage`, `jsonmsg`, `speak`, `blackscreen` |
| Items | `giveitem`, `takeitem`, `setitemnbt`, `setlore`, `consumeslot`, `consumehelditem` |
| Particles and effects | `effect:particles`, `effect:particle`, `e:p`, `particles`, `effect:particlering`, `effect:particleline`, `particleline`, `effect:particlebeam`, `particlebeam`, `effect:particlesphere`, `particlesphere`, `effect:particlehelix`, `particlehelix`, `effect:firework`, `firework`, `effect:blockmask`, `blockmask` |
| World and server | `command`, `setchunkforceloaded` |
| Models | `state`, `animation`, `modifystate`, `tint`, `glowbone`, `partvis`, `partvisibility`, `meg:setitemmodel`, `setitemmodel`, `lockmodel`, `bodyrotation`, `mountmodel`, `dismountallmodel` |
| ModelEngine, a Bukkit plugin | `modelengine`, `defaultstate` |
| Pet names from other packs | `setlivingpet`, `setpet`, `givepet`, `petname`, `petfollow`, `petbuff`, `petdamage`, `petdespawn`, `petexperience`, `evolvepet`, `droppetitem`, `droppetinventory` |

## Targeters

### Targeters on both platforms

| Targeter | Paper | Fabric | Difference on Fabric |
|---|---|---|---|
| `@self` (`@caster`, `@mob`) | ✅ | ✅ | |
| `@trigger` (`@target`) | ✅ | ✅ | |
| `@EntitiesInRadius` (`@EIR`, `@LivingEntitiesInRadius`, `@LEIR`) | ✅ | ✅ | |
| `@PlayersInRadius` | ✅ | ✅ | |
| `@PIR` | ✅ | ✅ | |

`limit`, `sort` and `conditions=[ ... ]` work on both platforms. Inside `conditions`, Fabric knows the conditions [listed below](#conditions-on-both-platforms).

### Targeters only on Paper

Fabric logs each of these once as unknown and skips the line. Follow-up: [#479](https://github.com/HyperGaming99/bettermob/issues/479).

| Area | Targeters |
|---|---|
| Entities | `@EntitiesNearOrigin`, `@ENO`, `@LivingInCone`, `@LIC`, `@owner`, `@parent`, `@children` |
| Locations | `@origin`, `@Location`, `@SelfLocation`, `@TargetLocation`, `@TL`, `@TriggerLocation`, `@Forward`, `@ObstructingBlock` |
| Models | `@ModelPart`, `@ModelPassengers`, `@mountedmodel` |

### Targeters only on Fabric

| Area | Targeters |
|---|---|
| Nearest player within `r` blocks (default 32) | `@NearestPlayer`, `@p` |

## Conditions

### Conditions on both platforms

| Condition | Paper | Fabric | Difference on Fabric |
|---|---|---|---|
| `chance` | ✅ | ✅ | |
| `health` | ✅ | ✅ | |
| `distance` | ✅ | ⚠️ | Without a trigger it is false; Paper then uses the mob's current target |
| `offgcd` | ✅ | ✅ | |
| `skilloncooldown` | ✅ | ✅ | |
| `stringequals` (`stringeq`) | ✅ | ⚠️ | Variables are always `0`, no PlaceholderAPI |
| `isplayer`, `iscaster`, `ismob` | ✅ | ✅ | Only inside `conditions=[ ... ]` of a targeter, on both platforms |

Follow-up for the differences: [#479](https://github.com/HyperGaming99/bettermob/issues/479).

### Conditions only on Paper

Fabric logs each of these once as unknown and treats them as **true**, so the line runs. Follow-up: [#479](https://github.com/HyperGaming99/bettermob/issues/479).

| Area | Conditions |
|---|---|
| Caster and target | `onground`, `sneaking`, `crouching`, `moving`, `ismoving`, `gamemode`, `holding`, `lineofsight`, `los`, `fieldofview`, `boundingboxesoverlap`, `owner`, `mythicmobtype`, `mobtype`, `faction`, `hastag`, `hasaura` |
| World | `world`, `biome`, `time`, `day`, `outside`, `onblock`, `blocktype`, `playerwithin`, `playersinradius` |
| Variables and counters | `variable`, `varequals`, `variableequals`, `variableisset`, `variableinrange`, `score`, `killedmob`, `killedmobs` |
| Models | `modelhaspassengers`, `ridingmodel`, `mounted` |
| WorldGuard, a Bukkit plugin | `region` |

## Keeping this page correct

`FeatureParityDocTest` runs in `bettermob-paper` and in both Fabric modules. It fails when a trigger, mechanic, targeter or condition is added, removed or renamed in the code and not in the tables here. The differences in the last column are not checked by it; change them together with the code.
