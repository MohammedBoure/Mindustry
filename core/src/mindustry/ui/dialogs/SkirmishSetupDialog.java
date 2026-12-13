package mindustry.ui.dialogs;

import arc.*;
import arc.scene.ui.*;
import arc.struct.*;
import arc.util.*;
import mindustry.game.*;
import mindustry.game.SkirmishSetup.*;
import mindustry.gen.*;
import mindustry.maps.*;
import mindustry.ui.*;

import static mindustry.Vars.*;

/** Match setup for skirmish: team slots (human / AI difficulty), alliances, fog of war, Brutal bonus. */
public class SkirmishSetupDialog extends BaseDialog{
    private Map map;
    private final Seq<Slot> slots = new Seq<>();
    private boolean fog = true;
    private boolean territoryVictory = true;
    private float brutalBonus = SkirmishDifficulty.defaultBonus;

    public SkirmishSetupDialog(){
        super("@skirmish.setup");

        addCloseButton();
        buttons.button("@skirmish.start", Icon.play, this::start).size(210f, 64f);
    }

    public void show(Map map){
        if(!Gamemode.skirmish.valid(map)){
            ui.showInfo("@skirmish.invalidmap");
            return;
        }

        this.map = map;
        slots.set(SkirmishSetup.defaultSlots(map));
        territoryVictory = map.applyRules(Gamemode.skirmish).territoryVictory;
        rebuild();
        show();
    }

    void rebuild(){
        cont.clear();
        title.setText(map.name());

        cont.add(new BorderImage(map.safeTexture(), 3f)).size(mobile ? 150f : 220f);
        cont.row();

        cont.table(Tex.button, t -> {
            t.defaults().pad(4f).left();
            t.add("@skirmish.team").color(arc.graphics.Color.lightGray);
            t.add("@skirmish.controller").color(arc.graphics.Color.lightGray);
            t.add("@skirmish.playstyle").color(arc.graphics.Color.lightGray);
            t.add("@skirmish.alliance").color(arc.graphics.Color.lightGray);
            t.row();

            for(Slot slot : slots){
                t.add(slot.team.coloredName()).width(110f);

                t.button("", Styles.flatt, slot::cycleController).update(b -> b.setText(
                    slot.human ? Core.bundle.get("skirmish.human") : slot.difficulty.localized()
                )).size(145f, 40f);

                t.button("", Styles.flatt, slot::cyclePlaystyle).update(b -> {
                    b.setDisabled(slot.human);
                    b.setText(slot.human ? "-" : slot.playstyle.localized());
                }).size(130f, 40f);

                t.button("", Styles.flatt, slot::cycleAlliance).update(b -> b.setText(
                    slot.alliance == 0 ? Core.bundle.get("skirmish.alliance.none") : Core.bundle.format("skirmish.alliance.n", slot.alliance)
                )).size(135f, 40f);

                t.row();
            }
        }).pad(8f);
        cont.row();

        cont.check("@rules.fog", fog, v -> fog = v).left().padTop(6f);
        cont.row();

        int zoneCount = map.applyRules(Gamemode.skirmish).territoryZones.size;
        if(zoneCount > 0){
            cont.check(Core.bundle.format("skirmish.territoryvictory", zoneCount), territoryVictory, v -> territoryVictory = v).left().padTop(4f);
            cont.row();
        }

        cont.table(t -> {
            t.add("@skirmish.brutalbonus").padRight(8f);
            Label value = new Label(bonusText());
            Slider slider = new Slider(1f, 2f, 0.05f, false);
            slider.setValue(brutalBonus);
            slider.moved(v -> {
                brutalBonus = v;
                value.setText(bonusText());
            });
            t.add(slider).width(200f);
            t.add(value).padLeft(8f);
        }).padTop(6f);
        cont.row();

        cont.add("@skirmish.nocheat").color(arc.graphics.Color.gray).padTop(4f);
    }

    private String bonusText(){
        return Strings.fixed(brutalBonus, 2) + "x";
    }

    void start(){
        String error = SkirmishSetup.validate(slots);
        if(error != null){
            ui.showInfo("@" + error);
            return;
        }

        Rules rules = map.applyRules(Gamemode.skirmish);
        rules.fog = fog;
        rules.territoryVictory = territoryVictory;
        SkirmishSetup.apply(rules, slots, brutalBonus);

        hide();
        ui.skirmish.hide();
        control.playMap(map, rules);
    }
}
