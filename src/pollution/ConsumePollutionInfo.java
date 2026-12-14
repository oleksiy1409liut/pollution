package pollution;

import arc.util.Strings;
import mindustry.world.Block;
import mindustry.world.consumers.Consume;
import mindustry.world.meta.*;

/**
 * Does nothing while the game runs. It only adds the "Pollution" line to a block's stats, because a block's
 * stats are built from its consumers. That makes the line show in every info page (database, research,
 * in-game info), including ones changed by other mods.
 */
public class ConsumePollutionInfo extends Consume{
    /** At the end of the General category, directly above Power, Liquids, Items and Input/Output. */
    public static final Stat stat = new Stat("pollution", StatCat.general){
        @Override
        public String localized(){
            return "Pollution";
        }
    };

    public static final Stat damageStat = new Stat("pollutionDamage", StatCat.general){
        @Override
        public String localized(){
            return "Pollution Damage";
        }
    };

    private final Block block;

    public ConsumePollutionInfo(Block block){
        this.block = block;
        update = false;
    }

    /** Left out of efficiency checks and updates entirely. */
    @Override
    public boolean ignore(){
        return true;
    }

    @Override
    public void display(Stats stats){
        PollutionBlocks.Settings s = PollutionBlocks.get(block);

        if(s.producesPollution && s.pollutionPerTick != 0f){
            final float perTick = s.pollutionPerTick;
            final boolean cleans = perTick < 0f;
            final String color = cleans ? "[green]" : "[scarlet]";
            final String sign = cleans ? "" : "+";

            stats.add(stat, new mindustry.world.meta.StatValue(){
                @Override
                public void display(arc.scene.ui.layout.Table table){
                    table.add(color + sign + fixed(perTick) + "[] per tick").left();
                    table.add().size(10f);
                    table.add("[lightgray](" + color + sign + fixed(perTick * 60f) + "[] per second" + (cleans ? ", cleans the air" : "") + ")").left();
                }
            });
        }

        if(s.takesPollutionDamage && s.pollutionDamage > 0f){
            final float damage = s.pollutionDamage, threshold = s.pollutionDamageThreshold;
            stats.add(damageStat, new mindustry.world.meta.StatValue(){ @Override public void display(arc.scene.ui.layout.Table table){ table.add("[scarlet]" + fixed(damage) + "[] per second above [accent]" + fixed(threshold) + "[] pollution").left(); } });
        }
    }

    /** Up to 3 decimals, without trailing zeros. */
    static String fixed(float value){
        String text = Strings.fixed(value, Math.abs(value) < 0.1f ? 3 : 2);
        if(text.contains(".")) text = text.replaceAll("0+$", "").replaceAll("\\.$", "");
        return text.equals("-0") ? "0" : text;
    }
}
