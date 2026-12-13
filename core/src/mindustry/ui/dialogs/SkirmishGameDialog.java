package mindustry.ui.dialogs;

import mindustry.maps.*;

/** Map picker for skirmish matches. */
public class SkirmishGameDialog extends MapListDialog{
    private final SkirmishSetupDialog setup = new SkirmishSetupDialog();

    public SkirmishGameDialog(){
        super("@skirmish", false);
    }

    @Override
    void showMap(Map map){
        setup.show(map);
    }
}
