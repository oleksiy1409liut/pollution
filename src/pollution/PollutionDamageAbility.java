package pollution;

import arc.scene.ui.layout.Table;
import mindustry.entities.abilities.Ability;
import mindustry.type.UnitType;

/**
 * Does nothing while the game runs. A unit's info page is rebuilt from scratch every time it is opened and
 * offers no hook for other mods, but it does list a unit's abilities, so this one carries the
 * "Pollution Damage" line (damage and threshold) onto the page.
 */
public class PollutionDamageAbility extends Ability{
    private final UnitType unit;

    public PollutionDamageAbility(UnitType unit){
        this.unit = unit;
    }

    @Override
    public void display(Table t){
        PollutionBlocks.Settings s = PollutionBlocks.getUnit(unit);
        t.add("[accent]Pollution Damage[]").left();
        t.row();
        t.add("[scarlet]" + ConsumePollutionInfo.fixed(s.pollutionDamage) + "[] per second above [accent]"
            + ConsumePollutionInfo.fixed(s.pollutionDamageThreshold) + "[] pollution").left().padTop(2f);
    }

    @Override
    public Ability copy(){
        return new PollutionDamageAbility(unit);
    }
}
