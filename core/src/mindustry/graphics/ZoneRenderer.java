package mindustry.graphics;

import arc.*;
import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.math.*;
import arc.util.*;
import mindustry.game.*;
import mindustry.game.TerritoryZones.*;
import mindustry.ui.*;

import static mindustry.Vars.*;

/** Renders capturable territory zones in world space: capture radius rings, ownership color, and in-world progress bars. */
public class ZoneRenderer{
    private static final Color neutralColor = Color.valueOf("b0b8c4");
    private static final Color contestedColor = Color.valueOf("ff6b35");

    /** Ground layer: translucent territory circle + capture radius ring. */
    public void drawGround(){
        if(territoryZones == null || territoryZones.zones.isEmpty()) return;

        for(int i = 0; i < territoryZones.zones.size; i++){
            ZoneState z = territoryZones.zones.items[i];
            float wx = z.def.worldX();
            float wy = z.def.worldY();
            float wr = z.def.worldRadius();

            Color base = zoneColor(z);

            //subtle translucent interior fill
            Draw.color(base, z.contested ? 0.14f + Mathf.absin(Time.time, 5f, 0.08f) : 0.10f);
            Fill.circle(wx, wy, wr);

            //outer capture radius ring
            Lines.stroke(z.contested ? 2.6f : 2f);
            Draw.color(base, z.contested ? 0.9f : 0.75f);
            Lines.dashCircle(wx, wy, wr);

            //outpost build-protection outer ring (subtle)
            if(z.def.type == ZoneType.outpost && z.owner != Team.derelict){
                Lines.stroke(1.2f);
                Draw.color(z.owner.color, 0.32f);
                Lines.dashCircle(wx, wy, z.def.outpostBuildRadius());
            }

            //inner strategic beacon pad
            Draw.color(base, 0.25f);
            Fill.poly(wx, wy, 4, tilesize * 1.8f);
            Lines.stroke(1.8f);
            Draw.color(base, 0.9f);
            Lines.poly(wx, wy, 4, tilesize * 1.8f);

            //capture progress arc around beacon
            if(z.progress > 0.005f && (z.progress < 0.995f || z.contested)){
                Color capColor = z.capturingTeam != Team.derelict ? z.capturingTeam.color : base;
                Lines.stroke(3f);
                Draw.color(capColor, 0.95f);
                Lines.arc(wx, wy, tilesize * 2.4f, z.progress, 90f);
            }
        }

        Draw.reset();
    }

    /** Overlay UI layer: beacon icon badge, name label, and horizontal capture progress bar. */
    public void drawOverlay(){
        if(territoryZones == null || territoryZones.zones.isEmpty()) return;

        Font font = Fonts.outline;
        boolean ints = font.usesIntegerPositions();
        font.setUseIntegerPositions(false);
        float baseScale = font.getScaleX();

        for(int i = 0; i < territoryZones.zones.size; i++){
            ZoneState z = territoryZones.zones.items[i];
            float wx = z.def.worldX();
            float wy = z.def.worldY();
            Color base = zoneColor(z);

            //center type badge ($, R, O, D)
            font.getData().setScale(0.32f);
            font.setColor(base);
            font.draw(z.def.type.shortCode(), wx, wy + 3.5f, Align.center);

            //zone name + type subtitle above beacon
            font.getData().setScale(0.22f);
            font.setColor(Color.white);
            String label = z.contested ? "[scarlet]" + z.def.name + " (!)" : z.def.name;
            font.draw(label, wx, wy + tilesize * 3.6f, Align.center);

            //horizontal progress bar when actively capturing / de-capturing / contested
            if((z.progress > 0.005f && z.progress < 0.995f) || z.contested){
                float bw = tilesize * 5.5f;
                float bh = 4.5f;
                float bx = wx - bw / 2f;
                float by = wy - tilesize * 3.4f;

                Draw.color(Color.black, 0.7f);
                Fill.rect(wx, by, bw + 2f, bh + 2f);

                Color fill = z.contested
                    ? Tmp.c1.set(contestedColor).lerp(Color.scarlet, Mathf.absin(Time.time, 4f, 1f))
                    : (z.capturingTeam != Team.derelict ? z.capturingTeam.color : base);
                Draw.color(fill, 0.95f);
                float fw = bw * Mathf.clamp(z.progress);
                Fill.rect(bx + fw / 2f, by, fw, bh);
            }
        }

        font.getData().setScale(baseScale);
        font.setUseIntegerPositions(ints);
        Draw.reset();
    }

    private Color zoneColor(ZoneState z){
        if(z.contested){
            return Tmp.c2.set(contestedColor).lerp(Color.scarlet, Mathf.absin(Time.time, 4f, 1f));
        }
        return z.owner == Team.derelict ? neutralColor : z.owner.color;
    }
}
