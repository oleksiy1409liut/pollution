package pollution;

import mindustry.gen.Building;
import mindustry.world.consumers.Consume;
import mindustry.world.meta.*;

/** Uses up pollution from the tiles under (and, with a range, around) a block. */
public class ConsumePollution extends Consume{
    /** Pollution used per tick at full speed. */
    public final float amount;
    /** Extra tiles around the block's footprint it can draw from. */
    public final int range;

    public ConsumePollution(float amount, int range){
        this.amount = amount;
        this.range = range;
    }

    @Override
    public void update(Building build){
        PollutionField.take(build, range, amount * build.edelta() * multiplier.get(build));
    }

    @Override
    public float efficiency(Building build){
        float need = amount * build.edelta() * build.efficiencyScale() * multiplier.get(build);
        if(need <= 0.00000001f) return 0f;
        return Math.min(PollutionField.sample(build, range) / need, 1f);
    }

    @Override
    public void display(Stats stats){
        final String text = (amount * 60f == (int)(amount * 60f) ? String.valueOf((int)(amount * 60f)) : String.valueOf(Math.round(amount * 6000f) / 100f)) + " pollution/second";
        stats.add(booster ? Stat.booster : Stat.input, new mindustry.world.meta.StatValue(){ @Override public void display(arc.scene.ui.layout.Table table){ table.add("[scarlet]" + text).left(); } });
    }
}
