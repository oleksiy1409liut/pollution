package pollution;

import arc.Events;
import arc.struct.ObjectMap;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.game.EventType.*;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.world.blocks.environment.OverlayFloor;
import mindustry.io.SaveFileReader.CustomChunk;
import mindustry.io.SaveVersion;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.power.PowerGenerator.GeneratorBuild;
import mindustry.world.blocks.production.BeamDrill.BeamDrillBuild;
import mindustry.world.blocks.production.Drill.DrillBuild;

import java.io.*;
import java.util.Arrays;
import java.util.zip.*;

import static mindustry.Vars.*;

/** The pollution value of every tile, plus all the rules that change it. */
public class PollutionField{
    /** A tile spreads only while above this. */
    public static final float spreadThreshold = 1f;
    /** Grass and spore floors turn to stone above this. */
    public static final float stoneThreshold = 10f;
    /** Fraction of a tile's pollution that leaves it each tick (0.02 = 2%). */
    public static float diffusionRate = 0.02f;
    /** Multiplies what every block makes (or, if negative, removes) per tick. */
    public static float multiplier = 1f;
    /** If true, idle blocks (no power, full output, etc.) do nothing. */
    public static boolean onlyWhileWorking = true;

    /** Shallow water (and sand/darksand water) turns tainted at this much pollution. */
    public static float taintedWaterThreshold = 25f;
    /** Deep water turns tainted at this much pollution. */
    public static float taintedDeepWaterThreshold = 45f;
    /** Floors that taint and what they become. Java mods can add their own entries. */
    public static final ObjectMap<Floor, Floor> taintedShallow = new ObjectMap<>(), taintedDeep = new ObjectMap<>();

    private static final String packet = "pollution-sync";
    private static long lastError;
    private static final int packetTiles = 4000, maxConversions = 200;

    public static int width, height;
    private static float[] values = {}, delta = {}, absorb = {};
    /** False when no tile holds any pollution, so nothing needs simulating. */
    private static boolean active;
    private static float tickTimer, floorTimer, syncTimer, damageTimer;

    public static float get(int x, int y){
        if(x < 0 || y < 0 || x >= width || y >= height) return 0f;
        return values[x + y * width];
    }

    public static void add(int x, int y, float amount){
        if(x < 0 || y < 0 || x >= width || y >= height) return;
        int i = x + y * width;
        values[i] = Math.max(0f, values[i] + amount);
        if(amount > 0f) active = true;
    }

    /** Total pollution on the tiles a building covers, plus {@code range} extra tiles around it. */
    public static float sample(Building b, int range){
        int size = b.block.size, start = -(size - 1) / 2 - range, span = size + range * 2;
        float total = 0f;
        for(int dx = 0; dx < span; dx++){
            for(int dy = 0; dy < span; dy++){
                total += get(b.tile.x + start + dx, b.tile.y + start + dy);
            }
        }
        return total;
    }

    /** Removes up to {@code amount} pollution from those tiles (evenly, in proportion to what each holds). Only the host does this. */
    public static void take(Building b, int range, float amount){
        if(amount <= 0f || net.client()) return;
        float total = sample(b, range);
        if(total <= 0f) return;
        float keep = 1f - Math.min(1f, amount / total);

        int size = b.block.size, start = -(size - 1) / 2 - range, span = size + range * 2;
        for(int dx = 0; dx < span; dx++){
            for(int dy = 0; dy < span; dy++){
                int x = b.tile.x + start + dx, y = b.tile.y + start + dy;
                float v = get(x, y);
                if(v > 0f) add(x, y, -v * (1f - keep));
            }
        }
    }

    private static synchronized void resize(int w, int h){
        width = w;
        height = h;
        values = new float[w * h];
        delta = new float[w * h];
        absorb = new float[w * h];
        active = false;
    }

    /** Recomputes how much each tile absorbs, from its floor or (for static walls) its wall. */
    public static void rebuildAbsorb(){
        if(world == null || world.isGenerating() || width != world.width() || height != world.height() || absorb.length != width * height) return;
        for(int i = 0; i < absorb.length; i++){
            absorb[i] = absorbAt(world.tile(i % width, i / width));
        }
    }

    private static float absorbAt(Tile tile){
        if(tile == null) return 0f;
        Block block = tile.block();
        return PollutionBlocks.absorbRate(block != Blocks.air && block.isStatic() ? block : tile.floor());
    }

    private static void updateAbsorb(Tile tile){
        if(tile == null || absorb.length != width * height || tile.x >= width || tile.y >= height) return;
        absorb[tile.x + tile.y * width] = absorbAt(tile);
    }

    private static void ensureSize(){
        if(width != world.width() || height != world.height()){
            resize(world.width(), world.height());
            rebuildAbsorb();
        }
    }

    static void init(){
        Events.on(WorldLoadBeginEvent.class, new arc.func.Cons<WorldLoadBeginEvent>(){ @Override public void get(WorldLoadBeginEvent e){ resize(0, 0); } });
        Events.on(ResetEvent.class, new arc.func.Cons<ResetEvent>(){ @Override public void get(ResetEvent e){ resize(0, 0); } });
        Events.run(Trigger.update, new Runnable(){
            @Override
            public void run(){
                try{
                    update();
                }catch(Throwable t){
                    //never let a problem in the simulation take the game down; report it at most every few seconds
                    if(System.currentTimeMillis() - lastError > 5000L){
                        lastError = System.currentTimeMillis();
                        arc.util.Log.err("[pollution] Error while simulating pollution", t);
                    }
                }
            }
        });
        Events.on(TileChangeEvent.class, new arc.func.Cons<TileChangeEvent>(){ @Override public void get(TileChangeEvent e){ updateAbsorb(e.tile); } });
        Events.on(TileFloorChangeEvent.class, new arc.func.Cons<TileFloorChangeEvent>(){ @Override public void get(TileFloorChangeEvent e){ updateAbsorb(e.tile); } });
        Events.on(WorldLoadEvent.class, new arc.func.Cons<WorldLoadEvent>(){ @Override public void get(WorldLoadEvent e){ rebuildAbsorb(); } });

        taintedShallow.put(Blocks.water.asFloor(), Blocks.taintedWater.asFloor());
        taintedShallow.put(Blocks.sandWater.asFloor(), Blocks.darksandTaintedWater.asFloor());
        taintedShallow.put(Blocks.darksandWater.asFloor(), Blocks.darksandTaintedWater.asFloor());
        taintedDeep.put(Blocks.deepwater.asFloor(), Blocks.deepTaintedWater.asFloor());

        SaveVersion.addCustomChunk("pollution", new CustomChunk(){
            @Override
            public void write(DataOutput out) throws IOException{
                //saving can run on another thread, so work from one consistent snapshot of the field
                int w, h;
                float[] v;

                synchronized(PollutionField.class){
                    w = width;
                    h = height;
                    v = values.clone();
                }
                if(w <= 0 || h <= 0 || v.length != w * h){
                    out.writeInt(0);
                    out.writeInt(0);
                    return;
                }
                out.writeInt(w);
                out.writeInt(h);
                for(int i = 0; i < v.length; i++){
                    float f = v[i];
                    out.writeFloat(f != f || f < 0f || f > 1000000f ? 0f : f);
                }
            }

            @Override
            public void read(DataInput in) throws IOException{
                //a broken or mismatched chunk must never stop the rest of the save from loading
                try{
                    int w = in.readInt(), h = in.readInt();
                    if(w <= 0 || h <= 0 || (long)w * h > 16000000L){
                        resize(0, 0);
                        return;
                    }
                    float[] loaded = new float[w * h];
                    for(int i = 0; i < loaded.length; i++){
                        float f = in.readFloat();
                        loaded[i] = f != f || f < 0f || f > 1000000f ? 0f : f;
                    }
                    resize(w, h);
                    System.arraycopy(loaded, 0, values, 0, loaded.length);
                }catch(Throwable t){
                    arc.util.Log.err("[pollution] Could not read the saved pollution, starting without it.", t);
                    resize(0, 0);
                }
            }

            @Override
            public boolean shouldWrite(){
                return values.length > 0;
            }
        });

        if(!headless) netClient.addBinaryPacketHandler(packet, new arc.func.Cons<byte[]>(){ @Override public void get(byte[] data){ receive(data); } });
    }

    private static void update(){
        if(!state.isGame() || state.isEditor() || state.isPaused()) return;
        ensureSize();
        //in multiplayer only the server simulates; clients receive its values
        if(net.client()) return;

        produce();

        tickTimer += Time.delta;
        for(int steps = 0; tickTimer >= 1f && steps < 4; steps++){
            diffuse();
            tickTimer -= 1f;
        }
        if(tickTimer >= 1f) tickTimer = 0f;

        if((floorTimer += Time.delta) >= 30f){
            floorTimer = 0f;
            killFloors();
        }

        if((damageTimer += Time.delta) >= 60f){
            damageTimer -= 60f;
            damageBlocks();
            damageUnits();
        }

        if(net.server() && (syncTimer += Time.delta) >= 180f){
            syncTimer = 0f;
            send();
        }
    }

    private static void produce(){
        for(Building b : Groups.build){
            PollutionBlocks.Settings s = PollutionBlocks.get(b.block);
            if(!s.producesPollution || s.pollutionPerTick == 0f || !b.enabled) continue;
            if(onlyWhileWorking && !working(b)) continue;

            //the block's output is shared between the tiles it covers
            int size = b.block.size;
            float each = s.pollutionPerTick * multiplier * b.delta() / (size * size);
            int start = -(size - 1) / 2;
            for(int dx = 0; dx < size; dx++){
                for(int dy = 0; dy < size; dy++){
                    add(b.tile.x + start + dx, b.tile.y + start + dy, each);
                }
            }
        }
    }

    /** Once a second: blocks that take pollution damage lose health if their tiles are polluted enough. */
    private static void damageBlocks(){
        for(Building b : Groups.build){
            PollutionBlocks.Settings s = PollutionBlocks.get(b.block);
            if(!s.takesPollutionDamage || s.pollutionDamage <= 0f) continue;

            float perTile = sample(b, 0) / (b.block.size * b.block.size);
            if(perTile > s.pollutionDamageThreshold){
                b.damagePierce(s.pollutionDamage, false);
            }
        }
    }

    /** Once a second: units that take pollution damage lose health on polluted tiles. */
    private static void damageUnits(){
        for(Unit u : Groups.unit){
            if(u.dead || !u.isAdded()) continue;
            PollutionBlocks.Settings s = PollutionBlocks.getUnit(u.type);
            if(!s.takesPollutionDamage || s.pollutionDamage <= 0f) continue;
            if(get(u.tileX(), u.tileY()) > s.pollutionDamageThreshold){
                u.damagePierce(s.pollutionDamage);
            }
        }
    }

    private static boolean working(Building b){
        if(b instanceof GeneratorBuild) return ((GeneratorBuild)b).productionEfficiency > 0f;
        if(b instanceof DrillBuild) return ((DrillBuild)b).lastDrillSpeed > 0f && b.shouldConsume();
        if(b instanceof BeamDrillBuild) return ((BeamDrillBuild)b).lastDrillSpeed > 0f && b.shouldConsume();
        return b.efficiency > 0f && b.shouldConsume();
    }

    private static void diffuse(){
        if(!active) return;
        Arrays.fill(delta, 0f);

        for(int i = 0; i < values.length; i++){
            float v = values[i];
            if(v <= spreadThreshold) continue;

            int x = i % width, y = i / width;
            //a quarter goes to each side; the share for an off-map side stays put
            float share = v * diffusionRate / 4f;
            if(x > 0){ delta[i - 1] += share; delta[i] -= share; }
            if(x < width - 1){ delta[i + 1] += share; delta[i] -= share; }
            if(y > 0){ delta[i - width] += share; delta[i] -= share; }
            if(y < height - 1){ delta[i + width] += share; delta[i] -= share; }
        }

        //spreading and absorption happen together; absorption is what slowly cleans the map
        boolean any = false;
        for(int i = 0; i < values.length; i++){
            float v = values[i] + delta[i] - absorb[i];
            if(v > 0.0001f){
                values[i] = v;
                any = true;
            }else{
                values[i] = 0f;
            }
        }
        active = any;
    }

    public static boolean canDie(Floor floor){
        if(floor.isLiquid) return false;
        return floor == Blocks.grass || floor == Blocks.moss || floor == Blocks.sporeMoss
            || floor.name.contains("grass") || floor.name.contains("spore");
    }

    /** The tainted-water floor a tile turns into at this pollution level, or null. */
    private static Floor taintedFor(Floor floor, float pollution){
        if(pollution >= taintedWaterThreshold){
            Floor tainted = taintedShallow.get(floor);
            if(tainted != null) return tainted;
        }
        if(pollution >= taintedDeepWaterThreshold){
            Floor tainted = taintedDeep.get(floor);
            if(tainted != null) return tainted;
        }
        return null;
    }

    /** Turns the tile into the target (floor, ore, wall or 1x1 building). Returns false if nothing changed. */
    private static boolean convert(Tile tile, Block target){
        if(target instanceof OverlayFloor){
            if(tile.overlay() == target) return false;
            tile.setOverlayNet(target);
        }else if(target.isFloor()){
            if(tile.floor() == target) return false;
            tile.setFloorNet(target, tile.overlay());
        }else{
            //walls and buildings only go on empty tiles, never over something that is already there
            if(tile.block() != Blocks.air) return false;
            tile.setNet(target, Team.derelict, 0);
        }
        return true;
    }

    private static void killFloors(){
        float lowest = Math.min(PollutionBlocks.minConvertThreshold, Math.min(taintedWaterThreshold, taintedDeepWaterThreshold));
        int converted = 0;
        for(int i = 0; i < values.length && converted < maxConversions; i++){
            if(values[i] < lowest) continue;
            Tile tile = world.tile(i % width, i / width);
            if(tile == null) continue;

            Floor floor = tile.floor();
            Block target = PollutionBlocks.convertTarget(floor);
            if(target != null && values[i] > PollutionBlocks.convertThreshold(floor) && convert(tile, target)){
                updateAbsorb(tile);
                converted++;
                continue;
            }

            Floor tainted = taintedFor(floor, values[i]);
            if(tainted != null){
                //keeps ores and other overlays
                tile.setFloorNet(tainted, tile.overlay());
                updateAbsorb(tile);
                converted++;
            }
        }
    }

    private static void send(){
        try{
            for(int offset = 0; offset < values.length; offset += packetTiles){
                int count = Math.min(packetTiles, values.length - offset);
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                DataOutputStream out = new DataOutputStream(new DeflaterOutputStream(bytes));
                out.writeInt(width);
                out.writeInt(height);
                out.writeInt(offset);
                out.writeInt(count);
                for(int i = offset; i < offset + count; i++){
                    out.writeShort(Math.min(65535, (int)(values[i] * 10f)));
                }
                out.close();
                Call.clientBinaryPacketReliable(packet, bytes.toByteArray());
            }
        }catch(IOException e){
            throw new RuntimeException(e);
        }
    }

    private static void receive(byte[] data){
        if(!net.client()) return;
        try(DataInputStream in = new DataInputStream(new InflaterInputStream(new ByteArrayInputStream(data)))){
            int w = in.readInt(), h = in.readInt(), offset = in.readInt(), count = in.readInt();
            if(w != world.width() || h != world.height()) return;
            if(offset < 0 || count < 0 || (long)offset + count > (long)w * h) return;
            ensureSize();
            if(values.length != w * h) return;
            for(int i = offset; i < offset + count; i++){
                values[i] = (in.readShort() & 0xffff) / 10f;
            }
        }catch(IOException e){
            arc.util.Log.err("[pollution] Bad sync packet", e);
        }
    }
}
