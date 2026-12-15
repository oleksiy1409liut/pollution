package pollution;

import arc.Core;
import arc.math.Mathf;
import arc.struct.ObjectMap;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.Strings;
import mindustry.content.Blocks;
import mindustry.ctype.ContentType;
import mindustry.gen.Building;
import mindustry.graphics.Drawf;
import mindustry.graphics.Pal;
import mindustry.mod.Mods.LoadedMod;
import mindustry.ui.Bar;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.*;
import mindustry.world.blocks.heat.HeatBlock;
import mindustry.world.meta.*;
import arc.math.geom.Geometry;
import arc.math.geom.Point2;

import static mindustry.Vars.*;

/**
 * A PollutionCrafter that also grows new tiles around itself while it is running: environment walls, ores,
 * floors and 1x1 buildings. Everything a PollutionCrafter takes in (items, liquids, power, heat, pollution)
 * works as an input, and it can give out items and liquids (outputItems/outputLiquids), power
 * (powerProduction), heat (heatOutput) and pollution (pollutionPerTick, negative removes it).
 */
public class TileGrower extends PollutionCrafter{
    /** Names of the blocks to grow: floors, ores, static walls or 1x1 buildings. One is picked at random each time. */
    public String[] growBlocks = {};
    /**
     * Grow rules with a filter. Each entry is "what grows, on what it grows", for example "grass, stone" grows grass only
     * on stone. More tiles after the first comma are all allowed ("grass, stone, sand"). The tile it grows on can be
     * a floor, an ore or a static wall. Things in growBlocks have no filter and grow anywhere.
     */
    public String[] grows = {};
    /** How far from the block's center it can grow things, in tiles. */
    public float growRange = 8f;
    /** Ticks of running between growths. */
    public float growCooldown = 120f;
    /** How many things appear each time. */
    public int growAmount = 1;
    /** true: anywhere in range. false: only next to the same kind of tile (or the block itself), so it spreads outward. */
    public boolean growRandom = true;
    /** Whether floors and ores also grow on tiles that have a building on them. */
    public boolean growUnderBuildings = true;
    /** Power given out per tick while running (0 = none). */
    public float powerProduction = 0f;
    /** Heat given out to adjacent heat-using blocks while running (0 = none). */
    public float heatOutput = 0f;

    /** growBlocks after name lookup. */
    public Block[] growTargets = {};
    /** The tiles each filtered target may grow on (targets without an entry grow anywhere). */
    public ObjectMap<Block, Block[]> growFilters = new ObjectMap<>();
    private boolean resolved;

    static Stat stat(String name, String label){
        return new Stat(name, StatCat.function){
            @Override
            public String localized(){
                return label;
            }
        };
    }

    public static final Stat growRangeStat = stat("growRange", "Grow Range"),
        growCooldownStat = stat("growCooldown", "Grow Cooldown"),
        growAmountStat = stat("growAmount", "Grows Per Time"),
        growModeStat = stat("growMode", "Grow Mode"),
        growsStat = stat("growBlocks", "Grows"),
        heatOutputStat = stat("heatOutput", "Heat Output");

    public TileGrower(String name){
        super(name);
        rotate = false;
    }

    private Block find(String name){
        name = name.trim();
        Block found = content.block(name);
        if(found == null){
            for(LoadedMod mod : mods.orderedMods()){
                found = content.block(mod.name + "-" + name);
                if(found != null) break;
            }
        }
        return found;
    }

    /** Finds the blocks named in growBlocks and grows. A name can have the mod's prefix or leave it out. */
    private void resolveTargets(){
        if(resolved) return;
        resolved = true;

        Seq<Block> out = new Seq<>();
        ObjectSet<Block> unfiltered = new ObjectSet<>();
        growFilters = new ObjectMap<>();

        for(String name : growBlocks){
            Block found = find(name);
            if(found == null){
                Log.warn("[pollution] @ cannot grow '@': no block with that name.", this.name, name);
            }else if(!found.isFloor() && found.size != 1){
                Log.warn("[pollution] @ cannot grow '@': only floors, ores, walls and 1x1 buildings can be grown.", this.name, name);
            }else{
                if(!out.contains(found)) out.add(found);
                unfiltered.add(found);
            }
        }

        for(String rule : grows){
            String[] parts = rule.split("[,|]");
            Block found = parts.length == 0 ? null : find(parts[0]);
            if(found == null){
                Log.warn("[pollution] @ cannot use grows rule '@': no block named '@'.", this.name, rule, parts.length == 0 ? "" : parts[0].trim());
                continue;
            }
            if(!found.isFloor() && found.size != 1){
                Log.warn("[pollution] @ cannot grow '@': only floors, ores, walls and 1x1 buildings can be grown.", this.name, parts[0].trim());
                continue;
            }

            Seq<Block> bases = new Seq<>();
            for(int i = 1; i < parts.length; i++){
                if(parts[i].trim().isEmpty()) continue;
                Block base = find(parts[i]);
                if(base == null) Log.warn("[pollution] @ rule '@': no block named '@' to grow on.", this.name, rule, parts[i].trim());
                else bases.add(base);
            }
            if(parts.length > 1 && bases.size == 0) continue;

            if(!out.contains(found)) out.add(found);
            if(unfiltered.contains(found) || bases.size == 0) continue; //already allowed everywhere
            Block[] old = growFilters.get(found);
            if(old != null) bases.addAll(old);
            growFilters.put(found, bases.toArray(Block.class));
        }
        growTargets = out.toArray(Block.class);
    }

    @Override
    public void init(){
        resolveTargets();
        if(powerProduction > 0f){
            hasPower = true;
            outputsPower = true;
            //a block that only gives power is a plain producer for the power graph
            if(consPower == null) consumesPower = false;
        }
        super.init();
    }

    @Override
    public void setStats(){
        super.setStats();
        resolveTargets();

        stats.add(growRangeStat, growRange, StatUnit.blocks);
        stats.add(growCooldownStat, growCooldown / 60f, StatUnit.seconds);
        if(growAmount != 1) stats.add(growAmountStat, growAmount, StatUnit.none);
        stats.add(growModeStat, new mindustry.world.meta.StatValue(){ @Override public void display(arc.scene.ui.layout.Table table){ table.add((growRandom ? "Random spots in range" : "Spreads outward from itself")
            + (growUnderBuildings ? ", also under buildings" : "")).left(); } });
        if(growTargets.length > 0){
            stats.add(growsStat, new mindustry.world.meta.StatValue(){
                @Override
                public void display(arc.scene.ui.layout.Table table){
                    for(Block b : growTargets){
                        table.image(b.uiIcon).size(24f).padRight(4f);
                        table.add(b.localizedName).padRight(growFilters.containsKey(b) ? 4f : 12f);
                        Block[] bases = growFilters.get(b);
                        if(bases != null){
                            table.add("[lightgray]on[]").padRight(4f);
                            for(int i = 0; i < bases.length; i++){
                                table.image(bases[i].uiIcon).size(24f).padRight(4f);
                                table.add(bases[i].localizedName).padRight(i == bases.length - 1 ? 12f : 4f);
                            }
                        }
                    }
                }
            });
        }
        if(powerProduction > 0f) stats.add(Stat.basePowerGeneration, powerProduction * 60f, StatUnit.powerSecond);
        if(heatOutput > 0f) stats.add(heatOutputStat, heatOutput, StatUnit.heatUnits);
    }

    @Override
    public void setBars(){
        super.setBars();

        //a block that both uses and gives power already has the normal power bar
        if(powerProduction > 0f && consPower == null){
            addBar("power", new arc.func.Func<TileGrowerBuild, Bar>(){
                @Override
                public Bar get(final TileGrowerBuild e){
                    return new Bar(
                        new arc.func.Prov<CharSequence>(){
                            @Override public CharSequence get(){
                                return Core.bundle.format("bar.poweroutput", Strings.fixed(e.getPowerProduction() * 60f * e.timeScale(), 1));
                            }
                        },
                        new arc.func.Prov<arc.graphics.Color>(){
                            @Override public arc.graphics.Color get(){ return Pal.powerBar; }
                        },
                        new arc.func.Floatp(){
                            @Override public float get(){ return Mathf.clamp(e.efficiency); }
                        });
                }
            });
        }
    }

    /** Shows the range while choosing where to place it. */
    @Override
    public void drawPlace(int x, int y, int rotation, boolean valid){
        super.drawPlace(x, y, rotation, valid);
        Drawf.dashCircle(x * tilesize + offset, y * tilesize + offset, growRange * tilesize, Pal.accent);
    }

    static boolean isWallTile(Tile t){
        return t.block() != Blocks.air && t.block().isStatic();
    }

    public class TileGrowerBuild extends PollutionCrafterBuild implements HeatBlock{
        public float growTimer;

        @Override
        public void updateTile(){
            super.updateTile();
            if(net.client() || growTargets.length == 0 || !enabled || efficiency <= 0f) return;

            growTimer += edelta();
            if(growTimer >= growCooldown){
                int made = 0;
                for(int i = 0; i < growAmount; i++){
                    if(growOne()) made++;
                    else break;
                }
                //with nowhere to grow, look again soon instead of every tick
                growTimer = made > 0 ? growTimer % growCooldown : Math.max(0f, growCooldown - 30f);
            }
        }

        @Override
        public void drawSelect(){
            super.drawSelect();
            Drawf.dashCircle(x, y, growRange * tilesize, team.color);
        }

        @Override
        public float getPowerProduction(){
            if(powerProduction <= 0f || !enabled || efficiency <= 0f) return 0f;
            return powerProduction * efficiency * efficiencyScale();
        }

        @Override
        public float heat(){
            return heatOutput * warmup;
        }

        @Override
        public float heatFrac(){
            return warmup;
        }

        private boolean growOne(){
            int n = growTargets.length, offset = Mathf.random(n - 1);
            Seq<Tile> candidates = new Seq<>();

            for(int a = 0; a < n; a++){
                Block target = growTargets[(offset + a) % n];
                candidates.clear();
                collect(target, candidates);
                if(candidates.size > 0){
                    place(target, candidates.random());
                    return true;
                }
            }
            return false;
        }

        private void collect(Block target, Seq<Tile> out){
            int r = (int)Math.ceil(growRange), cx = tileX(), cy = tileY();
            float maxDst = growRange * tilesize;

            for(int dx = -r; dx <= r; dx++){
                for(int dy = -r; dy <= r; dy++){
                    Tile t = world.tile(cx + dx, cy + dy);
                    if(t == null || Mathf.dst(t.worldx(), t.worldy(), x, y) > maxDst) continue;
                    if(!canGrow(target, t)) continue;
                    if(!growRandom && !nextToSame(target, t)) continue;
                    out.add(t);
                }
            }
        }

        private boolean canGrow(Block target, Tile t){
            Block[] bases = growFilters.get(target);
            if(bases != null){
                boolean ok = false;
                for(Block base : bases){
                    if(t.floor() == base || t.overlay() == base || t.block() == base){
                        ok = true;
                        break;
                    }
                }
                if(!ok) return false;
            }

            //floors and ores can sit under a building; walls and buildings need an empty tile
            if(t.build != null && !(target.isFloor() && growUnderBuildings)) return false;

            if(target instanceof OverlayFloor){
                return t.overlay() != target && !isWallTile(t) && !t.floor().isLiquid;
            }
            if(target.isFloor()){
                return t.floor() != target && !isWallTile(t);
            }
            if(target.isStatic() || target instanceof StaticWall){
                return t.block() == Blocks.air && Build.checkNoUnitOverlap(target, t.x, t.y);
            }
            return Build.validPlace(target, team, t.x, t.y, 0, false, false);
        }

        private boolean nextToSame(Block target, Tile t){
            for(Point2 p : Geometry.d4){
                Tile o = world.tile(t.x + p.x, t.y + p.y);
                if(o == null) continue;
                if(o.build == this) return true;

                if(target instanceof OverlayFloor){
                    if(o.overlay() == target) return true;
                }else if(target.isFloor()){
                    if(o.floor() == target) return true;
                }else if(o.block() == target){
                    return true;
                }
            }
            return false;
        }

        private void place(Block target, Tile t){
            if(target instanceof OverlayFloor){
                t.setOverlayNet(target);
            }else if(target.isFloor()){
                t.setFloorNet(target, t.overlay());
            }else if(target.isStatic() || target instanceof StaticWall){
                t.setNet(target, mindustry.game.Team.derelict, 0);
            }else{
                t.setNet(target, team, 0);
            }
        }
    }
}
