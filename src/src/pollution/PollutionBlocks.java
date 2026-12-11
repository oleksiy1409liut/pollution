package pollution;

import arc.struct.ObjectMap;
import arc.struct.Seq;
import arc.util.Reflect;
import mindustry.world.consumers.Consume;
import arc.util.Log;
import arc.util.serialization.Jval;
import arc.files.Fi;
import mindustry.mod.Mods.LoadedMod;
import mindustry.world.Block;
import mindustry.world.blocks.power.PowerGenerator;
import mindustry.world.blocks.production.*;

import java.lang.reflect.Field;

import static mindustry.Vars.*;

/** Per-block pollution settings. */
public class PollutionBlocks{
    public static final float defaultPerTick = 0.01f;

    public static class Settings{
        /** Whether this block affects pollution at all. */
        public boolean producesPollution;
        /** Pollution added per tick by one block. Negative values remove pollution. */
        public float pollutionPerTick = defaultPerTick;
    }

    private static final ObjectMap<Block, Settings> settings = new ObjectMap<>();

    public static Settings get(Block block){
        Settings s = settings.get(block);
        if(s == null){
            s = new Settings();
            s.producesPollution = producesByDefault(block);
            settings.put(block, s);
        }
        return s;
    }

    /** For other Java mods: change a block's settings from code. */
    public static void set(Block block, boolean producesPollution, float pollutionPerTick){
        Settings s = get(block);
        s.producesPollution = producesPollution;
        s.pollutionPerTick = pollutionPerTick;
        //blocks that never update (walls etc.) must start updating so they can be ticked
        if(producesPollution && pollutionPerTick != 0f){
            block.update = true;
            addInfo(block);
        }
    }

    /** Hooks the "Pollution" stats line into a block (see ConsumePollutionInfo). Safe to call repeatedly. */
    @SuppressWarnings("unchecked")
    static void addInfo(Block block){
        try{
            //before init() the block's consumer builder is what becomes block.consumers
            Seq<Consume> builder = (Seq<Consume>)Reflect.get(Block.class, block, "consumeBuilder");
            ConsumePollutionInfo info = null;
            for(Consume c : builder){
                if(c instanceof ConsumePollutionInfo){
                    info = (ConsumePollutionInfo)c;
                    break;
                }
            }
            if(info == null){
                info = new ConsumePollutionInfo(block);
                builder.add(info);
            }

            //after init() the finished array is what the stats read
            for(Consume c : block.consumers){
                if(c == info) return;
            }
            Consume[] grown = new Consume[block.consumers.length + 1];
            System.arraycopy(block.consumers, 0, grown, 0, block.consumers.length);
            grown[grown.length - 1] = info;
            block.consumers = grown;
        }catch(Throwable t){
            Log.err("[pollution] Could not add the pollution stat to " + block.name, t);
        }
    }

    static boolean producesByDefault(Block b){
        return b instanceof Drill || b instanceof BeamDrill || b instanceof WallCrafter
            || b instanceof SolidPump || b instanceof GenericCrafter || b instanceof Separator
            || b instanceof PowerGenerator;
    }

    static void load(){
        //every block that pollutes by default gets the stats line
        for(Block block : content.blocks()){
            Settings s = get(block);
            if(s.producesPollution && s.pollutionPerTick != 0f) addInfo(block);
        }

        //1) public fields declared by block classes in Java mods
        for(Block block : content.blocks()){
            Boolean produces = null;
            Float rate = null;
            try{
                Field f = block.getClass().getField("producesPollution");
                produces = f.getBoolean(block);
            }catch(Exception ignored){}
            try{
                Field f = block.getClass().getField("pollutionPerTick");
                rate = f.getFloat(block);
            }catch(Exception ignored){}
            apply(block, produces, rate);
        }

        //2) keys written in the block files of JSON/HJSON mods
        for(LoadedMod mod : mods.orderedMods()){
            Fi dir = mod.root.child("content").child("blocks");
            if(!dir.exists()) continue;

            for(Fi file : dir.findAll(f -> f.extEquals("json") || f.extEquals("hjson"))){
                try{
                    Jval json = Jval.read(file.readString("UTF-8"));
                    if(!json.has("producesPollution") && !json.has("pollutionPerTick")) continue;

                    String name = file.nameWithoutExtension();
                    Block block = content.block(mod.name + "-" + name);
                    if(block == null) block = content.block(name); //file that edits a vanilla block
                    if(block == null) continue;

                    Boolean produces = json.has("producesPollution") ? Boolean.valueOf(text(json.get("producesPollution"))) : null;
                    Float rate = json.has("pollutionPerTick") ? Float.valueOf(text(json.get("pollutionPerTick"))) : null;
                    apply(block, produces, rate);
                }catch(Exception e){
                    Log.err("[pollution] Could not read settings from " + file, e);
                }
            }
        }
    }

    /** Plain text of a value, whether the file wrote it quoted or not. */
    private static String text(Jval value){
        if(value.isBoolean()) return String.valueOf(value.asBool());
        if(value.isNumber()) return String.valueOf(value.asFloat());
        return value.asString().trim();
    }

    private static void apply(Block block, Boolean produces, Float rate){
        if(produces == null && rate == null) return;
        Settings s = get(block);
        //giving only a rate turns the block on
        set(block, produces != null ? produces : true, rate != null ? rate : s.pollutionPerTick);
    }
}
