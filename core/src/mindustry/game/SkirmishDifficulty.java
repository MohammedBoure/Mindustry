package mindustry.game;

import arc.*;

/** Difficulty of the skirmish AI. Only {@link #brutal} receives a resource/production bonus; all others play without cheats. */
public enum SkirmishDifficulty{
    /** Slow decisions, late expansion, weak mixed armies, little tactical focus. */
    easy(0.5f, false),
    medium(1f, false),
    hard(2f, false),
    /** Same decision quality as hard, but receives a configurable resource/production multiplier ({@link #defaultBonus} by default). */
    brutal(2f, true);

    /** Default production multiplier for {@link #brutal}. */
    public static final float defaultBonus = 1.35f;
    public static final SkirmishDifficulty[] all = values();

    /** Relative AI decision speed (1 = baseline). Consumed by the skirmish AI in a later phase. */
    public final float decisionSpeed;
    /** Whether this difficulty may receive a production bonus. */
    public final boolean bonus;

    SkirmishDifficulty(float decisionSpeed, boolean bonus){
        this.decisionSpeed = decisionSpeed;
        this.bonus = bonus;
    }

    public String localized(){
        return Core.bundle.get("skirmish.difficulty." + name());
    }

    @Override
    public String toString(){
        return localized();
    }
}
