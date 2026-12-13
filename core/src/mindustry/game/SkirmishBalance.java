package mindustry.game;

import arc.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.game.EventType.*;
import mindustry.type.*;
import mindustry.world.blocks.defense.turrets.*;

import static mindustry.Vars.*;

/**
 * Mode-specific combat role balance overrides for {@link Gamemode#skirmish}.
 * <p>
 * Preserves vanilla Mindustry stats in Campaign/Survival/Sandbox/PvP by snapshotting baseline
 * values on first apply and restoring them cleanly on {@link ResetEvent} or non-skirmish loads.
 * Deterministic on both server and clients whenever {@link Rules#skirmish} is enabled.
 * <p>
 * Rock-Paper-Scissors roles:
 * <ul>
 *   <li><b>Light Raiders / Scouts</b> ({@code dagger}, {@code nova}, {@code crawler}): higher speed & scouting vision, soft vs tanks/turrets.</li>
 *   <li><b>Heavy Tanks / Assault</b> ({@code mace}, {@code atrax}, {@code scepter}): higher HP & armor, crushes raiders, countered by artillery & air.</li>
 *   <li><b>Long-Range Siege / Artillery</b> ({@code fortress}, {@code hail}, {@code ripple}): extended range to break turtle choke points, vulnerable if flanked.</li>
 *   <li><b>Air & Anti-Air</b> ({@code flare}, {@code horizon}, {@code scatter}, {@code cyclone}): strong air scouting/harassment hard-countered by boosted AA.</li>
 * </ul>
 */
public class SkirmishBalance{
    private static boolean applied = false;

    private static class UnitBaseline{
        final UnitType type;
        final float health, speed, armor, fogRadius;

        UnitBaseline(UnitType type){
            this.type = type;
            this.health = type.health;
            this.speed = type.speed;
            this.armor = type.armor;
            this.fogRadius = type.fogRadius;
        }

        void restore(){
            type.health = health;
            type.speed = speed;
            type.armor = armor;
            type.fogRadius = fogRadius;
        }
    }

    private static class TurretBaseline{
        final Turret turret;
        final float range, reload;

        TurretBaseline(Turret turret){
            this.turret = turret;
            this.range = turret.range;
            this.reload = turret.reload;
        }

        void restore(){
            turret.range = range;
            turret.reload = reload;
        }
    }

    private static final Seq<UnitBaseline> unitBaselines = new Seq<>(UnitBaseline.class);
    private static final Seq<TurretBaseline> turretBaselines = new Seq<>(TurretBaseline.class);

    public static void init(){
        Events.on(WorldLoadEvent.class, e -> sync());
        Events.on(RulesLoadEvent.class, e -> sync());
        Events.on(ResetEvent.class, e -> restore());
    }

    /** Applies or restores overrides to match {@code state.rules.skirmish}. */
    public static void sync(){
        if(state != null && state.rules != null && state.rules.skirmish && !state.isEditor()){
            apply();
        }else{
            restore();
        }
    }

    public static void apply(){
        if(applied) return;
        snapshotIfNeeded();

        //0. Core player ships (Serpulo alpha/beta/gamma default to fogRadius = 0f in vanilla)
        tuneUnit(UnitTypes.alpha, UnitTypes.alpha.health, UnitTypes.alpha.speed, UnitTypes.alpha.armor, 20f);
        tuneUnit(UnitTypes.beta, UnitTypes.beta.health, UnitTypes.beta.speed, UnitTypes.beta.armor, 22f);
        tuneUnit(UnitTypes.gamma, UnitTypes.gamma.health, UnitTypes.gamma.speed, UnitTypes.gamma.armor, 24f);

        //1. Light Raiders & Scouts: faster raids & better Fog of War vision
        tuneUnit(UnitTypes.dagger, 155f, UnitTypes.dagger.speed * 1.18f, 1f, 26f);
        tuneUnit(UnitTypes.nova, 125f, UnitTypes.nova.speed * 1.15f, 1f, 24f);
        tuneUnit(UnitTypes.crawler, 180f, UnitTypes.crawler.speed * 1.15f, 0f, 18f);

        //2. Heavy Frontline Tanks / Assault: tougher vs light fire
        tuneUnit(UnitTypes.mace, 640f, UnitTypes.mace.speed * 0.96f, 6f, 22f);
        tuneUnit(UnitTypes.atrax, 700f, UnitTypes.atrax.speed * 0.96f, 5f, 22f);
        tuneUnit(UnitTypes.scepter, 9500f, UnitTypes.scepter.speed, 22f, 28f);

        //3. Siege / Artillery: sharper glass-cannon siege identity
        tuneUnit(UnitTypes.fortress, 820f, UnitTypes.fortress.speed * 0.95f, 7f, 22f);
        tuneTurret((Turret)Blocks.hail, 1.12f, 1.0f);
        tuneTurret((Turret)Blocks.ripple, 1.10f, 1.0f);

        //4. Aircraft & Dedicated Anti-Air: high scout vision on Flare, crisp AA counter on Scatter/Cyclone
        tuneUnit(UnitTypes.flare, 65f, UnitTypes.flare.speed * 1.05f, 0f, 32f);
        tuneUnit(UnitTypes.horizon, 380f, UnitTypes.horizon.speed * 1.06f, 3f, 24f);
        tuneTurret((Turret)Blocks.scatter, 1.12f, 0.85f);
        tuneTurret((Turret)Blocks.cyclone, 1.06f, 0.92f);

        applied = true;
    }

    public static void restore(){
        if(!applied) return;
        for(int i = 0; i < unitBaselines.size; i++){
            unitBaselines.items[i].restore();
        }
        for(int i = 0; i < turretBaselines.size; i++){
            turretBaselines.items[i].restore();
        }
        applied = false;
    }

    private static void snapshotIfNeeded(){
        if(!unitBaselines.isEmpty()) return;

        UnitType[] units = {
            UnitTypes.alpha, UnitTypes.beta, UnitTypes.gamma,
            UnitTypes.dagger, UnitTypes.nova, UnitTypes.crawler,
            UnitTypes.mace, UnitTypes.atrax, UnitTypes.scepter,
            UnitTypes.fortress, UnitTypes.flare, UnitTypes.horizon
        };
        for(UnitType u : units){
            if(u != null) unitBaselines.add(new UnitBaseline(u));
        }

        Turret[] turrets = {
            (Turret)Blocks.hail, (Turret)Blocks.ripple,
            (Turret)Blocks.scatter, (Turret)Blocks.cyclone
        };
        for(Turret t : turrets){
            if(t != null) turretBaselines.add(new TurretBaseline(t));
        }
    }

    private static void tuneUnit(UnitType type, float health, float speed, float armor, float fogRadius){
        if(type == null) return;
        type.health = health;
        type.speed = speed;
        type.armor = armor;
        type.fogRadius = fogRadius;
    }

    private static void tuneTurret(Turret turret, float rangeMult, float reloadMult){
        if(turret == null) return;
        turret.range *= rangeMult;
        turret.reload *= reloadMult;
    }
}
