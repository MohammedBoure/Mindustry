package mindustry.editor;

import arc.*;
import arc.graphics.*;
import arc.math.*;
import arc.scene.ui.*;
import arc.scene.ui.TextField.*;
import arc.scene.ui.layout.*;
import arc.util.*;
import mindustry.game.TerritoryZones.*;
import mindustry.gen.*;
import mindustry.graphics.*;
import mindustry.ui.*;
import mindustry.ui.dialogs.*;

import static mindustry.Vars.*;

/** Map Editor dialog for placing, picking, and configuring capturable Territory Zones. */
public class MapZonesDialog extends BaseDialog{
    private static final String[] resourceItems = {"copper", "lead", "graphite", "silicon", "titanium", "thorium", "beryllium", "tungsten"};
    private static final String[] dropUnits = {"dagger", "mace", "nova", "flare", "horizon", "crawler", "stell", "elude"};

    private Table listTable = new Table();

    public MapZonesDialog(){
        super("@editor.zones");

        addCloseButton();
        buttons.button("@editor.zones.add", Icon.add, () -> {
            int num = state.rules.territoryZones.size + 1;
            ZoneDef def = new ZoneDef("Zone " + num, editor.width() / 2, editor.height() / 2, 12f, ZoneType.resource);
            state.rules.territoryZones.add(def);
            ui.editor.resetSaved();
            rebuild();
        }).size(210f, 64f);

        shown(this::rebuild);
    }

    void rebuild(){
        cont.clear();

        //Territory Dominance Victory settings for this map
        cont.table(Tex.button, top -> {
            top.defaults().pad(6f).left();
            top.check("@editor.zones.victory", state.rules.territoryVictory, v -> {
                state.rules.territoryVictory = v;
                ui.editor.resetSaved();
            });

            top.add("@editor.zones.holdtime").padLeft(16f);
            top.field(String.valueOf(Math.round(state.rules.territoryHoldTime)), TextFieldFilter.digitsOnly, s -> {
                int v = Strings.parseInt(s, 120);
                if(v >= 10){
                    state.rules.territoryHoldTime = v;
                    ui.editor.resetSaved();
                }
            }).width(90f);
        }).growX().padBottom(8f).row();

        listTable.clear();
        listTable.top().defaults().growX().pad(4f);

        var zones = state.rules.territoryZones;
        if(zones.isEmpty()){
            listTable.add("@editor.zones.empty").color(Color.lightGray).pad(20f);
        }else{
            for(int i = 0; i < zones.size; i++){
                ZoneDef z = zones.get(i);
                buildZoneRow(listTable, z);
            }
        }

        cont.pane(listTable).grow().maxWidth(860f);
    }

    private void buildZoneRow(Table parent, ZoneDef z){
        parent.table(Tex.button, t -> {
            t.defaults().pad(4f).left();

            //Row 1: Name, Type, Pick on Map, Delete
            t.add("@editor.zones.name").color(Color.lightGray);
            t.field(z.name, s -> {
                z.name = s;
                ui.editor.resetSaved();
            }).width(160f);

            t.button(z.type.localized(), Styles.flatt, () -> {
                z.type = ZoneType.all[(z.type.ordinal() + 1) % ZoneType.all.length];
                ui.editor.resetSaved();
                rebuild();
            }).size(150f, 40f);

            t.button("@editor.zones.pick", Icon.map, Styles.flatt, () -> {
                hide();
                ui.showInfoToast("@editor.zones.pickhint", 4f);
                ui.editor.getView().startZonePick(p -> {
                    z.x = p.x;
                    z.y = p.y;
                    ui.editor.resetSaved();
                    show();
                });
            }).size(160f, 40f);

            t.button(Icon.trash, Styles.emptyi, () -> {
                state.rules.territoryZones.remove(z);
                ui.editor.resetSaved();
                rebuild();
            }).size(40f).right();

            t.row();

            //Row 2: Coordinates, Radius, Capture Time, Type-specific bonus
            t.table(sub -> {
                sub.defaults().padRight(8f).left();

                sub.add("X:");
                sub.field(String.valueOf(z.x), TextFieldFilter.digitsOnly, s -> {
                    z.x = Mathf.clamp(Strings.parseInt(s, z.x), 0, Math.max(0, editor.width() - 1));
                    ui.editor.resetSaved();
                }).width(70f);

                sub.add("Y:");
                sub.field(String.valueOf(z.y), TextFieldFilter.digitsOnly, s -> {
                    z.y = Mathf.clamp(Strings.parseInt(s, z.y), 0, Math.max(0, editor.height() - 1));
                    ui.editor.resetSaved();
                }).width(70f);

                sub.add("@editor.zones.radius");
                sub.field(String.valueOf(Math.round(z.radius)), TextFieldFilter.digitsOnly, s -> {
                    int r = Strings.parseInt(s, 12);
                    if(r >= 3 && r <= 60){
                        z.radius = r;
                        ui.editor.resetSaved();
                    }
                }).width(65f);

                sub.add("@editor.zones.captime");
                sub.field(String.valueOf(Math.round(z.captureTime)), TextFieldFilter.digitsOnly, s -> {
                    int c = Strings.parseInt(s, 10);
                    if(c >= 1 && c <= 120){
                        z.captureTime = c;
                        ui.editor.resetSaved();
                    }
                }).width(65f);

                if(z.type == ZoneType.resource){
                    sub.button(z.item().localizedName, Styles.flatt, () -> {
                        int idx = Structs.indexOf(resourceItems, z.itemName);
                        z.itemName = resourceItems[(idx + 1) % resourceItems.length];
                        ui.editor.resetSaved();
                        rebuild();
                    }).size(120f, 36f);

                    sub.add("+");
                    sub.field(String.valueOf(z.incomeAmount), TextFieldFilter.digitsOnly, s -> {
                        int amt = Strings.parseInt(s, 25);
                        if(amt >= 1 && amt <= 1000){
                            z.incomeAmount = amt;
                            ui.editor.resetSaved();
                        }
                    }).width(65f);
                }else if(z.type == ZoneType.dropzone){
                    sub.button(z.unitType().localizedName, Styles.flatt, () -> {
                        int idx = Structs.indexOf(dropUnits, z.unitName);
                        z.unitName = dropUnits[(idx + 1) % dropUnits.length];
                        ui.editor.resetSaved();
                        rebuild();
                    }).size(130f, 36f);
                }else if(z.type == ZoneType.radar){
                    sub.add("@editor.zones.radarinfo").color(Pal.accent);
                }else if(z.type == ZoneType.outpost){
                    sub.add("@editor.zones.outpostinfo").color(Pal.accent);
                }
            }).colspan(5).growX();
        }).growX().padBottom(4f).row();
    }
}
