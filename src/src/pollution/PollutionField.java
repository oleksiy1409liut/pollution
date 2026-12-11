package pollution;

import arc.Events;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.game.EventType.*;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.io.SaveFileReader.CustomChunk;
import mindustry.io.SaveVersion;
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
    /** If true, idle blocks (no power, full output, etc.) do nothing. */
    public static boolean onlyWhileWorking = true;

    private static final String packet = "pollution-sync";
    private static final int packetTiles = 4000, maxConversions = 200;

    public static int width, height;
    private static float[] values = {}, delta = {};
    private static float tickTimer, floorTimer, syncTimer;

    public static float get(int x, int y){
        if(x < 0 || y < 0 || x >= width || y >= height) return 0f;
        return values[x + y * width];
    }

    public static void add(int x, int y, float amount){
        if(x < 0 || y < 0 || x >= width || y >= height) return;
        int i = x + y * width;
        values[i] = Math.max(0f, values[i] + amount);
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

    private static void resize(int w, int h){
        width = w;
        height = h;
        values = new float[w * h];
        delta = new float[w * h];
    }

    private static void ensureSize(){
        if(width != world.width() || height != world.height()) resize(world.width(), world.height());
    }

    static void init(){
        Events.on(WorldLoadBeginEvent.class, e -> resize(0, 0));
        Events.on(ResetEvent.class, e -> resize(0, 0));
        Events.run(Trigger.update, PollutionField::update);

        SaveVersion.addCustomChunk("pollution", new CustomChunk(){
            @Override
            public void write(DataOutput out) throws IOException{
                out.writeInt(width);
                out.writeInt(height);
                for(float v : values) out.writeFloat(v);
            }

            @Override
            public void read(DataInput in) throws IOException{
                resize(in.readInt(), in.readInt());
                for(int i = 0; i < values.length; i++) values[i] = in.readFloat();
            }

            @Override
            public boolean shouldWrite(){
                return values.length > 0;
            }
        });

        if(!headless) netClient.addBinaryPacketHandler(packet, PollutionField::receive);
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
            float each = s.pollutionPerTick * b.delta() / (size * size);
            int start = -(size - 1) / 2;
            for(int dx = 0; dx < size; dx++){
                for(int dy = 0; dy < size; dy++){
                    add(b.tile.x + start + dx, b.tile.y + start + dy, each);
                }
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
        Arrays.fill(delta, 0f);
        boolean any = false;

        for(int i = 0; i < values.length; i++){
            float v = values[i];
            if(v <= spreadThreshold) continue;
            any = true;

            int x = i % width, y = i / width;
            //a quarter goes to each side; the share for an off-map side stays put
            float share = v * diffusionRate / 4f;
            if(x > 0){ delta[i - 1] += share; delta[i] -= share; }
            if(x < width - 1){ delta[i + 1] += share; delta[i] -= share; }
            if(y > 0){ delta[i - width] += share; delta[i] -= share; }
            if(y < height - 1){ delta[i + width] += share; delta[i] -= share; }
        }

        if(!any) return;
        for(int i = 0; i < values.length; i++) values[i] += delta[i];
    }

    static boolean canDie(Floor floor){
        if(floor.isLiquid) return false;
        return floor == Blocks.grass || floor == Blocks.moss || floor == Blocks.sporeMoss
            || floor.name.contains("grass") || floor.name.contains("spore");
    }

    private static void killFloors(){
        int converted = 0;
        for(int i = 0; i < values.length && converted < maxConversions; i++){
            if(values[i] <= stoneThreshold) continue;
            Tile tile = world.tile(i % width, i / width);
            if(tile != null && canDie(tile.floor())){
                //keeps ores and other overlays
                tile.setFloorNet(Blocks.stone, tile.overlay());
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
            ensureSize();
            for(int i = offset; i < offset + count; i++){
                values[i] = (in.readShort() & 0xffff) / 10f;
            }
        }catch(IOException e){
            arc.util.Log.err("[pollution] Bad sync packet", e);
        }
    }
}
