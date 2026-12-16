package pollution;

import arc.Core;
import arc.Events;
import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.scene.ui.layout.Table;
import arc.util.Strings;
import arc.util.Time;
import mindustry.game.EventType.*;
import mindustry.graphics.Layer;
import mindustry.ui.Styles;
import mindustry.world.Tile;

import static mindustry.Vars.*;

/** Colored map of pollution: green, yellow, orange, red, purple. */
public class PollutionOverlay{
    private static final float[] stops = {0f, 1f, 5f, 10f, 25f, 50f};
    private static final Color[] colors = {
        Color.valueOf("2ecc40"), Color.valueOf("7ee030"), Color.valueOf("ffdc00"),
        Color.valueOf("ff851b"), Color.valueOf("ff3030"), Color.valueOf("9b30ff")
    };

    private static Pixmap pixmap;
    private static Texture texture;
    private static TextureRegion region;
    private static float timer = 100f;
    private static final Color tmp = new Color();

    static void init(){
        Events.on(WorldLoadEvent.class, new arc.func.Cons<WorldLoadEvent>(){ @Override public void get(WorldLoadEvent e){ timer = 100f; } });
        Events.run(Trigger.draw, new Runnable(){ @Override public void run(){ draw(); } });

        ui.settings.addCategory("Pollution", new arc.func.Cons<mindustry.ui.dialogs.SettingsMenuDialog.SettingsTable>(){ @Override public void get(mindustry.ui.dialogs.SettingsMenuDialog.SettingsTable t){
            //set when the page is built, because the bundle can be reloaded after mods start
            Core.bundle.getProperties().put("setting.pollution-overlay.name", "Pollution Overlay");
            Core.bundle.getProperties().put("setting.pollution-working.name", "Pollution Working");
            Core.bundle.getProperties().put("setting.pollution-diffusion.name", "Diffusion rate (host)");
            Core.bundle.getProperties().put("setting.pollution-multiplier.name", "Pollution multiplier (host)");
            t.checkPref("pollution-overlay", true);
            t.pref(new mindustry.ui.dialogs.SettingsMenuDialog.SettingsTable.Setting("pollution-restore"){
                @Override
                public void add(mindustry.ui.dialogs.SettingsMenuDialog.SettingsTable table){
                    table.button("Restore Backup Saves", mindustry.ui.Styles.defaultt, new Runnable(){
                        @Override public void run(){ PollutionBackup.showDialog(); }
                    }).margin(14f).width(260f).pad(6f);
                    table.row();
                }
            });
            t.checkPref("pollution-working", true, new arc.func.Boolc(){ @Override public void get(boolean v){ PollutionField.onlyWhileWorking = v; } });
            t.sliderPref("pollution-diffusion", 2, 0, 20, 1, new mindustry.ui.dialogs.SettingsMenuDialog.StringProcessor(){
                @Override
                public String get(int v){
                    PollutionField.diffusionRate = v / 100f;
                    return v + "% per tick";
                }
            });
            t.sliderPref("pollution-multiplier", 10, 0, 100, 1, new mindustry.ui.dialogs.SettingsMenuDialog.StringProcessor(){
                @Override
                public String get(int v){
                    PollutionField.multiplier = v / 10f;
                    return "x" + Strings.fixed(v / 10f, 1);
                }
            });
        } });
        PollutionField.onlyWhileWorking = Core.settings.getBool("pollution-working", true);
        PollutionField.diffusionRate = Core.settings.getInt("pollution-diffusion", 2) / 100f;
        PollutionField.multiplier = Core.settings.getInt("pollution-multiplier", 10) / 10f;

        //on-screen toggle with a readout of the tile under the cursor (or last tap)
        Table table = new Table();
        table.setFillParent(true);
        table.left();
        table.button("", Styles.cleart, new Runnable(){ @Override public void run(){ Core.settings.put("pollution-overlay", !shown()); } })
            .size(190f, 44f).update(new arc.func.Cons<arc.scene.ui.TextButton>(){
                @Override
                public void get(arc.scene.ui.TextButton b){
                    Tile tile = world.tileWorld(Core.input.mouseWorldX(), Core.input.mouseWorldY());
                    float value = tile == null ? 0f : PollutionField.get(tile.x, tile.y);
                    b.setText((shown() ? "[accent]" : "[gray]") + "Pollution: " + Strings.fixed(value, 2));
                }
            });
        table.visible(new arc.func.Boolp(){ @Override public boolean get(){ return state.isGame() && ui.hudfrag.shown; } });
        ui.hudGroup.addChild(table);
    }

    static boolean shown(){
        return Core.settings.getBool("pollution-overlay", true);
    }

    private static void draw(){
        int w = PollutionField.width, h = PollutionField.height;
        if(!shown() || state.isEditor() || w == 0 || h == 0) return;

        if(pixmap == null || pixmap.width != w || pixmap.height != h){
            if(pixmap != null){
                pixmap.dispose();
                texture.dispose();
            }
            pixmap = new Pixmap(w, h);
            texture = new Texture(pixmap);
            region = new TextureRegion(texture);
            timer = 100f;
        }

        if((timer += Time.delta) >= 15f){
            timer = 0f;
            for(int x = 0; x < w; x++){
                for(int y = 0; y < h; y++){
                    pixmap.set(x, h - 1 - y, color(PollutionField.get(x, y)));
                }
            }
            texture.draw(pixmap);
        }

        Draw.draw(Layer.flyingUnit + 1f, new Runnable(){
            @Override
            public void run(){
                Draw.color();
                Draw.rect(region, w * tilesize / 2f - tilesize / 2f, h * tilesize / 2f - tilesize / 2f, w * tilesize, h * tilesize);
            }
        });
    }

    private static int color(float v){
        if(v < 0.01f) return 0;
        int i = 1;
        while(i < stops.length - 1 && v > stops[i]) i++;
        float f = Math.min(1f, (v - stops[i - 1]) / (stops[i] - stops[i - 1]));
        tmp.set(colors[i - 1]).lerp(colors[i], f);
        tmp.a = 0.2f + 0.4f * Math.min(1f, v / PollutionField.stoneThreshold);
        return tmp.rgba();
    }
}
