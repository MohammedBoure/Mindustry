package mindustry.game;

import arc.struct.*;
import arc.util.*;
import mindustry.game.Rules.*;
import mindustry.maps.*;

/** Match setup model for skirmish games: one {@link Slot} per team on the map. Used by the setup dialog and usable headless. */
public class SkirmishSetup{
    /** Maximum number of selectable alliance ids (0 = none). */
    public static final int maxAlliances = 4;

    /** One team slot of a skirmish match. */
    public static class Slot{
        public final Team team;
        /** If true, the slot is played by humans (local player / joining clients); otherwise by the skirmish AI. */
        public boolean human;
        public SkirmishDifficulty difficulty = SkirmishDifficulty.medium;
        /** Alliance id; 0 = plays alone. */
        public int alliance;

        public Slot(Team team, boolean human){
            this.team = team;
            this.human = human;
        }

        /** Cycles human -> easy -> medium -> hard -> brutal -> human. */
        public void cycleController(){
            if(human){
                human = false;
                difficulty = SkirmishDifficulty.easy;
            }else if(difficulty.ordinal() + 1 < SkirmishDifficulty.all.length){
                difficulty = SkirmishDifficulty.all[difficulty.ordinal() + 1];
            }else{
                human = true;
            }
        }

        public void cycleAlliance(){
            alliance = (alliance + 1) % (maxAlliances + 1);
        }
    }

    /** @return default slots for the map: first team is human, the rest are medium AI, nobody is allied. */
    public static Seq<Slot> defaultSlots(Map map){
        Seq<Slot> out = new Seq<>();
        Seq<Team> teams = new Seq<>();
        map.teams.each(id -> {
            Team team = Team.get(id);
            if(team != Team.derelict) teams.add(team);
        });
        teams.sort();

        for(Team team : teams){
            out.add(new Slot(team, out.isEmpty()));
        }
        return out;
    }

    /** @return a bundle key describing why the slots are invalid, or null if the match can start. */
    public static @Nullable String validate(Seq<Slot> slots){
        if(!slots.contains(s -> s.human)) return "skirmish.error.nohuman";

        IntSet alliances = new IntSet();
        for(Slot slot : slots){
            alliances.add(slot.alliance != 0 ? slot.alliance : -(slot.team.id + 1));
        }
        if(alliances.size < 2) return "skirmish.error.onealliance";
        return null;
    }

    /**
     * Writes the slot configuration into the rules.
     * Easy/Medium/Hard AI never receive resource bonuses; only Brutal gets {@code brutalBonus} on build, unit production and mining speed.
     */
    public static void apply(Rules rules, Seq<Slot> slots, float brutalBonus){
        for(Slot slot : slots){
            TeamRule tr = rules.teams.get(slot.team);
            tr.alliance = slot.alliance;
            tr.skirmishAi = !slot.human;
            tr.aiDifficulty = slot.difficulty;

            if(slot.human){
                tr.rtsAi = false;
                tr.buildAi = false;
                continue;
            }

            //skirmish AI is a player-style team: it obeys fog and the same rules, difficulty only changes behavior parameters.
            tr.rtsAi = true;
            tr.buildAi = true;
            switch(slot.difficulty){
                case easy -> {
                    tr.buildAiTier = 0.3f;
                    tr.rtsMinSquad = 8;
                    tr.rtsMinWeight = 1.8f;
                }
                case medium -> {
                    tr.buildAiTier = 0.6f;
                    tr.rtsMinSquad = 5;
                    tr.rtsMinWeight = 1.4f;
                }
                case hard, brutal -> {
                    tr.buildAiTier = 1f;
                    tr.rtsMinSquad = 4;
                    tr.rtsMinWeight = 1.2f;
                }
            }

            if(slot.difficulty.bonus){
                tr.buildSpeedMultiplier = brutalBonus;
                tr.unitBuildSpeedMultiplier = brutalBonus;
                tr.unitMineSpeedMultiplier = brutalBonus;
            }
        }
    }
}
