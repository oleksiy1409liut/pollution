package pollution;

import arc.struct.ObjectMap;
import arc.struct.Seq;
import arc.util.Reflect;
import mindustry.world.consumers.Consume;
import arc.util.Log;
import arc.util.serialization.Jval;
import arc.files.Fi;
import mindustry.mod.Mods.LoadedMod;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.type.UnitType;
import arc.struct.ObjectSet;
import mindustry.world.Block;
import mindustry.world.blocks.environment.*;
import mindustry.world.blocks.power.PowerGenerator;
import mindustry.world.blocks.power.SolarGenerator;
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
        /** Whether the block is damaged by pollution on its tiles. */
        public boolean takesPollutionDamage;
        /** Damage per second while the pollution on its tiles (average per tile) is above the threshold. */
        public float pollutionDamage = 1f;
        /** Pollution per tile above which the block takes damage. */
        public float pollutionDamageThreshold = 10f;
    }

    /** Pollution absorbed per tick by environment tiles (floors and walls) that absorb by default. */
    public static final float defaultAbsorbPerTick = 0.001f;
    /** Living ground (grass, moss, spore moss) cleans twice as well. */
    public static final float livingAbsorbPerTick = 0.002f;

    /** Explicit choice for an environment block; blocks without one use the built-in rules. */
    public static class Absorb{
        public boolean absorbsPollution;
        public float pollutionAbsorbPerTick = defaultAbsorbPerTick;
    }

    private static final ObjectMap<Block, Settings> settings = new ObjectMap<>();
    private static final ObjectMap<Block, Absorb> absorbSettings = new ObjectMap<>();
    /** Absorption per tick for every block, by block id. Rebuilt whenever a setting changes. */
    private static float[] absorbRates = {};

    /** Pollution a floor or static wall absorbs per tick (0 = none). */
    public static float absorbRate(Block block){
        return block.id < absorbRates.length ? absorbRates[block.id] : 0f;
    }

    /**
     * For Java mods: make an environment tile (floor or wall) absorb pollution.
     * Use a rate of 0 or false to stop a tile that absorbs by default.
     */
    public static void setAbsorb(Block block, boolean absorbsPollution, float pollutionAbsorbPerTick){
        Absorb a = new Absorb();
        a.absorbsPollution = absorbsPollution;
        a.pollutionAbsorbPerTick = pollutionAbsorbPerTick;
        absorbSettings.put(block, a);
        rebuildAbsorb();
        PollutionField.rebuildAbsorb();
    }

    private static boolean hasWord(Block b, String... words){
        for(String token : b.name.split("-")){
            for(String word : words){
                if(token.equals(word)) return true;
            }
        }
        return false;
    }

    /** All liquid floors, sand floors, ice and snow floors, and sand/ice/snow static walls. */
    static boolean absorbsByDefault(Block b){
        if(b instanceof OverlayFloor) return false;
        if(b instanceof StaticWall) return hasWord(b, "sand", "darksand", "dune", "ice", "snow");
        if(b instanceof Floor){
            return ((Floor)b).isLiquid || hasWord(b, "sand", "darksand", "ice", "snow");
        }
        return false;
    }

    static void rebuildAbsorb(){
        float[] rates = new float[content.blocks().size];
        for(Block b : content.blocks()){
            Absorb a = absorbSettings.get(b);
            if(a != null){
                rates[b.id] = a.absorbsPollution ? Math.max(0f, a.pollutionAbsorbPerTick) : 0f;
            }else if(b instanceof Floor && !(b instanceof OverlayFloor) && !((Floor)b).isLiquid && hasWord(b, "grass", "moss")){
                rates[b.id] = livingAbsorbPerTick;
            }else if(absorbsByDefault(b)){
                rates[b.id] = defaultAbsorbPerTick;
            }
        }
        absorbRates = rates;
    }


    // ---- what floors turn into when pollution kills them -------------------------------------------------

    /** What a floor becomes at high pollution. A null target means the floor never converts. */
    public static class Convert{
        public Block target;
        public float threshold = PollutionField.stoneThreshold;
    }

    private static final ObjectMap<Block, Convert> convertSettings = new ObjectMap<>();
    private static Block[] convertTargets = {};
    private static float[] convertThresholds = {};
    /** The lowest pollution at which any floor converts. */
    static float minConvertThreshold = PollutionField.stoneThreshold;

    /** The tile a floor turns into, or null if it stays. */
    public static Block convertTarget(Block floor){
        return floor.id < convertTargets.length ? convertTargets[floor.id] : null;
    }

    /** Pollution per tile above which the floor converts. */
    public static float convertThreshold(Block floor){
        return floor.id < convertThresholds.length ? convertThresholds[floor.id] : PollutionField.stoneThreshold;
    }

    /** Floors, ores, static walls and 1x1 buildings are allowed. */
    public static boolean validConvertTarget(Block t){
        if(t == null || t == Blocks.air) return false;
        if(t.isFloor()) return true;
        if(t instanceof StaticWall || t.isStatic()) return true;
        return t.size == 1;
    }

    /**
     * For Java mods: choose what a floor turns into when pollution above the threshold kills it.
     * The target can be another floor, an ore, a static wall or a 1x1 building. A null target stops the floor converting.
     */
    public static void setConvert(Floor floor, Block target, float threshold){
        Convert c = new Convert();
        c.target = target;
        c.threshold = threshold;
        convertSettings.put(floor, c);
        rebuildConvert();
    }

    static void rebuildConvert(){
        int n = content.blocks().size;
        Block[] targets = new Block[n];
        float[] thresholds = new float[n];
        float min = Float.MAX_VALUE;
        for(Block b : content.blocks()){
            if(!(b instanceof Floor) || b instanceof OverlayFloor) continue;
            Convert c = convertSettings.get(b);
            Block target = null;
            float threshold = PollutionField.stoneThreshold;
            if(c != null){
                target = c.target;
                threshold = c.threshold;
            }else if(PollutionField.canDie((Floor)b)){
                target = Blocks.stone;
            }
            if(target == null || target == b) continue;
            targets[b.id] = target;
            thresholds[b.id] = threshold;
            min = Math.min(min, threshold);
        }
        convertTargets = targets;
        convertThresholds = thresholds;
        minConvertThreshold = min == Float.MAX_VALUE ? PollutionField.stoneThreshold : min;
    }

    private static void applyConvert(Block block, String name, boolean hasTarget, Float threshold, LoadedMod mod){
        if(!(block instanceof Floor) || block instanceof OverlayFloor){
            Log.warn("[pollution] @ is not a floor, pollutionConvertTo is ignored.", block.name);
            return;
        }
        Convert current = convertSettings.get(block);
        Block target = current != null ? current.target : (PollutionField.canDie((Floor)block) ? Blocks.stone : null);
        if(hasTarget){
            name = name == null ? "" : name.trim();
            if(name.isEmpty() || name.equalsIgnoreCase("none") || name.equalsIgnoreCase("null")){
                target = null;
            }else{
                Block found = content.block(name);
                if(found == null && mod != null) found = content.block(mod.name + "-" + name);
                if(!validConvertTarget(found)){
                    Log.warn("[pollution] @: pollutionConvertTo '@' is not a floor, ore, wall or 1x1 building.", block.name, name);
                    return;
                }
                target = found;
            }
        }
        Convert c = new Convert();
        c.target = target;
        c.threshold = threshold != null ? threshold : (current != null ? current.threshold : PollutionField.stoneThreshold);
        convertSettings.put(block, c);
    }

    // ---- units taking damage from pollution --------------------------------------------------------------

    private static final ObjectMap<UnitType, Settings> unitSettings = new ObjectMap<>();

    public static Settings getUnit(UnitType unit){
        Settings s = unitSettings.get(unit);
        if(s == null){
            s = new Settings();
            s.producesPollution = false;
            if(unit == UnitTypes.crawler) s.takesPollutionDamage = true;
            unitSettings.put(unit, s);
        }
        return s;
    }

    /**
     * For Java mods: make a unit type take damage while standing on a tile with pollution above the threshold.
     * @param damagePerSecond damage each second
     * @param threshold pollution on the unit's tile above which it takes damage
     */
    public static void setUnitDamage(UnitType unit, boolean takesPollutionDamage, float damagePerSecond, float threshold){
        Settings s = getUnit(unit);
        s.takesPollutionDamage = takesPollutionDamage;
        s.pollutionDamage = damagePerSecond;
        s.pollutionDamageThreshold = threshold;
        addUnitInfo(unit);
    }

    /** Adds or removes the info-page entry (see PollutionDamageAbility) to match the unit's settings. */
    static void addUnitInfo(UnitType unit){
        boolean want = getUnit(unit).takesPollutionDamage && getUnit(unit).pollutionDamage > 0f;
        boolean has = false;
        for(int i = unit.abilities.size - 1; i >= 0; i--){
            if(unit.abilities.get(i) instanceof PollutionDamageAbility){
                if(want && !has) has = true;
                else unit.abilities.remove(i);
            }
        }
        if(want && !has) unit.abilities.add(new PollutionDamageAbility(unit));
    }

    private static void applyUnitDamage(UnitType unit, Boolean takes, Float damage, Float threshold){
        if(takes == null && damage == null && threshold == null) return;
        Settings s = getUnit(unit);
        setUnitDamage(unit, takes != null ? takes : true,
            damage != null ? damage : s.pollutionDamage,
            threshold != null ? threshold : s.pollutionDamageThreshold);
    }

    public static Settings get(Block block){
        Settings s = settings.get(block);
        if(s == null){
            s = new Settings();
            s.producesPollution = producesByDefault(block);
            if(block == Blocks.cultivator){
                //plants clean the air instead of dirtying it
                s.producesPollution = true;
                s.pollutionPerTick = -0.005f;
            }
            if(block == Blocks.waterExtractor || block == Blocks.cultivator){
                s.takesPollutionDamage = true;
            }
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

    /**
     * For Java mods: make a block take damage from pollution on its tiles.
     * @param damagePerSecond damage each second while it is above the threshold
     * @param threshold pollution per tile (average over the block's tiles) above which it takes damage
     */
    public static void setDamage(Block block, boolean takesPollutionDamage, float damagePerSecond, float threshold){
        Settings s = get(block);
        s.takesPollutionDamage = takesPollutionDamage;
        s.pollutionDamage = damagePerSecond;
        s.pollutionDamageThreshold = threshold;
        if(takesPollutionDamage && damagePerSecond > 0f){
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
        if(b == Blocks.waterExtractor || b instanceof SolarGenerator) return false;
        return b instanceof Drill || b instanceof BeamDrill || b instanceof WallCrafter
            || b instanceof SolidPump || b instanceof GenericCrafter || b instanceof Separator
            || b instanceof PowerGenerator;
    }

    static void load(){
        //every block that pollutes by default gets the stats line
        for(Block block : content.blocks()){
            Settings s = get(block);
            if(s.producesPollution && s.pollutionPerTick != 0f || s.takesPollutionDamage && s.pollutionDamage > 0f) addInfo(block);
        }

        for(UnitType unit : content.units()){
            Settings s = getUnit(unit);
            if(s.takesPollutionDamage && s.pollutionDamage > 0f) addUnitInfo(unit);
        }
        for(UnitType unit : content.units()){
            Boolean takes = null;
            Float damage = null, threshold = null;
            try{ takes = unit.getClass().getField("takesPollutionDamage").getBoolean(unit); }catch(Exception ignored){}
            try{ damage = unit.getClass().getField("pollutionDamage").getFloat(unit); }catch(Exception ignored){}
            try{ threshold = unit.getClass().getField("pollutionDamageThreshold").getFloat(unit); }catch(Exception ignored){}
            applyUnitDamage(unit, takes, damage, threshold);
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

            Boolean absorbs = null;
            Float absorbRate = null;
            try{
                absorbs = block.getClass().getField("absorbsPollution").getBoolean(block);
            }catch(Exception ignored){}
            try{
                absorbRate = block.getClass().getField("pollutionAbsorbPerTick").getFloat(block);
            }catch(Exception ignored){}
            applyAbsorb(block, absorbs, absorbRate);

            Boolean takes = null;
            Float damage = null, threshold = null;
            try{
                takes = block.getClass().getField("takesPollutionDamage").getBoolean(block);
            }catch(Exception ignored){}
            try{
                damage = block.getClass().getField("pollutionDamage").getFloat(block);
            }catch(Exception ignored){}
            try{
                threshold = block.getClass().getField("pollutionDamageThreshold").getFloat(block);
            }catch(Exception ignored){}
            applyDamage(block, takes, damage, threshold);

            if(block instanceof Floor){
                String to = null;
                boolean hasTo = false;
                Float cThreshold = null;
                try{
                    Field f = block.getClass().getField("pollutionConvertTo");
                    Object v = f.get(block);
                    hasTo = true;
                    to = v == null ? "" : v instanceof Block ? ((Block)v).name : String.valueOf(v);
                }catch(Exception ignored){}
                try{ cThreshold = block.getClass().getField("pollutionConvertThreshold").getFloat(block); }catch(Exception ignored){}
                if(hasTo || cThreshold != null) applyConvert(block, to, hasTo, cThreshold, null);
            }
        }

        //2) keys written in the block files of JSON/HJSON mods
        for(LoadedMod mod : mods.orderedMods()){
            Fi dir = mod.root.child("content").child("blocks");
            if(!dir.exists()) continue;

            for(Fi file : dir.findAll(new arc.func.Boolf<arc.files.Fi>(){
                @Override
                public boolean get(arc.files.Fi f){
                    return f.extEquals("json") || f.extEquals("hjson");
                }
            })){
                try{
                    Jval json = Jval.read(file.readString("UTF-8"));
                    //a block declared with one of this mod's types that the game turned into something else
                    if(json.has("type")){
                        String type = text(json.get("type"));
                        String blockName = file.nameWithoutExtension();
                        Block declared = content.block(mod.name + "-" + blockName);
                        if(declared != null && (type.equalsIgnoreCase("TileGrower") && !(declared instanceof TileGrower)
                            || type.equalsIgnoreCase("PollutionCrafter") && !(declared instanceof PollutionCrafter))){
                            Log.err("[pollution] @ is declared as type @ but the game made it a @. Is an older Pollution mod loaded instead of this one? Check for duplicate Pollution files in the mods folder.", declared.name, type, declared.getClass().getSimpleName());
                        }
                    }

                    boolean hasProduce = json.has("producesPollution") || json.has("pollutionPerTick");
                    boolean hasAbsorb = json.has("absorbsPollution") || json.has("pollutionAbsorbPerTick");
                    boolean hasDamage = json.has("takesPollutionDamage") || json.has("pollutionDamage") || json.has("pollutionDamageThreshold");
                    boolean hasConvert = json.has("pollutionConvertTo") || json.has("pollutionConvertThreshold");
                    if(!hasProduce && !hasAbsorb && !hasDamage && !hasConvert) continue;

                    String name = file.nameWithoutExtension();
                    Block block = content.block(mod.name + "-" + name);
                    if(block == null) block = content.block(name); //file that edits a vanilla block
                    if(block == null) continue;

                    Boolean produces = json.has("producesPollution") ? Boolean.valueOf(text(json.get("producesPollution"))) : null;
                    Float rate = json.has("pollutionPerTick") ? Float.valueOf(text(json.get("pollutionPerTick"))) : null;
                    if(hasProduce) apply(block, produces, rate);

                    if(hasAbsorb){
                        Boolean absorbs = json.has("absorbsPollution") ? Boolean.valueOf(text(json.get("absorbsPollution"))) : null;
                        Float absorbRate = json.has("pollutionAbsorbPerTick") ? Float.valueOf(text(json.get("pollutionAbsorbPerTick"))) : null;
                        applyAbsorb(block, absorbs, absorbRate);
                    }

                    if(hasConvert){
                        applyConvert(block, json.has("pollutionConvertTo") ? text(json.get("pollutionConvertTo")) : null,
                            json.has("pollutionConvertTo"),
                            json.has("pollutionConvertThreshold") ? Float.valueOf(text(json.get("pollutionConvertThreshold"))) : null, mod);
                    }

                    if(hasDamage){
                        Boolean takes = json.has("takesPollutionDamage") ? Boolean.valueOf(text(json.get("takesPollutionDamage"))) : null;
                        Float damage = json.has("pollutionDamage") ? Float.valueOf(text(json.get("pollutionDamage"))) : null;
                        Float threshold = json.has("pollutionDamageThreshold") ? Float.valueOf(text(json.get("pollutionDamageThreshold"))) : null;
                        applyDamage(block, takes, damage, threshold);
                    }
                }catch(Exception e){
                    Log.err("[pollution] Could not read settings from " + file, e);
                }
            }
        }

        //3) keys written in the unit files of JSON/HJSON mods
        for(LoadedMod mod : mods.orderedMods()){
            Fi dir = mod.root.child("content").child("units");
            if(!dir.exists()) continue;

            for(Fi file : dir.findAll(new arc.func.Boolf<arc.files.Fi>(){
                @Override
                public boolean get(arc.files.Fi f){
                    return f.extEquals("json") || f.extEquals("hjson");
                }
            })){
                try{
                    Jval json = Jval.read(file.readString("UTF-8"));
                    if(!json.has("takesPollutionDamage") && !json.has("pollutionDamage") && !json.has("pollutionDamageThreshold")) continue;
                    String name = file.nameWithoutExtension();
                    UnitType unit = content.unit(mod.name + "-" + name);
                    if(unit == null) unit = content.unit(name);
                    if(unit == null) continue;
                    applyUnitDamage(unit,
                        json.has("takesPollutionDamage") ? Boolean.valueOf(text(json.get("takesPollutionDamage"))) : null,
                        json.has("pollutionDamage") ? Float.valueOf(text(json.get("pollutionDamage"))) : null,
                        json.has("pollutionDamageThreshold") ? Float.valueOf(text(json.get("pollutionDamageThreshold"))) : null);
                }catch(Exception e){
                    Log.err("[pollution] Could not read settings from " + file, e);
                }
            }
        }

        rebuildAbsorb();
        rebuildConvert();
        PollutionField.rebuildAbsorb();
    }

    private static void applyDamage(Block block, Boolean takes, Float damage, Float threshold){
        if(takes == null && damage == null && threshold == null) return;
        Settings s = get(block);
        //giving only an amount or a threshold turns it on
        setDamage(block, takes != null ? takes : true,
            damage != null ? damage : s.pollutionDamage,
            threshold != null ? threshold : s.pollutionDamageThreshold);
    }

    private static void applyAbsorb(Block block, Boolean absorbs, Float rate){
        if(absorbs == null && rate == null) return;
        Absorb current = absorbSettings.get(block);
        //giving only a rate turns the tile on
        Absorb a = new Absorb();
        a.absorbsPollution = absorbs != null ? absorbs : true;
        a.pollutionAbsorbPerTick = rate != null ? rate : (current != null ? current.pollutionAbsorbPerTick : defaultAbsorbPerTick);
        absorbSettings.put(block, a);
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
