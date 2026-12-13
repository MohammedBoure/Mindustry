import arc.files.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.io.*;
import mindustry.maps.*;
import mindustry.world.blocks.defense.turrets.*;
import org.junit.jupiter.api.*;

import java.io.*;

import static mindustry.Vars.*;
import static org.junit.jupiter.api.Assertions.*;

public class SkirmishTests{

    @BeforeAll
    static void setup(){
        ApplicationTests.launchApplication();
    }

    @Test
    void generateAndValidateCrossroadsMap() throws IOException{
        Fi dest = new Fi("maps/default/skirmishCrossroads.msav");
        if(!dest.exists()){
            SkirmishMapTemplate.writeCrossroads(dest);
        }

        assertTrue(dest.exists(), "skirmishCrossroads.msav must exist");
        Map map = MapIO.createMap(dest, false);
        MapIO.generatePreview(map).dispose();
        assertEquals("Skirmish Crossroads", map.name());
        assertEquals(SkirmishMapTemplate.size, map.width);
        assertEquals(SkirmishMapTemplate.size, map.height);
        assertTrue(Gamemode.skirmish.valid(map), "Map must be valid for Gamemode.skirmish");
        assertEquals(2, map.teams.size, "1v1 map must have 2 teams");

        Rules rules = map.applyRules(Gamemode.skirmish);
        assertTrue(rules.skirmish);
        assertTrue(rules.fog);
        assertTrue(rules.territoryVictory);
        assertEquals(5, rules.territoryZones.size, "Skirmish Crossroads must define 5 Territory Zones");
    }

    @Test
    void skirmishBalanceApplyAndRestore(){
        SkirmishBalance.restore();
        float baseDaggerSpeed = UnitTypes.dagger.speed;
        float baseMaceHealth = UnitTypes.mace.health;
        float baseScatterReload = ((Turret)Blocks.scatter).reload;

        SkirmishBalance.apply();
        assertTrue(UnitTypes.alpha.fogRadius > 0f, "Core ship Alpha must reveal fog in Skirmish");
        assertTrue(UnitTypes.dagger.speed > baseDaggerSpeed, "Dagger speed should increase in Skirmish");
        assertTrue(UnitTypes.mace.health > baseMaceHealth, "Mace health should increase in Skirmish");
        assertTrue(((Turret)Blocks.scatter).reload < baseScatterReload, "Scatter AA reload should be faster in Skirmish");

        SkirmishBalance.restore();
        assertEquals(baseDaggerSpeed, UnitTypes.dagger.speed, 0.001f);
        assertEquals(baseMaceHealth, UnitTypes.mace.health, 0.001f);
        assertEquals(baseScatterReload, ((Turret)Blocks.scatter).reload, 0.001f);
    }

    @Test
    void skirmishAiUpdateDoesNotThrow(){
        SkirmishMapTemplate.generateCrossroads();
        var crux = Team.crux.data();
        crux.team.rules().skirmishAi = true;
        crux.team.rules().aiDifficulty = SkirmishDifficulty.hard;
        crux.team.rules().aiPlaystyle = SkirmishPlaystyle.rush;
        if(crux.core() != null){
            crux.core().items.add(Items.copper, 500);
            crux.core().items.add(Items.lead, 500);
        }
        var ai = new mindustry.ai.SkirmishAI(crux);
        assertDoesNotThrow(ai::update);
    }
}
