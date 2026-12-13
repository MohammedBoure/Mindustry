# Skirmish Map Standard

This standard defines layout, resource, and Territory Zone guidelines for competitive 1v1, 2v2, and FFA Skirmish maps in this RTS fork of Mindustry.

## 1. Dimensions & Symmetry
- **Recommended Sizes:**
  - **1v1:** `160x160` to `200x200` tiles (target match length: 12–22 minutes).
  - **2v2 / 4p FFA:** `220x220` to `280x280` tiles.
- **Strict Symmetry:** Every competitive map must use **180° rotational symmetry** (1v1) or **4-way rotational/mirror symmetry** (2v2/FFA) for terrain walls, choke points, ore clusters, core spawns, and Territory Zones.
- **Spawn Clearance:** Minimum `16`-tile buildable radius around every Core with equal access to Copper, Lead, and Coal within `12–18` tiles.

## 2. Resource Pacing & Choke Points
- **Main Base (Safe):** Copper + Lead + Coal patches adjacent to Core; enough for early drills, power, and Tier-1 factories.
- **Natural Expansion (Semi-Contested):** Secondary Copper/Lead/Coal + Sand/Scrap `28–40` tiles from Core, guarded by a natural terrain choke point (`10–14` tiles wide).
- **High-Value Contested (Center / Flanks):** Titanium and Thorium veins placed in exposed mid-map lanes or flanking choke points to reward map control and scouting.
- **3-Lane Rule:** Provide at least **3 distinct routes** (Center + 2 Flanks) between opposing bases so *Turtle* choke defenses can be flanked and *Rush* raiders have scouting/harassment angles.

## 3. Territory Zone Placement
- **Odd Total Count (Recommended: 3 or 5):** An odd number of zones guarantees a clean strict majority (`2/3` or `3/5`) for **Territory Dominance Victory** (`territoryHoldTime`: `120s` default).
- **Balanced Archetype Mix (5-Zone 1v1 Template):**
  1. **Center (`Forward Outpost`):** High-value build-denial anchor in the middle crossroads.
  2. **2 Symmetrical Flanks (`Supply Depot`):** Passive Copper/Silicon income rewarding expansion.
  3. **2 Symmetrical Secondary Anchors (`Radar Outpost` / `Drop Zone`):** Vision control and forward reinforcement pressure.
- **Capture Radius:** `10–14` tiles (`captureTime`: `10s` default); keep center clear of impassable walls so ground units can contest fairly.

## 4. Fog of War & Validation Checklist
- `rules.skirmish = true`, `rules.fog = true`, `rules.staticFog = true`, `rules.territoryVictory = true`.
- Verify `Gamemode.skirmish.valid(map)` (`>= 2` distinct non-derelict team cores).
- Verify ground pathing exists between all cores and every Territory Zone.
- Verify no team core is inside another team's `enemyCoreBuildRadius` (`600` world units).
