# RTS Fork Architecture (Generals-style Skirmish for Mindustry)

> Status: **Planning (Step 1)** — no game code changed yet. Based on repo HEAD `19a0f40d44`.
> All paths are relative to `core/src/mindustry/`.

## 1. Goals & Non-Goals

**Keep:** mining, conveyors, power grids, base building, unit factories, existing content.
**Add:** competitive Base-vs-Base skirmish (1v1, 2v2, FFA), capturable territory zones, configurable skirmish AI that plays the full economy, better unit micro, mandatory-by-default Fog of War.
**Non-goals (for now):** campaign/sector changes, new tech tree, new factions (later, after balance).

## 2. Core Architectural Decisions

| # | Decision | Rationale |
|---|----------|-----------|
| D1 | **Build on the existing `pvp` + `attackMode` rule path, gated by a new `Rules.skirmish` flag** rather than a parallel game loop. | `pvp` already gives multi-team cores, team elimination (`Logic.checkGameState`), `cleanupDeadTeams`, enemy build radius. We only branch where skirmish differs. |
| D2 | **Add `Gamemode.skirmish` at the END of the enum** (after `editor`). | `NetworkIO` writes `mode().ordinal()` for server listings; appending keeps ordinals of existing modes stable. `Rules.mode()` must check `skirmish` before `pvp`. |
| D3 | **All match configuration lives in `Rules` / `Rules.TeamRule`** (JSON-serialized). | Rules are already saved in maps/saves and synced to clients on world load; `CustomRulesDialog` can edit them; editor maps can ship skirmish presets. |
| D4 | **Runtime state (zone ownership, capture progress, scores) in a `CustomChunk`** registered via `SaveVersion.addCustomChunk`, plus `@Remote` deltas. | Same pattern as `FogControl` (`"static-fog-data"`). Static definitions in Rules, dynamic state in chunk. |
| D5 | **AI players must obey Fog of War.** | Today `FogControl.isVisible*` returns `true` for `team.isAI()`. `Team.isAI()` is `false` when `pvp` is on, so skirmish AI teams are *already* fog-bound — keep it that way; AI targeting must query `fogControl` explicitly. |
| D6 | **Skirmish AI = orchestrator over existing AIs**, not a rewrite. | Reuse `RtsAI` (squads/attacks), `BaseBuilderAI`/`BaseRegistry` (base templates), `BuilderAI`/`MinerAI` (unit tasks). New layer adds economy + build-order + difficulty. |
| D7 | **Server-authoritative**; UI/input only issue existing remote calls (`InputHandler.commandUnits`, etc.). | Keeps multiplayer (2v2 online) working from day one. |
| D8 | New code goes in **new classes** where possible; edits to upstream classes are small hooks. | Minimizes merge conflicts when pulling upstream Anuken/Mindustry fixes. |

## 2b. Approved Decisions (owner sign-off)

| # | Decision |
|---|----------|
| A1 | **Elimination:** a team is eliminated when its **last Core** is destroyed. In 2v2, allies are eliminated individually; an **alliance loses only when all its allied cores are gone**. Match ends when ≤1 alliance has a core. |
| A2 | **AI difficulty:** Easy / Medium / Hard are **strictly no-cheat** (differ by decision speed, expansion timing, army composition, tactical focus). **Only Brutal** gets a configurable resource/production bonus (default **1.35x**, applied to build, unit-build and mining speed). |
| A3 | **Multiplayer from Phase 1:** server-authoritative state and victory checks (`Logic.checkSkirmishState` runs server-side only and broadcasts via `GameOverEvent` → `Call.gameOver`). All config lives in synced `Rules`. |

### Phase 1 implementation notes
- Alliances: `TeamRule.alliance` (0 = solo). `Team.isAllied()` is used at the hostility choke points: `Units.nearbyEnemies/nearEnemy`, `BlockIndexer` enemy lookups, `Teams.coreEnemies`, bullet-vs-unit/building collision. Allies also **share fog** (`FogControl.isVisible/isDiscovered`, `FogRenderer`).
- Skirmish AI teams are **not** `Team.isAI()`; they are player-style teams flagged `TeamRule.skirmishAi` (obey fog). Phase 1 only wires existing `rtsAi` + `buildAi`; the real `SkirmishAI` brain is Phase 3.
- **Known Phase 1 limits:** splash/area damage (`Damage.damage`), lightning and a few ability effects still ignore alliances (friendly fire possible); no "closed" slot option; skirmish entry is desktop-menu only (mobile menu later).

### Phase 2 implementation notes
- **`game/TerritoryZones.java`**: `ZoneType` (`resource`, `radar`, `outpost`, `dropzone`), JSON-serialized `ZoneDef` in `Rules.territoryZones`, runtime `ZoneState` persisted via `CustomChunk("territory-zones")` and synced over MP via `@Remote` (`syncTerritoryZone`, `syncTerritoryDominance`).
- **Bonuses & Victory:** `resource` deposits items into core every 5s; `radar` grants 2.5x vision in `FogControl`/`FogRenderer`; `outpost` blocks enemy construction within 2x radius via `Teams.anyEnemyCoresWithinBuildRadius`; `dropzone` deploys reinforcements every 30s. Holding a strict majority for `Rules.territoryHoldTime` (default 120s) triggers Territory Dominance victory in `Logic`.
- **Visuals, HUD & Editor:** `ZoneRenderer` (world capture rings, progress arc/bar), `MinimapRenderer` zone markers, compact top-center Territory HUD + Dominance countdown in `HudFragment`, `MapZonesDialog` + `MapView` "Pick on Map" and canvas overlay in Map Editor, and `territoryVictory` toggle in `SkirmishSetupDialog`.

### Phase 3 implementation notes
- **`game/SkirmishPlaystyle.java`**: `balanced`, `rush`, `turtle`, `economic` playstyles stored in `TeamRule.aiPlaystyle` and selectable per AI slot in `SkirmishSetupDialog`.
- **`ai/SkirmishAI.java`**: Staggered-interval dynamic RTS AI (`Teams.TeamData.skirmishAi`, ticked in `Logic.update()`). Builds drills + conveyor lines to core, solar/power nodes, ground/air factories with forward rally points, and playstyle-scaled turret/wall defenses using real core resources (no cheats for Easy/Medium/Hard). Strictly obeys Fog of War: dispatches scouts into unexplored quadrants, defends attacked core/zones, captures neutral zones by playstyle priority, and launches coordinated Attack-Move assaults.
- **Unit Micro & Factory Queues:** Added `UnitCommand.attackMoveCommand`, `UnitStance.aggressive`, `UnitStance.guard`, and enabled `UnitStance.holdPosition` for combat units in `CommandAI`/`UnitType`. Added finite `productionQueue` (max 10, synced via `Point2` config, save revision 4) and Rally Point clear control in `UnitFactory`.

### Phase 4 implementation notes
- **Skirmish Map Standard & Bundled 1v1 Map:** Documented in `SKIRMISH_MAP_STANDARD.md`; implemented `maps/SkirmishMapTemplate.java` and bundled `core/assets/maps/default/skirmishCrossroads.msav` (registered in `Maps.defaultMapNames` / `pvpMaps`), featuring 180° rotational symmetry, 3 lanes with Titanium/Thorium choke points, and 5 Territory Zones (Central Outpost, 2 Supply Depots, West Radar Ridge, East Drop Zone).
- **Combat Role Balance (`game/SkirmishBalance.java`):** Mode-specific deterministic overrides applied on `WorldLoadEvent`/`RulesLoadEvent` when `state.rules.skirmish` is active and cleanly restored on `ResetEvent` or non-skirmish loads (Light Raiders/Scouts, Heavy Tanks, Siege/Artillery, Air vs boosted Anti-Air).
- **MP Sync Audit & Tests:** Fixed `SkirmishAI.updateFactories` to use `configureAny(...)` for MP client visibility, fixed Arc `Seq` typed backing arrays across `SkirmishBalance`, `TerritoryZones`, `Rules`, and `MapView`, and added `tests/src/test/java/SkirmishTests.java`.

## 3. Target Class Map

### 3.1 Gamemode, Rules, Victory — `mindustry.game`, `mindustry.core`
| Class | Role today | Planned change |
|-------|-----------|----------------|
| `game/Gamemode.java` | Enum presets (`survival, sandbox, attack, pvp, editor`) + map validator. | Add `skirmish` preset: `pvp=true, attackMode=true, skirmish=true, fog=true, staticFog=true, waves=false, waveTimer=false`; validator `map.teams.size > 1`. |
| `game/Rules.java` | All match rules; `mode()` infers gamemode; `TeamRule` has `rtsAi`, `buildAi`, `buildAiTier`, `rtsMinSquad/MaxSquad/MinWeight`. | Add `skirmish`, `victoryCondition` (enum: annihilation / coreDestruction / territoryScore), `scoreLimit`, `matchTimeLimit`, `Seq<ZoneDef> zones`, `startingTech/loadout preset`. `TeamRule`: add `skirmishAi`, `aiDifficulty`, `alliance/slot` metadata. Fix `mode()` ordering. |
| `game/Team.java` | `isAI()` returns false in pvp. | Keep; add helper `isSkirmishAI()` reading `TeamRule.skirmishAi`. |
| `game/Teams.java` | `TeamData` (cores, units, `buildAi`, `rtsAi` instances), alive/active tracking. | Add `skirmishAi` instance field in `TeamData`; alliance helper for 2v2 (`areAllied(a,b)`). |
| `core/Logic.java` | `checkGameState()` (L327) handles pvp elimination; `update()` L563 runs `buildAi` **only when `!pvp`**, `rtsAi` always. | Gate change: `buildAi`/`skirmishAi` allowed when `rules.skirmish`. Extend `checkGameState()` with alliance-aware win (last *alliance* standing), territory score & time-limit victory. |
| `game/EventType.java` | Game events. | Add `ZoneCaptureEvent`, `ZoneContestedEvent`, `SkirmishStartEvent`, `TeamEliminatedEvent`. |
| `game/Difficulty.java` | Campaign difficulty enum. | Reference only; skirmish uses its own `SkirmishDifficulty` (easy/normal/hard/brutal) to avoid coupling to campaign. |
| `game/MapObjectives.java` | Objectives + markers (`ShapeMarker`, `TextMarker`…). | Optional reuse of markers for zone labels; not used for core zone logic. |

### 3.2 Menus & Match Setup — `mindustry.ui.dialogs`, `mindustry.ui.fragments`
| Class | Role today | Planned change |
|-------|-----------|----------------|
| `ui/fragments/MenuFragment.java` | Main menu buttons. | Add **Skirmish** button (primary entry). |
| `ui/dialogs/MapListDialog.java` / `CustomGameDialog.java` | Map browser. | Reuse as map picker filtered by `Gamemode.skirmish.valid(map)`. |
| `ui/dialogs/MapPlayDialog.java` | Gamemode picker + "customize" + play. | Skirmish maps route to the new setup dialog instead. |
| `ui/dialogs/CustomRulesDialog.java` | Full rule editor (fog L225, rtsAi L335-338). | Add a "Skirmish" section (victory condition, score limit, time limit, zones on/off, AI difficulty). Used as "Advanced". |
| `ui/dialogs/HostDialog.java`, `JoinDialog.java` | Multiplayer. | Phase 1: host a skirmish via setup dialog; lobby later. |
| `ui/dialogs/GameOverDialog.java` | End screen. | Show per-team stats (units killed, resources mined, zones held). |
| **NEW** `ui/dialogs/SkirmishSetupDialog.java` | — | Slots table (Player / AI-difficulty / Closed), team & alliance per slot, start resources, fog toggle, victory condition → builds `Rules` → `control.playMap(map, rules)`. |
| `ui/fragments/HudFragment.java` | In-game HUD. | Score/zone bar, match timer, team status. |

### 3.3 Fog of War & Vision — `mindustry.game.FogControl`, `mindustry.graphics`
| Class | Role today | Planned change |
|-------|-----------|----------------|
| `game/FogControl.java` | Per-team static (discovered) + dynamic (visible) bitsets, worker threads, save chunk `"static-fog-data"`; skips `isAI()` teams. | Mostly reuse. Add: zone-granted vision sources; optional "shroud reset" (Generals-style re-fog of explored areas = `staticFog` semantics already). Expose cheap query API for AI target filtering. |
| `graphics/FogRenderer.java` | Draws fog texture (`drawFog`, `copyFromCpu`). | Visual polish only (soft edges, explored-but-not-visible dimming). |
| `graphics/MinimapRenderer.java` | Already hides fogged entities (L203, L380). | Add zone overlays and fog-respecting enemy pings. |
| `type/UnitType.java` / `world/Block.java` | `fogRadius` per unit/block. | Balance pass in Phase 4 (scouts, radar block). |
| `entities/Units.java`, `entities/comp/TeamComp/UnitComp/BuildingComp` | Targeting helpers already call `inFogTo` / `fogControl.isVisible`. | Audit that every targeting path (turrets, `RtsAI`, `CommandAI`) respects fog for skirmish AI teams; plug any gaps. |

### 3.4 RTS Unit Command & Enemy AI — `mindustry.ai`, `mindustry.input`
| Class | Role today | Planned change |
|-------|-----------|----------------|
| `ai/RtsAI.java` | Unit-only squad assignment, attack weighting (`estimateStats`), per-team `rtsMinSquad/MaxSquad`. | Reuse as the **army module** of the skirmish AI; add fog-aware target selection and zone targets. |
| `ai/BaseBuilderAI.java` + `ai/BaseRegistry.java` | Places prebuilt base parts (schematics) around cores; disabled in pvp. | Reuse as **defense/expansion module**; add skirmish-specific base templates. |
| **NEW** `ai/SkirmishAI.java` (+ `ai/skirmish/EconomyModule`, `BuildOrder`, `ProductionModule`) | — | Top-level per-team brain: drills→conveyors→core, power, factories, unit production queue, tech progression, difficulty scaling (APM, cheat-free by default). |
| `ai/types/CommandAI.java` | Player-commanded unit controller (move/target/queue, stances). | Add attack-move, patrol, hold-position behaviors; formation offsets. |
| `ai/UnitCommand.java`, `ai/UnitStance.java` | Command/stance content (`moveCommand`, `repairCommand`, …). | Add `attackMoveCommand`, `patrolCommand`; stances `holdFire`/`holdGround` where missing. |
| `ai/UnitGroup.java`, `ai/ControlPathfinder.java`, `ai/Pathfinder.java` | Group movement & flowfields. | Formation keeping; performance testing with large armies. |
| `input/InputHandler.java` | `selectedUnits`, `commandMode`, `controlGroups`, `@Remote commandUnits` (L310). | Select-all-of-type, double-click select, camera jump to group, RTS defaults. |
| `input/DesktopInput.java`, `input/Binding.java` | Desktop controls/keybinds. | RTS keybind layout (attack-move `A`, stop `S`, hold `H`, groups). |

### 3.5 Maps & Editor — `mindustry.maps`, `mindustry.editor`
| Class | Role today | Planned change |
|-------|-----------|----------------|
| `maps/Map.java`, `maps/Maps.java` | Map metadata (`teams`, `spawns`, tags, `applyRules`). | Skirmish metadata: player count, recommended mode; bundled skirmish maps. |
| `maps/filters/MirrorFilter.java`, `CoreSpawnFilter.java`, `OreFilter.java` | Procedural generation filters. | Used to author symmetric/fair maps; possible `ZoneFilter`. |
| `editor/MapEditorDialog.java`, `editor/MapInfoDialog.java` | Editor UI, map rules. | Add "Zones" button. |
| `editor/MapObjectivesDialog.java` | Pattern reference. | Template for **NEW** `editor/MapZonesDialog.java` (place/resize zones, set value/income). |
| `editor/EditorRenderer.java` / `MapView.java` | Editor drawing. | Draw zone outlines while editing. |

## 4. New Systems (summary)

```mermaid
flowchart LR
  Setup["SkirmishSetupDialog"] --> Rules["Rules (skirmish, zones, TeamRule.skirmishAi)"]
  Rules --> Logic["Logic.update / checkGameState"]
  Logic --> Zones["TerritoryZones (CustomChunk)"]
  Logic --> SAI["SkirmishAI per TeamData"]
  SAI --> RtsAI
  SAI --> BaseBuilderAI
  Fog["FogControl"] --> SAI
  Zones --> Fog
  Zones --> HUD["HudFragment / ZoneRenderer / Minimap"]
```

- **`game/TerritoryZones.java`** (new): static `ZoneDef` (x, y, radius, value, income, bonus type) from `Rules.zones`; runtime owner/progress per zone; capture = units present, uncontested, over time; owner gets income (items to core), build-radius extension, vision. Synced via `@Remote` deltas; saved as custom chunk `"territory-zones"`.
- **`graphics/ZoneRenderer.java`** (new): world-space zone circles + capture rings, hooked from `core/Renderer`.

## 5. Implementation Phases

### Phase 1 — Skirmish Mode & Fog of War
1. `Rules.skirmish`, `Gamemode.skirmish` (appended), `Rules.mode()` fix.
2. `Logic`: allow `buildAi`/`rtsAi` under skirmish; alliance-aware elimination victory.
3. `SkirmishSetupDialog` + Menu button; slot → `TeamRule` mapping; start resources/loadout.
4. Fog on by default; audit targeting under fog; minimap/fog visual polish.
5. **Exit criteria:** play 1v1 / 2v2 / FFA vs basic AI on existing pvp maps, fog working, correct win/lose screen, save/load mid-match.

### Phase 2 — Territory Zones
1. `ZoneDef` in Rules, `TerritoryZones` runtime + custom chunk + net sync.
2. Capture logic, income, build-radius & vision bonuses; events.
3. `ZoneRenderer`, HUD score bar, minimap markers; territory-score victory.
4. `MapZonesDialog` in editor.
5. **Exit criteria:** zones capturable in MP, persist across save/load, territory victory works.

### Phase 3 — RTS AI & Unit Micro
1. `SkirmishAI` orchestrator: economy, build order, production, expansion to zones.
2. Fog-aware scouting & targeting; difficulty levels (reaction time, efficiency, no cheats by default).
3. Unit micro: attack-move, patrol, hold position, formations, RTS keybinds, selection QoL.
4. **Exit criteria:** "Hard" AI beats an idle/novice player and contests zones; commands work in MP.

### Phase 4 — Skirmish Maps & Balance
1. 4–6 bundled symmetric maps (2p/4p) with zones, authored via editor + filters.
2. Balance: unit costs/HP/DPS, `fogRadius`, zone income, `unitBuildSpeedMultiplier`, build radius.
3. Telemetry/stat screen; AI tuning per map.
4. **Exit criteria:** fair win-rates by spawn, average match 15–25 min.

## 6. Risks & Notes
- **Upstream merges:** keep hooks small (D8); tag fork-only changes with `// RTS:` comments.
- **`Team.isAI()` semantics** affect many systems (wave team, fog, cleanup); never make skirmish AI teams return `true` there.
- **`BaseBuilderAI` is template-based**, not economy-driven — a real economy module is the largest Phase 3 cost.
- **Performance:** fog threads + large armies + flowfields; profile 4-player FFA early.
- **Multiplayer:** every new rule must be in `Rules` (auto-synced) and every runtime change must go through `@Remote` calls.
