package pollution;

import arc.Core;
import arc.graphics.Color;
import arc.math.Mathf;
import mindustry.gen.Building;
import mindustry.graphics.Pal;
import mindustry.logic.LAccess;
import mindustry.ui.Bar;
import mindustry.world.blocks.heat.HeatConsumer;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.meta.*;

/**
 * A GenericCrafter that can also need heat and pollution. Items, liquids and power come from the normal
 * consumes list; the extra inputs are:
 * <ul>
 * <li>{@code heatRequirement} - heat from adjacent heaters (0 = no heat needed)</li>
 * <li>{@code consumePollution} - pollution used per tick (0 = none). In JSON it can also be written as
 *     {@code consumes: {pollution: 0.01}}.</li>
 * <li>{@code pollutionRange} - extra tiles around the block it can take pollution from</li>
 * </ul>
 * Every input must be met for the block to run at full speed.
 */
public class PollutionCrafter extends GenericCrafter{
    /** Heat needed for 100% efficiency. 0 disables heat. */
    public float heatRequirement = 0f;
    /** Excess heat above the requirement is scaled by this. */
    public float overheatScale = 1f;
    /** Maximum efficiency with extra heat. */
    public float maxEfficiency = 4f;
    /** Pollution consumed per tick at full speed. */
    public float consumePollution = 0f;
    /** Extra tiles around the footprint that pollution is taken from. */
    public int pollutionRange = 0;

    public PollutionCrafter(String name){
        super(name);
    }

    @Override
    public void init(){
        if(consumePollution > 0f){
            consume(new ConsumePollution(consumePollution, pollutionRange));
        }
        super.init();
    }

    @Override
    public void setBars(){
        super.setBars();

        if(heatRequirement > 0f){
            addBar("heat", new arc.func.Func<PollutionCrafterBuild, Bar>(){
                @Override
                public Bar get(final PollutionCrafterBuild e){
                    return new Bar(
                        new arc.func.Prov<CharSequence>(){
                            @Override public CharSequence get(){
                                return Core.bundle.format("bar.heatpercent", (int)(e.heat + 0.01f), (int)(e.efficiencyScale() * 100 + 0.01f));
                            }
                        },
                        new arc.func.Prov<Color>(){
                            @Override public Color get(){ return Pal.lightOrange; }
                        },
                        new arc.func.Floatp(){
                            @Override public float get(){ return e.heat / heatRequirement; }
                        });
                }
            });
        }

        if(consumePollution > 0f){
            addBar("pollution", new arc.func.Func<PollutionCrafterBuild, Bar>(){
                @Override
                public Bar get(final PollutionCrafterBuild e){
                    final ConsumePollution c = consumers.length == 0 ? null : findConsume();
                    return new Bar(
                        new arc.func.Prov<CharSequence>(){
                            @Override public CharSequence get(){
                                return "Pollution: " + arc.util.Strings.fixed(PollutionField.sample(e, pollutionRange), 1);
                            }
                        },
                        new arc.func.Prov<Color>(){
                            @Override public Color get(){ return Color.valueOf("ff5050"); }
                        },
                        new arc.func.Floatp(){
                            @Override public float get(){
                                return c == null ? 0f : Math.min(1f, PollutionField.sample(e, pollutionRange) / (consumePollution * 60f));
                            }
                        });
                }
            });
        }
    }

    private ConsumePollution findConsume(){
        for(mindustry.world.consumers.Consume c : consumers){
            if(c instanceof ConsumePollution) return (ConsumePollution)c;
        }
        return null;
    }

    @Override
    public void setStats(){
        super.setStats();

        if(heatRequirement > 0f){
            stats.add(Stat.input, heatRequirement, StatUnit.heatUnits);
            stats.add(Stat.maxEfficiency, (int)(maxEfficiency * 100f), StatUnit.percent);
        }
    }

    public class PollutionCrafterBuild extends GenericCrafterBuild implements HeatConsumer{
        public float[] sideHeat = new float[4];
        public float heat = 0f;

        @Override
        public void updateTile(){
            if(heatRequirement > 0f) heat = calculateHeat(sideHeat);
            super.updateTile();
        }

        @Override
        public mindustry.world.meta.BlockStatus status(){
            if(heatRequirement > 0f && heat <= 0f && enabled) return mindustry.world.meta.BlockStatus.noInput;
            return super.status();
        }

        @Override
        public boolean shouldConsume(){
            return (heatRequirement <= 0f || heat > 0f) && super.shouldConsume();
        }

        @Override
        public float heatRequirement(){
            return heatRequirement;
        }

        @Override
        public float[] sideHeat(){
            return sideHeat;
        }

        @Override
        public float warmupTarget(){
            return heatRequirement > 0f ? Mathf.clamp(heat / heatRequirement) : 1f;
        }

        @Override
        public float efficiencyScale(){
            if(heatRequirement <= 0f) return 1f;
            float over = Math.max(heat - heatRequirement, 0f);
            return Math.min(Mathf.clamp(heat / heatRequirement) + over / heatRequirement * overheatScale, maxEfficiency);
        }

        @Override
        public double sense(LAccess sensor){
            if(sensor == LAccess.heat) return heat;
            return super.sense(sensor);
        }
    }
}
