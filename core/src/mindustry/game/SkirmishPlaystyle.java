package mindustry.game;

import arc.*;

/** Strategic playstyle for the dynamic {@link mindustry.ai.SkirmishAI}. */
public enum SkirmishPlaystyle{
    /** Steady economy, moderate defense, balanced mixed squads, contests zones. */
    balanced(7, 6, 4, 2),
    /** Early light-unit pressure, small fast attack squads, minimal defense. */
    rush(4, 2, 3, 3),
    /** Layered turret and wall defense around core/zones, large late counter-attack squads. */
    turtle(12, 14, 4, 2),
    /** Fast resource expansion, high drill/power investment, prioritizes Supply Depots. */
    economic(9, 4, 8, 3);

    public static final SkirmishPlaystyle[] all = values();

    /** Target combat squad size before launching coordinated assaults. */
    public final int assaultSquadSize;
    /** Target number of defensive turrets to build around core/outposts. */
    public final int targetTurrets;
    /** Target number of resource drills to build dynamically. */
    public final int targetDrills;
    /** Target number of unit factories to build dynamically. */
    public final int targetFactories;

    SkirmishPlaystyle(int assaultSquadSize, int targetTurrets, int targetDrills, int targetFactories){
        this.assaultSquadSize = assaultSquadSize;
        this.targetTurrets = targetTurrets;
        this.targetDrills = targetDrills;
        this.targetFactories = targetFactories;
    }

    public String localized(){
        return Core.bundle.get("skirmish.playstyle." + name());
    }

    @Override
    public String toString(){
        return localized();
    }
}
