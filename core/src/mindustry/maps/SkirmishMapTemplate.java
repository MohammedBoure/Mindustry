package mindustry.maps;

import arc.files.*;
import arc.math.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.game.TerritoryZones.*;
import mindustry.io.*;
import mindustry.world.*;
import mindustry.world.blocks.environment.*;

import java.io.*;

import static mindustry.Vars.*;

/**
 * Generates the bundled balanced 1v1 Skirmish template map ("Skirmish Crossroads") following
 * {@code SKIRMISH_MAP_STANDARD.md}: 180-degree rotational symmetry, 3 lanes with choke points,
 * tiered resource clusters, and 5 strategic Territory Zones.
 */
public class SkirmishMapTemplate{
    public static final int size = 180;

    /** Populates {@link Vars#world} with the symmetrical 1v1 Skirmish Crossroads map and returns its metadata tags. */
    public static StringMap generateCrossroads(){
        world.beginMapLoad();
        Tiles tiles = world.resize(size, size);

        int mid = size / 2;

        //1. Base terrain (stone/basalt floor)
        for(int x = 0; x < size; x++){
            for(int y = 0; y < size; y++){
                Floor floor = ((x + y) / 6) % 2 == 0 ? (Floor)Blocks.stone : (Floor)Blocks.basalt;
                //center crossroads plaza
                if(Mathf.within(x, y, mid, mid, 20f)){
                    floor = (Floor)Blocks.metalFloor;
                }
                tiles.set(x, y, new Tile(x, y, floor, Blocks.air, Blocks.air));
            }
        }

        //2. Border walls (4 tiles thick)
        for(int x = 0; x < size; x++){
            for(int y = 0; y < size; y++){
                if(x < 4 || y < 4 || x >= size - 4 || y >= size - 4){
                    tiles.getn(x, y).setBlock(Blocks.stoneWall);
                }
            }
        }

        //3. Symmetrical choke-point ridges forming 3 lanes (center crossroads + NW/SE flanks)
        placeSymmetricWall(tiles, 62, 76, 10, 4);
        placeSymmetricWall(tiles, 76, 62, 4, 10);
        placeSymmetricWall(tiles, 42, 95, 14, 5);
        placeSymmetricWall(tiles, 95, 42, 5, 14);
        placeSymmetricWall(tiles, 55, 128, 12, 4);

        //4. Safe starting ores near each base (180-degree rotational symmetry)
        //Sharded spawn at (26, 26), Crux spawn at (154, 154)
        placeSymmetricOre(tiles, 18, 34, 4, Blocks.oreCopper);
        placeSymmetricOre(tiles, 34, 18, 4, Blocks.oreLead);
        placeSymmetricOre(tiles, 22, 42, 3, Blocks.oreCoal);
        placeSymmetricOre(tiles, 42, 22, 3, Blocks.oreCopper);

        //5. Natural expansion ores (semi-contested)
        placeSymmetricOre(tiles, 58, 30, 4, Blocks.oreCopper);
        placeSymmetricOre(tiles, 30, 58, 4, Blocks.oreLead);
        placeSymmetricOre(tiles, 68, 44, 3, Blocks.oreCoal);

        //6. High-value contested Titanium & Thorium in flank/mid choke points
        placeSymmetricOre(tiles, 46, 118, 4, Blocks.oreTitanium);
        placeSymmetricOre(tiles, 118, 46, 4, Blocks.oreTitanium);
        placeSymmetricOre(tiles, 82, 106, 3, Blocks.oreThorium);

        //7. Symmetrical Team Cores (Sharded vs Crux)
        tiles.getn(26, 26).setBlock(Blocks.coreShard, Team.sharded);
        tiles.getn(size - 26, size - 26).setBlock(Blocks.coreShard, Team.crux);

        world.endMapLoad();

        //8. Configure Skirmish rules + 5 balanced Territory Zones
        Rules rules = Gamemode.skirmish.apply(new Rules());
        rules.territoryVictory = true;
        rules.territoryHoldTime = 120f;
        rules.territoryZones.clear();

        //Center: Forward Outpost
        rules.territoryZones.add(new ZoneDef("Central Outpost", mid, mid, 13f, ZoneType.outpost));

        //Symmetrical Supply Depots (SW & NE)
        ZoneDef swDepot = new ZoneDef("South Supply Depot", 46, 86, 11f, ZoneType.resource);
        swDepot.itemName = "copper";
        swDepot.incomeAmount = 30;
        rules.territoryZones.add(swDepot);

        ZoneDef neDepot = new ZoneDef("North Supply Depot", size - 46, size - 86, 11f, ZoneType.resource);
        neDepot.itemName = "copper";
        neDepot.incomeAmount = 30;
        rules.territoryZones.add(neDepot);

        //Symmetrical Strategic Tech Zones (NW Radar, SE Drop Zone)
        rules.territoryZones.add(new ZoneDef("West Radar Ridge", 46, 134, 11f, ZoneType.radar));

        ZoneDef seDrop = new ZoneDef("East Drop Zone", size - 46, size - 134, 11f, ZoneType.dropzone);
        seDrop.unitName = "dagger";
        rules.territoryZones.add(seDrop);

        state.rules = rules;

        StringMap tags = new StringMap();
        tags.put("name", "Skirmish Crossroads");
        tags.put("author", "RTS Fork");
        tags.put("description", "Balanced 1v1 symmetrical RTS skirmish map with 3 lanes, choke-point Titanium/Thorium, and 5 capturable Territory Zones.");
        tags.put("rules", JsonIO.write(rules));
        return tags;
    }

    /** Writes the generated 1v1 map directly to {@code dest} using Mindustry's native {@link MapIO#writeMap}. */
    public static void writeCrossroads(Fi dest) throws IOException{
        StringMap tags = generateCrossroads();
        Map map = new Map(dest, size, size, tags, false);
        MapIO.writeMap(dest, map, false);
    }

    private static void placeSymmetricWall(Tiles tiles, int cx, int cy, int halfW, int halfH){
        fillWall(tiles, cx, cy, halfW, halfH);
        fillWall(tiles, size - 1 - cx, size - 1 - cy, halfW, halfH);
    }

    private static void fillWall(Tiles tiles, int cx, int cy, int halfW, int halfH){
        for(int x = cx - halfW; x <= cx + halfW; x++){
            for(int y = cy - halfH; y <= cy + halfH; y++){
                if(x >= 5 && y >= 5 && x < size - 5 && y < size - 5){
                    tiles.getn(x, y).setBlock(Blocks.stoneWall);
                }
            }
        }
    }

    private static void placeSymmetricOre(Tiles tiles, int cx, int cy, int rad, Block ore){
        fillOre(tiles, cx, cy, rad, ore);
        fillOre(tiles, size - 1 - cx, size - 1 - cy, rad, ore);
    }

    private static void fillOre(Tiles tiles, int cx, int cy, int rad, Block ore){
        for(int x = cx - rad; x <= cx + rad; x++){
            for(int y = cy - rad; y <= cy + rad; y++){
                if(x >= 5 && y >= 5 && x < size - 5 && y < size - 5 && Mathf.within(x, y, cx, cy, rad + 0.4f)){
                    Tile t = tiles.getn(x, y);
                    if(t.block() == Blocks.air){
                        t.setOverlay(ore);
                    }
                }
            }
        }
    }
}
