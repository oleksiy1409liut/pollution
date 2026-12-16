package pollution;

import arc.Events;
import arc.util.Log;
import arc.util.serialization.JsonValue;
import mindustry.game.EventType.*;
import mindustry.mod.ClassMap;
import mindustry.mod.Mod;

import static mindustry.Vars.*;

public class PollutionMod extends Mod{
    public PollutionMod(){
        //registered as early as possible so JSON mods can always use the type names
        registerTypes();
        //all content, including JSON mods, exists by now
        Events.on(ContentInitEvent.class, new arc.func.Cons<ContentInitEvent>(){ @Override public void get(ContentInitEvent e){ PollutionBlocks.load(); } });
        Events.on(ClientLoadEvent.class, new arc.func.Cons<ClientLoadEvent>(){ @Override public void get(ClientLoadEvent e){ PollutionOverlay.init();
        PollutionBackup.init(); } });
    }

    /** Lets JSON mods write  "type": "PollutionCrafter"  or  "type": "TileGrower". */
    private static void registerTypes(){
        ClassMap.classes.put("PollutionCrafter", PollutionCrafter.class);
        ClassMap.classes.put("TileGrower", TileGrower.class);
    }

    @Override
    public void loadContent(){
        registerTypes();
        Log.info("[pollution] Loaded version @: types PollutionCrafter and TileGrower are available to JSON mods.", mods.getMod(PollutionMod.class) != null ? mods.getMod(PollutionMod.class).meta.version : "?");
        //runs after every Java mod is loaded and just before JSON content is parsed. The vanilla parser
        //rejects unknown keys inside "consumes", so move consumes.pollution to the block's own field first.
        mods.addParseListener(new mindustry.mod.ContentParser.ParseListener(){ @Override public void parsed(Class<?> type, JsonValue json, Object result){
            if(json == null || !json.isObject() || !json.has("consumes")) return;
            JsonValue consumes = json.get("consumes");
            if(consumes == null || !consumes.isObject() || !consumes.has("pollution")) return;

            JsonValue entry = consumes.remove("pollution");
            if(entry == null) return;
            float amount = entry.isObject() ? entry.getFloat("amount", 0f) : entry.asFloat();
            int range = entry.isObject() ? entry.getInt("range", -1) : -1;

            json.remove("consumePollution");
            JsonValue value = new JsonValue(amount);
            value.name = "consumePollution";
            json.addChild(value);
            if(range >= 0){
                json.remove("pollutionRange");
                JsonValue r = new JsonValue(range);
                r.name = "pollutionRange";
                json.addChild(r);
            }
        } });
    }

    @Override
    public void init(){
        PollutionField.init();
    }
}
