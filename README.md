# hunterbuddy-baritone

Fork of Baritone for **Minecraft 1.21.11 only** (`v1.3.0-1.21.11`, Mojang mappings), with the elytra changes the
[HunterBuddy](https://github.com/Likon69/HunterBuddy) Meteor addon needs for long nether flights on 2b2t.
From hb52 it also carries upstream Baritone's elytra flight in the Overworld and the End, merged on nether-pathfinder 1.6, with the upstream movement, rendering and settings changes that came with that
merge. The fork's own changes are in the elytra code, plus five small hooks outside it (items 12, 16, 30, 32 and 35).

- Build: `./gradlew :fabric:build -Pmod_version=1.3.0-hbN-1.21.11`, output in
  `dist/baritone-api-fabric-1.3.0-hbN-1.21.11.jar`. Current version: **hb66**.
- Logs: `#elytraChatSpam true` and `#chatDebug true`.
- Patched native pathfinder: [Likon69/nether-pathfinder](https://github.com/Likon69/nether-pathfinder).

## Differences from upstream

1. Arrival is judged by distance to the destination, not to the player, and a failing segment restarts from the player instead of landing short.
2. Takeoff is a ladder (launch, climb, relocate, dig up, give up) sized by `liftHeight` and kept across restarts, instead of one jump-and-rocket that looped. Relocating walks to launch spots, then on towards the goal, then digs out (item 40).
3. A 4-block node search that fails outright also retries with 2-block nodes (`elytraPathNodeAdaptive`).
4. Landing spots are judged by block shape, never magma, fluid or bastion blocks, and away from piglin brutes.
5. The path can be confined to a corridor of chunks pushed by another mod (`setPathCorridor`).
6. The solver's hitbox grows only along the direction of travel, so takeoff finds a pitch.
7. Firework acceleration and extra boost ticks are settings, so the simulation matches a client that boosts differently.
8. The path colour is a setting (`elytraPathColor`).
9. A fall to new ground restarts the takeoff ladder, and a walk that gets nowhere moves on instead of giving up.
10. Long destinations are flown in 128-block legs along the line to them instead of along one axis (`elytraPathLegLength`).
11. After 10 s in a lava puddle the elytra cannot leave, the bot walks out on foot (`elytraLavaWalkOutSeconds`).
12. 25 obsidian are never spent by pillars or bridges, kept for the regear box (`obsidianReserve`).
13. When no pitch clears the horizon, the rescue also tries turning 30, 60 or 90 degrees either way.
14. A launch that falls straight back down counts against the same spot, so it is not repeated in a loop.
15. The nether-pathfinder chunk cache is locked on the read path as well, and the Windows DLL is built with the static MSVC runtime.
16. `LookBehavior.hunterbuddyNextRotation()` exposes the next tick's aim to the addon, kept through ProGuard.
17. Every wall, ceiling and floor hit is logged with its side, speed and state.
18. The rescue holds the heading it picked for up to 20 ticks instead of picking again every tick.
19. The lava escape holds its heading the same way.
20. Every heading jump over 60 degrees in one tick is logged with what decided it and the distance to the aimed point.
21. The lava escape never pitches down, since the simulation sees lava as air.
22. When the aimed point is under 4 blocks away, the last heading is held for up to 10 ticks, without rockets, if it stays clear for 5 ticks.
23. A flight that circles one spot while path searches keep failing sets down and walks on towards the goal (`elytraCirclingSeconds`).
24. Rockets are held, and the walk stops off the ground, while the addon eats at emergency health (`elytraHoldFireworks`).
25. Every collision log says how much of the trajectory the pathfinder cache already knew.
26. The lava walk-out looks for a shore up to 24 blocks away, across lava, as long as there is a floor the whole way.
27. A failing segment re-paths from the player on the ground as well as in the air, at most once every 40 ticks, instead of retrying the same buried resume point for ever.
28. The takeoff spends at most one rung every two seconds, and runs the whole ladder three times before giving up.
29. The stay in lava survives a lost control, so the walk-out after `elytraLavaWalkOutSeconds` is reachable instead of restarting from zero every two ticks.
30. A pillar that would jump into a solid block three up breaks it first, instead of jumping into it and failing over and over.
31. When launch, climb and relocate have all failed, the ladder tries digging three blocks straight up before giving up on the takeoff entirely.
32. A movement that runs past its expected time logs what it was standing in, what was above it, whether it was on the ground, and what was in hand.
33. Every reader of the nether-pathfinder cache is its own, used inside one hold of the read lock, so no thread reads a chunk pointer another thread cached or a write freed, and the solver reads a copy of the loaded chunks (ported from ZacSharp's upstream PR #5155 for 0Mattias's issue #5136).
34. A turn held from an earlier solution is simulated with the current tick's context, never with a reader from an earlier lock hold.
35. `ToolSet` copies the hotbar stacks when a path calculation starts, so the pathing thread never reads stacks the game is changing.
36. Landing within 16 blocks of the destination ends the flight instead of starting the takeoff ladder again, and the landing search is announced once.
37. When no landing spot passes the strict search under a ceiling, a relaxed pass accepts 3 blocks of air without the 9x9x9 bubble. When that fails too it sets down in place, or over lava lands on the nearest safe ground within 64 blocks, or flies on 96 blocks when there is none, instead of circling.
38. The ledge takeoff pauses before it asks for its flight path, so a path that is ready at once no longer leaves it standing at the edge.
39. In lava with the elytra open and moving less than `elytraLavaStallBlocks` in `elytraLavaStallTicks` ticks, the bot stops spending rockets and walks out at once, without waiting for `elytraLavaWalkOutSeconds`.
40. A takeoff with no launch spot digs out towards open air, in at most four legs (`DigOutSearch`). A leg never breaks obsidian, crying obsidian or a portal, never breaks anything at or above y 120 in the Nether, and never breaks anything within 2 blocks of lava. A leg that makes no progress for 300 ticks is given up, and that spot is not tried again within 8 blocks.
41. A destination inside solid rock is moved to the nearest open air before the solver aims at it (`OpenAir`). The search looks up and down the column, then in rings of up to 12 blocks, and keeps the 4-block cube it picks under y 120 in the Nether. A landing is never moved, and a destination in air stays where it is.
42. In the Nether, routes go around bastions. Zones are found in loaded chunks and written into the solver as obstacles. A zone counts as a bastion when it holds gilded blackstone or blackstone stairs, slabs or walls, or is larger than a ruined portal. The settings are `elytraBastionAvoidance` and four others, below.

Items 3, 5, 10 and 42 act in the search that runs on the plain native context: the Nether by default, and the Overworld and
End only with upstream's `elytraAllowAboveBuildLimit` off. With it on (its default), Overworld and End searches go
through upstream's `BuildLimitPathFinder`, which calls the context directly, so they get no corridor, no legs, no
2-block retry and no bastion routing.

## Settings added by this fork

| Setting | Default | What it does |
| --- | --- | --- |
| `elytraTakeoffPillar` | `true` | Allow the takeoff to climb to a launchable height |
| `elytraTakeoffPillarMaxHeight` | `12` | How far it will climb before walking somewhere else instead |
| `elytraPathNodeSize` | `4` | Minimum node size for the nether pathfinder, `4` or `2`; `2` is used whenever upstream's `elytraAllowTightSpaces` is on |
| `elytraPathNodeAdaptive` | `true` | Retry with 2-block nodes when the 4-block search stubs or fails |
| `elytraCorridor` | `true` | Honour a corridor pushed by another mod |
| `elytraCorridorMaskRadius` | `12` | Chunk radius in which non-corridor chunks are masked solid |
| `elytraPathColor` | red | Colour of the rendered flight path |
| `elytraLandOnAnySolid` | `true` | Land on any solid top face, not just netherrack and gravel |
| `elytraLandingBastionRadius` | `48` | Piglin brute radius that rejects a landing spot |
| `elytraBastionAvoidance` | `true` | Route around bastions in the Nether |
| `elytraRenderBastionZones` | `true` | Draw the bastion zones that were found |
| `elytraBastionZoneMargin` | `4` | Margin added around each bastion zone |
| `elytraBastionMergeDistance` | `24` | Bastion pieces this close to each other become one zone |
| `elytraBastionMaxZoneSize` | `128` | Largest size a merged zone may grow to |
| `elytraFireworkBoostMultiplier` | `1.5` | Firework acceleration the flight simulation assumes |
| `elytraFireworkExtraBoostTicks` | `0` | Ticks a boost lasts beyond the rocket's own lifetime |
| `elytraPathLegLength` | `128` | How far ahead a search aims on a long, straight destination, in blocks |
| `elytraLavaWalkOutSeconds` | `10` | Seconds in lava before the takeoff gives up on the elytra and walks out |
| `elytraLavaStallTicks` | `20` | Ticks over which an open elytra in lava is checked for moving; `0` turns the check off |
| `elytraLavaStallBlocks` | `1.5` | Moving less than this many blocks in that time counts as stuck, and the bot walks out |
| `obsidianReserve` | `25` | Obsidian never spent by a pillar, a bridge or anything else Baritone places |
| `elytraCirclingSeconds` | `5` | Seconds circling one spot with failing searches before setting down and walking on |
| `elytraPathDetourRatio` | `1.6` | How much a 4-block path may wander before a 2-block search is tried against it |
| `elytraHoldFireworks` | `false` | Steer without lighting a rocket, and stop off the ground, while the addon eats |
| `elytraFlightLog` | `true` | Keep a `[flight]` record of every flight in `latest.log`, never in chat |
| `elytraTakeoffJournal` | `false` | Log where the first path node sits during the first ticks of a launch |
| `elytraTakeoffJournalTicks` | `40` | How many flight ticks that journal covers |

Upstream settings now available and not added by this fork: `elytraCustomAllocator`, `elytraAllowTightSpaces`,
`elytraAllowAboveRoof`, `elytraUseCache`, `elytraAllowAboveBuildLimit`, `elytraLongDistanceThreshold`,
`allowWalkOnMagmaBlocks` and `farmUsingSelection`.

## Credits

Leijurv and babbaj for nether-pathfinder.
