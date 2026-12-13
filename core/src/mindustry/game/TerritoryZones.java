package mindustry.game;

import arc.*;
import arc.math.*;
import arc.struct.*;
import arc.util.*;
import mindustry.annotations.Annotations.*;
import mindustry.content.*;
import mindustry.entities.*;
import mindustry.game.EventType.*;
import mindustry.gen.*;
import mindustry.io.*;
import mindustry.io.SaveFileReader.*;
import mindustry.type.*;
import mindustry.world.blocks.storage.CoreBlock.*;

import java.io.*;

import static mindustry.Vars.*;

/**
 * Manages capturable strategic territory zones (C&C: Generals style Tech Structures / Oil Derricks).
 * Static zone definitions live in {@link Rules#territoryZones}; runtime ownership/progress is synced via
 * {@link CustomChunk} on save/join and {@code @Remote} updates during gameplay.
 */
public class TerritoryZones implements CustomChunk{
    /** Passive income tick interval in seconds for resource zones. */
    public static final float resourceIncomeInterval = 5f;
    /** Reinforcement spawn interval in seconds for dropzone zones. */
    public static final float dropzoneInterval = 30f;
    /** How often (seconds) server broadcasts changed zone states to clients. */
    private static final float syncInterval = 0.25f;

    /** Strategic zone archetypes with distinct team bonuses. */
    public enum ZoneType{
        /** Passive resource income deposited into the owning team's core. */
        resource,
        /** Large radar/fog-of-war vision boost for the owning team and allies. */
        radar,
        /** Forward outpost: extends build protection radius against enemy construction. */
        outpost,
        /** Forward unit drop / rally support: periodically deploys reinforcement units. */
        dropzone;

        public static final ZoneType[] all = values();

        public String localized(){
            return Core.bundle.get("zone.type." + name());
        }

        public String shortCode(){
            return switch(this){
                case resource -> "$";
                case radar -> "R";
                case outpost -> "O";
                case dropzone -> "D";
            };
        }

        @Override
        public String toString(){
            return localized();
        }
    }

    /** Static JSON-serializable zone definition stored in {@link Rules#territoryZones}. */
    public static class ZoneDef{
        public String name = "Zone";
        /** Center tile coordinates. */
        public int x, y;
        /** Capture radius in tiles. */
        public float radius = 12f;
        /** Strategic bonus archetype. */
        public ZoneType type = ZoneType.resource;
        /** Seconds required for one unit to capture this zone uncontested. */
        public float captureTime = 10f;
        /** Resource amount granted per tick (for {@link ZoneType#resource}). */
        public int incomeAmount = 25;
        /** Item name granted by {@link ZoneType#resource} zones. */
        public String itemName = "copper";
        /** Unit type name spawned by {@link ZoneType#dropzone} zones. */
        public String unitName = "dagger";

        public ZoneDef(){
        }

        public ZoneDef(String name, int x, int y, float radius, ZoneType type){
            this.name = name;
            this.x = x;
            this.y = y;
            this.radius = radius;
            this.type = type;
        }

        public float worldX(){
            return x * tilesize;
        }

        public float worldY(){
            return y * tilesize;
        }

        public float worldRadius(){
            return radius * tilesize;
        }

        /** Vision radius in tiles granted to the owning team (radar gets 2.5x, others get 1x). */
        public float visionRadiusTiles(){
            return type == ZoneType.radar ? radius * 2.5f : radius;
        }

        /** Enemy build-denial radius in world units for {@link ZoneType#outpost} zones. */
        public float outpostBuildRadius(){
            return radius * 2f * tilesize;
        }

        public Item item(){
            Item out = content.item(itemName);
            return out != null ? out : Items.copper;
        }

        public UnitType unitType(){
            UnitType out = content.unit(unitName);
            return out != null ? out : UnitTypes.dagger;
        }
    }

    /** Runtime mutable state for one zone. */
    public static class ZoneState{
        public final int index;
        public final ZoneDef def;
        /** Current owning team ({@link Team#derelict} = neutral). */
        public Team owner = Team.derelict;
        /** Team currently holding partial capture progress. */
        public Team capturingTeam = Team.derelict;
        /** Capture progress in [0, 1]. 1 = fully owned by {@link #owner}. */
        public float progress = 0f;
        /** True when 2+ opposing alliances have units inside the capture radius. */
        public boolean contested = false;

        /** Server-only timer for periodic bonuses (income / unit drop). */
        float bonusTimer = 0f;
        /** Last synced values to avoid redundant network packets. */
        Team lastSyncedOwner = Team.derelict;
        Team lastSyncedCapturing = Team.derelict;
        float lastSyncedProgress = -1f;
        boolean lastSyncedContested = false;

        public ZoneState(int index, ZoneDef def){
            this.index = index;
            this.def = def;
        }
    }

    public final Seq<ZoneState> zones = new Seq<>(ZoneState.class);

    /** Representative team of the alliance currently holding a strict majority of zones, or {@link Team#derelict} if none. */
    public Team dominantTeam = Team.derelict;
    /** Seconds the dominant alliance has held the majority (counts up to {@link Rules#territoryHoldTime}). */
    public float dominanceTimer = 0f;

    private float syncTimer = 0f;
    private Team lastSyncedDominant = Team.derelict;
    private float lastSyncedDominanceTimer = -1f;

    //reusable scratch collections to avoid per-frame allocations
    private final IntIntMap allianceCounts = new IntIntMap();
    private final IntMap<Team> allianceRep = new IntMap<>();
    private final IntIntMap teamUnitCounts = new IntIntMap();

    public TerritoryZones(){
        Events.on(ResetEvent.class, e -> clear());
        Events.on(WorldLoadEvent.class, e -> {
            //rebuild runtime states from rules if not already loaded from save chunk
            if(zones.size != state.rules.territoryZones.size){
                rebuildFromRules();
            }
        });

        SaveVersion.addCustomChunk("territory-zones", this);
    }

    public void clear(){
        zones.clear();
        dominantTeam = Team.derelict;
        dominanceTimer = 0f;
        syncTimer = 0f;
        lastSyncedDominant = Team.derelict;
        lastSyncedDominanceTimer = -1f;
    }

    /** Rebuilds fresh neutral runtime states matching {@link Rules#territoryZones}. */
    public void rebuildFromRules(){
        clear();
        var defs = state.rules.territoryZones;
        for(int i = 0; i < defs.size; i++){
            zones.add(new ZoneState(i, defs.get(i)));
        }
    }

    public boolean hasZones(){
        return !state.rules.territoryZones.isEmpty();
    }

    /** @return whether enemy team {@code team} is blocked from building at (wx, wy) by an opposing owned {@link ZoneType#outpost}. */
    public boolean anyEnemyOutpostWithinBuildRadius(Team team, float wx, float wy){
        if(zones.isEmpty() || team == Team.derelict) return false;
        for(int i = 0; i < zones.size; i++){
            ZoneState z = zones.items[i];
            if(z.def.type == ZoneType.outpost && z.owner != Team.derelict && !team.isAllied(z.owner)){
                float r = z.def.outpostBuildRadius();
                if(Mathf.within(z.def.worldX(), z.def.worldY(), wx, wy, r)){
                    return true;
                }
            }
        }
        return false;
    }

    /** Server-side tick: capture progression, zone bonuses, dominance timer, and client sync. */
    public void update(){
        if(state.rules.territoryZones.isEmpty()){
            if(!zones.isEmpty()) clear();
            return;
        }
        if(zones.size != state.rules.territoryZones.size){
            rebuildFromRules();
        }

        float dt = Time.delta / 60f;
        if(dt <= 0f) return;

        for(int i = 0; i < zones.size; i++){
            updateZone(zones.items[i], dt);
        }

        updateDominance(dt);

        if(net.server()){
            syncTimer += dt;
            if(syncTimer >= syncInterval){
                syncTimer = 0f;
                broadcastChanges();
            }
        }
    }

    private void updateZone(ZoneState z, float dt){
        float wx = z.def.worldX();
        float wy = z.def.worldY();
        float wr = z.def.worldRadius();
        float captureDuration = Math.max(1f, z.def.captureTime);

        allianceCounts.clear();
        allianceRep.clear();
        teamUnitCounts.clear();

        Units.nearby(null, wx - wr, wy - wr, wr * 2f, wr * 2f, u -> {
            if(u.dead() || !u.isAdded() || u.team == Team.derelict) return;
            if(!u.within(wx, wy, wr + u.hitSize / 2f)) return;

            int key = u.team.allianceKey();
            allianceCounts.increment(key, 0, 1);
            teamUnitCounts.increment(u.team.id, 0, 1);
            //pick the team with most units in this alliance as the capturer
            Team currentRep = allianceRep.get(key);
            if(currentRep == null || teamUnitCounts.get(u.team.id, 0) > teamUnitCounts.get(currentRep.id, 0)){
                allianceRep.put(key, u.team);
            }
        });

        int presentAlliances = allianceCounts.size;
        boolean wasContested = z.contested;

        if(presentAlliances >= 2){
            z.contested = true;
            if(!wasContested){
                Events.fire(new ZoneContestedEvent(z));
            }
        }else if(presentAlliances == 1){
            z.contested = false;
            int key = allianceCounts.keys().next();
            int unitCount = allianceCounts.get(key, 1);
            Team capturer = allianceRep.get(key);

            //1 unit = 1x speed, up to 1.75x with 6+ units
            float speed = (1f + 0.15f * Math.min(unitCount - 1, 5)) / captureDuration;

            if(z.owner == Team.derelict){
                if(z.capturingTeam == Team.derelict || z.capturingTeam.isAllied(capturer)){
                    z.capturingTeam = capturer;
                    z.progress = Math.min(1f, z.progress + dt * speed);
                    if(z.progress >= 1f){
                        onCaptured(z, capturer);
                    }
                }else{
                    z.progress -= dt * speed;
                    if(z.progress <= 0f){
                        z.progress = 0f;
                        z.capturingTeam = capturer;
                    }
                }
            }else if(z.owner.isAllied(capturer)){
                //defending / re-securing own zone
                z.capturingTeam = z.owner;
                z.progress = Math.min(1f, z.progress + dt * speed);
            }else{
                //de-capturing enemy zone
                z.progress -= dt * speed;
                if(z.progress <= 0f){
                    Team prev = z.owner;
                    z.owner = Team.derelict;
                    z.progress = 0f;
                    z.capturingTeam = capturer;
                    z.bonusTimer = 0f;
                    Events.fire(new ZoneCaptureEvent(z, prev, Team.derelict));
                }
            }
        }else{
            z.contested = false;
            float decayRate = 0.25f / captureDuration;
            if(z.owner == Team.derelict && z.progress > 0f){
                z.progress = Math.max(0f, z.progress - dt * decayRate);
                if(z.progress == 0f) z.capturingTeam = Team.derelict;
            }else if(z.owner != Team.derelict && z.progress < 1f){
                z.progress = Math.min(1f, z.progress + dt * decayRate);
            }
        }

        //apply owned zone bonuses
        if(z.owner != Team.derelict && z.owner.isAlive() && !z.contested){
            applyZoneBonus(z, dt);
        }
    }

    private void onCaptured(ZoneState z, Team newOwner){
        Team prev = z.owner;
        z.owner = newOwner;
        z.capturingTeam = newOwner;
        z.progress = 1f;
        z.bonusTimer = 0f;

        Events.fire(new ZoneCaptureEvent(z, prev, newOwner));
        Call.sendMessage(Core.bundle.format("zone.captured", newOwner.coloredName(), z.def.name, z.def.type.localized()));

        //reveal static fog immediately for newly captured zone
        if(state.rules.fog){
            fogControl.forceUpdateZone(newOwner, z.def.x, z.def.y, Mathf.round(z.def.visionRadiusTiles()));
        }
    }

    private void applyZoneBonus(ZoneState z, float dt){
        switch(z.def.type){
            case resource -> {
                z.bonusTimer += dt;
                if(z.bonusTimer >= resourceIncomeInterval){
                    z.bonusTimer -= resourceIncomeInterval;
                    CoreBuild core = z.owner.core();
                    if(core != null){
                        Item item = z.def.item();
                        int maxAdd = Math.max(0, core.storageCapacity - core.items.get(item));
                        int add = Math.min(Math.max(1, z.def.incomeAmount), maxAdd);
                        if(add > 0){
                            core.items.add(item, add);
                        }
                    }
                }
            }
            case dropzone -> {
                z.bonusTimer += dt;
                if(z.bonusTimer >= dropzoneInterval){
                    z.bonusTimer -= dropzoneInterval;
                    UnitType type = z.def.unitType();
                    if(Units.canCreate(z.owner, type)){
                        Unit unit = type.spawn(z.owner, z.def.worldX() + Mathf.range(tilesize), z.def.worldY() + Mathf.range(tilesize));
                        Units.notifyUnitSpawn(unit);
                        Call.effect(Fx.spawn, unit.x, unit.y, 0f, z.owner.color);
                    }
                }
            }
            case radar, outpost -> {
                //passive continuous bonuses handled in FogControl/FogRenderer and Build/Teams
            }
        }
    }

    private void updateDominance(float dt){
        if(!state.rules.territoryVictory || zones.isEmpty()){
            dominantTeam = Team.derelict;
            dominanceTimer = 0f;
            return;
        }

        allianceCounts.clear();
        allianceRep.clear();

        for(int i = 0; i < zones.size; i++){
            ZoneState z = zones.items[i];
            if(z.owner == Team.derelict) continue;
            int key = z.owner.allianceKey();
            allianceCounts.increment(key, 0, 1);
            if(!allianceRep.containsKey(key)){
                allianceRep.put(key, z.owner);
            }
        }

        int majority = zones.size / 2 + 1;
        Team leader = Team.derelict;
        var entries = allianceCounts.entries();
        while(entries.hasNext){
            var e = entries.next();
            if(e.value >= majority){
                leader = allianceRep.get(e.key);
                break;
            }
        }

        if(leader == Team.derelict){
            dominantTeam = Team.derelict;
            dominanceTimer = 0f;
        }else if(dominantTeam != Team.derelict && dominantTeam.isAllied(leader)){
            dominanceTimer = Math.min(state.rules.territoryHoldTime, dominanceTimer + dt);
        }else{
            dominantTeam = leader;
            dominanceTimer = dt;
        }
    }

    /** @return winning team if an alliance completed the Territory Dominance countdown, otherwise null. */
    public @Nullable Team checkDominanceVictory(){
        if(!state.rules.territoryVictory || zones.isEmpty()) return null;
        if(dominantTeam != Team.derelict && dominanceTimer >= state.rules.territoryHoldTime){
            return dominantTeam;
        }
        return null;
    }

    /** @return number of zones currently owned by {@code team} or its allies. */
    public int countOwnedByAlliance(Team team){
        int count = 0;
        for(int i = 0; i < zones.size; i++){
            ZoneState z = zones.items[i];
            if(z.owner != Team.derelict && team.isAllied(z.owner)) count++;
        }
        return count;
    }

    private void broadcastChanges(){
        for(int i = 0; i < zones.size; i++){
            ZoneState z = zones.items[i];
            if(z.owner != z.lastSyncedOwner || z.capturingTeam != z.lastSyncedCapturing
                || Math.abs(z.progress - z.lastSyncedProgress) > 0.01f || z.contested != z.lastSyncedContested){
                z.lastSyncedOwner = z.owner;
                z.lastSyncedCapturing = z.capturingTeam;
                z.lastSyncedProgress = z.progress;
                z.lastSyncedContested = z.contested;
                Call.syncTerritoryZone(z.index, (byte)z.owner.id, (byte)z.capturingTeam.id, z.progress, z.contested);
            }
        }

        if(dominantTeam != lastSyncedDominant || Math.abs(dominanceTimer - lastSyncedDominanceTimer) > 0.2f){
            lastSyncedDominant = dominantTeam;
            lastSyncedDominanceTimer = dominanceTimer;
            Call.syncTerritoryDominance((byte)dominantTeam.id, dominanceTimer);
        }
    }

    @Remote(variants = Variant.both)
    public static void syncTerritoryZone(int index, byte ownerId, byte capturingId, float progress, boolean contested){
        if(territoryZones == null) return;
        if(territoryZones.zones.size != state.rules.territoryZones.size){
            territoryZones.rebuildFromRules();
        }
        if(index < 0 || index >= territoryZones.zones.size) return;
        ZoneState z = territoryZones.zones.get(index);
        Team newOwner = Team.get(ownerId & 0xff);
        if(z.owner != newOwner && state.rules.fog && newOwner != Team.derelict){
            fogControl.forceUpdateZone(newOwner, z.def.x, z.def.y, Mathf.round(z.def.visionRadiusTiles()));
        }
        z.owner = newOwner;
        z.capturingTeam = Team.get(capturingId & 0xff);
        z.progress = progress;
        z.contested = contested;
    }

    @Remote(variants = Variant.both, unreliable = true)
    public static void syncTerritoryDominance(byte dominantTeamId, float dominanceTimer){
        if(territoryZones == null) return;
        territoryZones.dominantTeam = Team.get(dominantTeamId & 0xff);
        territoryZones.dominanceTimer = dominanceTimer;
    }

    @Override
    public boolean shouldWrite(){
        return !zones.isEmpty();
    }

    @Override
    public void write(DataOutput stream) throws IOException{
        stream.writeByte(1); //version
        stream.writeShort(zones.size);
        for(int i = 0; i < zones.size; i++){
            ZoneState z = zones.items[i];
            stream.writeByte(z.owner.id);
            stream.writeByte(z.capturingTeam.id);
            stream.writeFloat(z.progress);
            stream.writeBoolean(z.contested);
            stream.writeFloat(z.bonusTimer);
        }
        stream.writeByte(dominantTeam.id);
        stream.writeFloat(dominanceTimer);
    }

    @Override
    public void read(DataInput stream) throws IOException{
        rebuildFromRules();
        byte version = stream.readByte();
        if(version != 1) return;
        int count = stream.readUnsignedShort();
        for(int i = 0; i < count; i++){
            Team owner = Team.get(stream.readUnsignedByte());
            Team capturing = Team.get(stream.readUnsignedByte());
            float progress = stream.readFloat();
            boolean contested = stream.readBoolean();
            float bonusTimer = stream.readFloat();
            if(i < zones.size){
                ZoneState z = zones.get(i);
                z.owner = owner;
                z.capturingTeam = capturing;
                z.progress = progress;
                z.contested = contested;
                z.bonusTimer = bonusTimer;
            }
        }
        dominantTeam = Team.get(stream.readUnsignedByte());
        dominanceTimer = stream.readFloat();
    }
}
