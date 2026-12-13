package mindustry.ui.dialogs;

import arc.*;
import arc.scene.ui.*;
import arc.scene.ui.TextField.*;
import arc.util.*;
import mindustry.gen.*;
import mindustry.maps.*;

import static mindustry.Vars.*;

/** Map picker for skirmish matches, plus one-click connect to the configured dedicated VPS server. */
public class SkirmishGameDialog extends MapListDialog{
    private final SkirmishSetupDialog setup = new SkirmishSetupDialog();

    public SkirmishGameDialog(){
        super("@skirmish", false);
    }

    @Override
    void buildButtons(){
        buttons.button("@skirmish.vps.connect", Icon.host, this::connectToVps).size(240f, 64f);
    }

    private void connectToVps(){
        String host = Core.settings.getString("vpsserverhost", "").trim();
        int port = Strings.parseInt(Core.settings.getString("vpsserverport", "6567"), 6567);

        if(host.isEmpty()){
            showVpsQuickConfig();
            return;
        }

        hide();
        ui.join.connect(host, port);
    }

    private void showVpsQuickConfig(){
        BaseDialog d = new BaseDialog("@skirmish.vps.title");
        d.cont.defaults().pad(6f).left();

        d.cont.add("@setting.vpsserverhost.name");
        TextField hostField = d.cont.field(Core.settings.getString("vpsserverhost", ""), s -> {}).width(260f).get();
        hostField.setMessageText("123.45.67.89");
        d.cont.row();

        d.cont.add("@setting.vpsserverport.name");
        TextField portField = d.cont.field(Core.settings.getString("vpsserverport", "6567"), TextFieldFilter.digitsOnly, s -> {}).width(120f).get();
        d.cont.row();

        d.addCloseButton();
        d.buttons.button("@skirmish.vps.connect", Icon.play, () -> {
            String host = hostField.getText().trim();
            if(host.isEmpty()){
                ui.showInfo("@skirmish.vps.emptyhost");
                return;
            }
            int port = Strings.parseInt(portField.getText().trim(), 6567);
            Core.settings.put("vpsserverhost", host);
            Core.settings.put("vpsserverport", String.valueOf(port));
            d.hide();
            hide();
            ui.join.connect(host, port);
        }).size(210f, 64f);
        d.show();
    }

    @Override
    void showMap(Map map){
        setup.show(map);
    }
}
