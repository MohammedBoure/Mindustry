package mindustry.ai;

import arc.math.*;
import arc.math.geom.*;
import arc.struct.*;
import arc.util.*;
import mindustry.ai.types.*;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.entities.*;
import mindustry.game.*;
import mindustry.game.Rules.*;
import mindustry.game.Teams.*;
import mindustry.game.TerritoryZones.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import mindustry.world.blocks.defense.turrets.*;
import mindustry.world.blocks.power.*;
import mindustry.world.blocks.production.*;
import mindustry.world.blocks.storage.CoreBlock.*;
import mindustry.world.blocks.units.*;
import mindustry.world.blocks.units.UnitFactory.*;
import mindustry.world.meta.*;

import static mindustry.Vars.*;

/**
 * Dynamic, playstyle-driven RTS AI orchestrator for Skirmish matches.
 * <ul>
 *   <li>Strictly obeys Fog of War (never peeks at undiscovered enemy structures).</li>
 *   <li>Easy/Medium/Hard never cheat: all buildings deduct real core resources via {@link CoreBuild#items}.</li>
 *   <li>Throttled via staggered {@link Interval} timers for minimal main-loop overhead.</li>
 * </ul>
 */
public class SkirmishAI{
    private static final int
        timerEcon = 0,
        timerDefense = 1,
        timerTactics = 2,
        timerFactory = 3;

    private static final int maxScanSteps = 80;
    private static final int maxConveyorSteps = 18;

    private final TeamData data;
    private final Interval timer = new Interval(4);

    //reusable scratch lists (zero per-tick allocations)
    private final Seq<Unit> idleCombat = new Seq<>(false);
    private final Seq<Unit> scoutCandidates = new Seq<>(false);
    private final Vec2 tmpRally = new Vec2();

    private int econScanRadius = 5;
    private int scoutQuadrant = 0;

    public SkirmishAI(TeamData data){
        this.data = data;
        this.scoutQuadrant = data.team.id % 4;
    }

    public void update(){
        if(!data.hasCore() || state.gameOver) return;

        TeamRule rules = data.team.rules();
        SkirmishDifficulty diff = rules.aiDifficulty != null ? rules.aiDifficulty : SkirmishDifficulty.medium;
        SkirmishPlaystyle style = rules.aiPlaystyle != null ? rules.aiPlaystyle : SkirmishPlaystyle.balanced;
        float speed = Math.max(0.25f, diff.decisionSpeed);

        if(timer.get(timerEcon, 160f / speed)){
            updateEconomy(style);
        }

        if(timer.get(timerFactory, 210f / speed)){
            updateFactories(style);
        }

        if(timer.get(timerDefense, 260f / speed)){
            updateDefense(style);
        }

        if(timer.get(timerTactics, 90f / speed)){
            updateTactics(style, diff);
        }
    }

    // ==================== 1. ECONOMY & EXPANSION ====================

    private void updateEconomy(SkirmishPlaystyle style){
        CoreBuild core = data.core();
        if(core == null) return;

        int drills = countBlocks(b -> b instanceof Drill);
        int generators = indexer.getFlagged(data.team, BlockFlag.generator).size;
        int factories = countBlocks(b -> b instanceof UnitFactory);

        //Rush prioritizes getting at least 1 factory online quickly after 1-2 drills
        boolean needFactoryFirst = style == SkirmishPlaystyle.rush && drills >= 2 && factories == 0;

        if(!needFactoryFirst && drills < style.targetDrills){
            if(tryBuildDrillWithConveyor(core)){
                return;
            }
        }

        //Build power when factories exist or generators are below target
        int targetPower = Math.max(2, factories * 2 + (style == SkirmishPlaystyle.economic ? 2 : 0));
        if(generators < targetPower){
            if(tryBuildPower(core)){
                return;
            }
        }

        //Build unit factories up to playstyle target
        if(factories < style.targetFactories){
            tryBuildFactory(core, factories, style);
        }
    }

    private boolean tryBuildDrillWithConveyor(CoreBuild core){
        Block drill = canAfford(core, Blocks.pneumaticDrill) ? Blocks.pneumaticDrill : Blocks.mechanicalDrill;
        if(!canAfford(core, drill)) return false;

        //spiral scan around core for ore tiles (Copper, Lead, Coal, Titanium)
        int cx = core.tileX();
        int cy = core.tileY();
        int checked = 0;

        for(int r = econScanRadius; r <= 26 && checked < maxScanSteps; r += 2){
            for(int a = 0; a < 16 && checked < maxScanSteps; a++){
                checked++;
                float ang = (a / 16f) * Mathf.PI2 + (r * 0.37f);
                int tx = cx + Mathf.round(Mathf.cos(ang) * r);
                int ty = cy + Mathf.round(Mathf.sin(ang) * r);
                Tile tile = world.tile(tx, ty);
                if(tile == null) continue;

                Item ore = tile.drop();
                if(ore == null || (ore != Items.copper && ore != Items.lead && ore != Items.coal && ore != Items.titanium)) continue;

                if(tryPlacePaid(core, drill, tx, ty, 0)){
                    econScanRadius = Math.min(22, r);
                    //build a short conveyor line from the drill back toward the core
                    layConveyorLine(core, tx, ty, cx, cy);
                    return true;
                }
            }
        }

        //wrap scan radius so we re-check inner rings if ore opened up
        econScanRadius = econScanRadius >= 20 ? 5 : econScanRadius + 3;
        return false;
    }

    /** Places a simple Manhattan conveyor line from (sx, sy) toward (gx, gy), paying from core items. */
    private void layConveyorLine(CoreBuild core, int sx, int sy, int gx, int gy){
        if(!canAfford(core, Blocks.conveyor)) return;
        int x = sx;
        int y = sy;
        //start just outside the 2x2 drill footprint
        int dx = Integer.compare(gx, sx);
        int dy = Integer.compare(gy, sy);
        if(Math.abs(gx - sx) >= Math.abs(gy - sy)){
            x += dx * 2;
        }else{
            y += dy * 2;
        }

        for(int step = 0; step < maxConveyorSteps; step++){
            if(Math.abs(gx - x) <= 2 && Math.abs(gy - y) <= 2) break;
            int rot;
            int nx = x, ny = y;
            if(Math.abs(gx - x) >= Math.abs(gy - y)){
                rot = gx > x ? 0 : 2;
                nx = x + (gx > x ? 1 : -1);
            }else{
                rot = gy > y ? 1 : 3;
                ny = y + (gy > y ? 1 : -1);
            }

            Tile cur = world.tile(x, y);
            if(cur != null && cur.block() == Blocks.air){
                if(!tryPlacePaid(core, Blocks.conveyor, x, y, rot)) break;
            }else if(cur != null && cur.team() == data.team && cur.block() == Blocks.conveyor){
                //connected into an existing friendly conveyor network
                break;
            }
            x = nx;
            y = ny;
        }
    }

    private boolean tryBuildPower(CoreBuild core){
        Block gen = Blocks.solarPanel;
        if(!canAfford(core, gen)) return false;

        int cx = core.tileX();
        int cy = core.tileY();
        for(int i = 0; i < 24; i++){
            int tx = cx + Mathf.random(-14, 14);
            int ty = cy + Mathf.random(-14, 14);
            if(Mathf.dst(cx, cy, tx, ty) < 4f) continue;
            if(tryPlacePaid(core, gen, tx, ty, 0)){
                //place a power node nearby to link generators and factories
                tryPlaceNear(core, Blocks.powerNode, tx, ty, 2, 5);
                return true;
            }
        }
        return false;
    }

    private boolean tryBuildFactory(CoreBuild core, int existingFactories, SkirmishPlaystyle style){
        boolean wantAir = (existingFactories % 2 == 1) || (style == SkirmishPlaystyle.rush && existingFactories >= 1);
        Block factory = wantAir ? Blocks.airFactory : Blocks.groundFactory;
        if(!canAfford(core, factory)){
            factory = Blocks.groundFactory;
            if(!canAfford(core, factory)) return false;
        }

        int cx = core.tileX();
        int cy = core.tileY();
        for(int i = 0; i < 30; i++){
            int tx = cx + Mathf.random(-16, 16);
            int ty = cy + Mathf.random(-16, 16);
            if(Mathf.dst(cx, cy, tx, ty) < 5f) continue;
            if(tryPlacePaid(core, factory, tx, ty, Mathf.random(0, 3))){
                tryPlaceNear(core, Blocks.powerNode, tx, ty, 3, 6);
                return true;
            }
        }
        return false;
    }

    // ==================== 2. FACTORIES & RALLY POINTS ====================

    private void updateFactories(SkirmishPlaystyle style){
        CoreBuild core = data.core();
        if(core == null) return;

        //compute forward rally point toward nearest owned/neutral zone or map center
        computeRallyPoint(core, style, tmpRally);

        var builds = data.buildings;
        for(int i = 0; i < builds.size; i++){
            Building b = builds.items[i];
            if(!(b instanceof UnitFactoryBuild fb)) continue;
            UnitFactory uf = (UnitFactory)fb.block;
            if(uf.plans.isEmpty()) continue;

            //select playstyle-appropriate unit plan if none is active (configureAny syncs to MP clients)
            if(fb.currentPlan < 0 || fb.currentPlan >= uf.plans.size){
                fb.configureAny(pickPlanForPlaystyle(uf, style));
            }

            //configure factory rally point and Attack-Move command for newly spawned units
            if(fb.commandPos == null || !fb.commandPos.within(tmpRally, tilesize * 6f)){
                fb.onCommand(tmpRally.cpy());
            }
            if(fb.command != UnitCommand.attackMoveCommand){
                fb.configureAny(UnitCommand.attackMoveCommand);
            }
        }
    }

    private int pickPlanForPlaystyle(UnitFactory uf, SkirmishPlaystyle style){
        for(int i = 0; i < uf.plans.size; i++){
            UnitType u = uf.plans.get(i).unit;
            if(u.isBanned()) continue;
            if(style == SkirmishPlaystyle.rush && (u == UnitTypes.dagger || u == UnitTypes.flare || u == UnitTypes.crawler)) return i;
            if(style == SkirmishPlaystyle.turtle && (u == UnitTypes.nova || u == UnitTypes.mace || u == UnitTypes.mono)) return i;
            if(style == SkirmishPlaystyle.economic && (u == UnitTypes.mono || u == UnitTypes.nova || u == UnitTypes.dagger)) return i;
        }
        return 0;
    }

    private void computeRallyPoint(CoreBuild core, SkirmishPlaystyle style, Vec2 out){
        if(style == SkirmishPlaystyle.turtle){
            //rally tightly near core for defense
            out.set(core.x + Mathf.range(tilesize * 8f), core.y + Mathf.range(tilesize * 8f));
            return;
        }

        //rally near closest owned territory zone, or slightly toward map center
        if(territoryZones != null && !territoryZones.zones.isEmpty()){
            ZoneState best = null;
            float bestDst = Float.MAX_VALUE;
            for(int i = 0; i < territoryZones.zones.size; i++){
                ZoneState z = territoryZones.zones.items[i];
                if(z.owner != Team.derelict && data.team.isAllied(z.owner)){
                    float d = Mathf.dst2(core.x, core.y, z.def.worldX(), z.def.worldY());
                    if(d < bestDst){
                        bestDst = d;
                        best = z;
                    }
                }
            }
            if(best != null){
                out.set(best.def.worldX(), best.def.worldY());
                return;
            }
        }

        float cx = world.unitWidth() / 2f;
        float cy = world.unitHeight() / 2f;
        out.set(core.x, core.y).lerp(cx, cy, 0.28f);
    }

    // ==================== 3. DEFENSE & CHOKE POINTS ====================

    private void updateDefense(SkirmishPlaystyle style){
        CoreBuild core = data.core();
        if(core == null) return;

        int turrets = countBlocks(b -> b instanceof Turret);
        if(turrets >= style.targetTurrets) return;

        //choose anchor: either core or an owned territory outpost/zone
        float anchorX = core.x;
        float anchorY = core.y;
        if(territoryZones != null && !territoryZones.zones.isEmpty() && turrets >= 2 && Mathf.chance(0.45f)){
            for(int i = 0; i < territoryZones.zones.size; i++){
                ZoneState z = territoryZones.zones.items[i];
                if(z.owner != Team.derelict && data.team.isAllied(z.owner)){
                    anchorX = z.def.worldX();
                    anchorY = z.def.worldY();
                    break;
                }
            }
        }

        Block turret = pickTurret(core, style);
        if(turret == null) return;

        //face toward map center / enemy half
        float dirAngle = Mathf.angle(world.unitWidth() / 2f - anchorX, world.unitHeight() / 2f - anchorY) * Mathf.degRad;
        int ax = World.toTile(anchorX);
        int ay = World.toTile(anchorY);

        for(int i = 0; i < 20; i++){
            float ang = dirAngle + Mathf.range(1.2f);
            float dist = Mathf.random(6f, 13f);
            int tx = ax + Mathf.round(Mathf.cos(ang) * dist);
            int ty = ay + Mathf.round(Mathf.sin(ang) * dist);
            if(tryPlacePaid(core, turret, tx, ty, 0)){
                //Turtle builds protective walls in front of turrets
                if(style == SkirmishPlaystyle.turtle){
                    Block wall = canAfford(core, Blocks.titaniumWall) ? Blocks.titaniumWall : Blocks.copperWall;
                    int wx = tx + Mathf.round(Mathf.cos(ang) * 2f);
                    int wy = ty + Mathf.round(Mathf.sin(ang) * 2f);
                    tryPlacePaid(core, wall, wx, wy, 0);
                }
                return;
            }
        }
    }

    private @Nullable Block pickTurret(CoreBuild core, SkirmishPlaystyle style){
        if(style == SkirmishPlaystyle.turtle && canAfford(core, Blocks.salvo)) return Blocks.salvo;
        if(canAfford(core, Blocks.scatter) && Mathf.chance(0.35f)) return Blocks.scatter;
        if(canAfford(core, Blocks.hail) && style == SkirmishPlaystyle.turtle && Mathf.chance(0.4f)) return Blocks.hail;
        if(canAfford(core, Blocks.duo)) return Blocks.duo;
        return null;
    }

    // ==================== 4. COORDINATED COMBAT, ZONES & FOG SCOUTING ====================

    private void updateTactics(SkirmishPlaystyle style, SkirmishDifficulty diff){
        CoreBuild core = data.core();
        if(core == null) return;

        idleCombat.clear();
        scoutCandidates.clear();

        var units = data.units;
        for(int i = 0; i < units.size; i++){
            Unit u = units.items[i];
            if(u.dead() || !u.isCommandable() || u.type.weapons.isEmpty()) continue;
            //skip core player units
            if(u.spawnedByCore) continue;
            CommandAI ai = u.command();
            if(!ai.hasCommand()){
                idleCombat.add(u);
                if(u.type.flying || u.type.speed >= 0.7f){
                    scoutCandidates.add(u);
                }
            }
        }

        if(idleCombat.isEmpty()) return;

        //Priority 1: Defend own core if enemies are spotted nearby (respects Fog of War)
        Unit coreThreat = Units.closestEnemy(data.team, core.x, core.y, tilesize * 32f, u -> true);
        if(coreThreat != null){
            dispatchSquad(idleCombat, idleCombat.size, coreThreat.x, coreThreat.y, true);
            return;
        }

        //Priority 2: Defend contested or de-capturing owned territory zones
        if(territoryZones != null && !territoryZones.zones.isEmpty()){
            for(int i = 0; i < territoryZones.zones.size; i++){
                ZoneState z = territoryZones.zones.items[i];
                if(z.owner != Team.derelict && data.team.isAllied(z.owner) && (z.contested || z.progress < 0.92f)){
                    int count = Math.min(idleCombat.size, Math.max(3, idleCombat.size / 2));
                    dispatchSquad(idleCombat, count, z.def.worldX(), z.def.worldY(), true);
                    if(idleCombat.isEmpty()) return;
                }
            }
        }

        //Priority 3: Capture neutral/enemy territory zones (playstyle-weighted)
        if(territoryZones != null && !territoryZones.zones.isEmpty() && idleCombat.size >= 2){
            ZoneState targetZone = pickBestZoneToCapture(core, style);
            if(targetZone != null){
                int capCount = Math.min(idleCombat.size, style == SkirmishPlaystyle.rush ? 2 : 3);
                dispatchSquad(idleCombat, capCount, targetZone.def.worldX(), targetZone.def.worldY(), true);
                if(idleCombat.isEmpty()) return;
            }
        }

        //Priority 4: Fog of War scouting when no enemy structures are discovered yet
        Building discoveredEnemy = findDiscoveredEnemyTarget(core);
        if(discoveredEnemy == null && state.rules.fog && !scoutCandidates.isEmpty()){
            Unit scout = scoutCandidates.first();
            idleCombat.remove(scout);
            scoutQuadrant = (scoutQuadrant + 1) % 4;
            float sx = ((scoutQuadrant % 2) == 0 ? 0.25f : 0.75f) * world.unitWidth();
            float sy = ((scoutQuadrant / 2) == 0 ? 0.25f : 0.75f) * world.unitHeight();
            issueOrder(scout, sx, sy, true);
            if(idleCombat.isEmpty()) return;
        }

        //Priority 5: Coordinated mixed-unit assault once squad threshold is reached
        int needed = Math.max(3, style.assaultSquadSize + (diff == SkirmishDifficulty.easy ? 2 : 0));
        if(discoveredEnemy != null && idleCombat.size >= needed){
            dispatchSquad(idleCombat, idleCombat.size, discoveredEnemy.x, discoveredEnemy.y, true);
        }
    }

    private @Nullable ZoneState pickBestZoneToCapture(CoreBuild core, SkirmishPlaystyle style){
        ZoneState best = null;
        float bestScore = Float.MAX_VALUE;

        for(int i = 0; i < territoryZones.zones.size; i++){
            ZoneState z = territoryZones.zones.items[i];
            if(z.owner != Team.derelict && data.team.isAllied(z.owner)) continue;

            float dst = Mathf.dst(core.x, core.y, z.def.worldX(), z.def.worldY());
            float mult = 1f;
            if(style == SkirmishPlaystyle.economic && z.def.type == ZoneType.resource) mult = 0.45f;
            else if(style == SkirmishPlaystyle.turtle && (z.def.type == ZoneType.outpost || z.def.type == ZoneType.radar)) mult = 0.55f;
            else if(z.owner == Team.derelict) mult = 0.75f; //prefer neutral zones first

            float score = dst * mult;
            if(score < bestScore){
                bestScore = score;
                best = z;
            }
        }
        return best;
    }

    /** Strictly respects Fog of War: returns only an enemy core/building already discovered by this team or its allies. */
    private @Nullable Building findDiscoveredEnemyTarget(CoreBuild core){
        Building best = null;
        float bestDst = Float.MAX_VALUE;

        for(Team enemy : data.coreEnemies){
            for(CoreBuild ec : enemy.cores()){
                if(state.rules.fog && !fogControl.isDiscovered(data.team, ec.tileX(), ec.tileY())) continue;
                float d = core.dst2(ec);
                if(d < bestDst){
                    bestDst = d;
                    best = ec;
                }
            }
        }
        if(best != null) return best;

        //fallback to any discovered enemy turret/factory
        return Units.findEnemyTile(data.team, core.x, core.y, Math.max(world.unitWidth(), world.unitHeight()), b -> true);
    }

    private void dispatchSquad(Seq<Unit> pool, int count, float tx, float ty, boolean attackMove){
        int n = Math.min(count, pool.size);
        for(int i = 0; i < n; i++){
            Unit u = pool.pop();
            //spread units slightly so they don't clump on one pixel
            float ox = Mathf.range(tilesize * 2.5f);
            float oy = Mathf.range(tilesize * 2.5f);
            issueOrder(u, tx + ox, ty + oy, attackMove);
        }
    }

    private void issueOrder(Unit u, float x, float y, boolean attackMove){
        CommandAI ai = u.command();
        ai.command(attackMove ? UnitCommand.attackMoveCommand : UnitCommand.moveCommand);
        ai.commandPosition(new Vec2(
            Mathf.clamp(x, tilesize * 2f, world.unitWidth() - tilesize * 2f),
            Mathf.clamp(y, tilesize * 2f, world.unitHeight() - tilesize * 2f)
        ));
    }

    // ==================== HELPERS ====================

    private int countBlocks(arc.func.Boolf<Block> pred){
        int count = 0;
        var builds = data.buildings;
        for(int i = 0; i < builds.size; i++){
            if(pred.get(builds.items[i].block)) count++;
        }
        return count;
    }

    private boolean canAfford(CoreBuild core, Block block){
        if(!block.unlockedNow() || block.isBanned() || !block.environmentBuildable()) return false;
        if(state.rules.isInfiniteResources(data.team)) return true;
        return core.items.has(block.requirements);
    }

    private boolean tryPlacePaid(CoreBuild core, Block block, int tx, int ty, int rot){
        if(!canAfford(core, block)) return false;
        if(!Build.validPlace(block, data.team, tx, ty, rot)) return false;
        Tile tile = world.tile(tx, ty);
        if(tile == null) return false;

        if(!state.rules.isInfiniteResources(data.team)){
            core.items.remove(block.requirements);
        }
        tile.setNet(block, data.team, rot);
        return true;
    }

    private boolean tryPlaceNear(CoreBuild core, Block block, int cx, int cy, int minR, int maxR){
        if(!canAfford(core, block)) return false;
        for(int i = 0; i < 12; i++){
            int tx = cx + Mathf.random(-maxR, maxR);
            int ty = cy + Mathf.random(-maxR, maxR);
            if(Math.abs(tx - cx) < minR && Math.abs(ty - cy) < minR) continue;
            if(tryPlacePaid(core, block, tx, ty, 0)) return true;
        }
        return false;
    }
}
