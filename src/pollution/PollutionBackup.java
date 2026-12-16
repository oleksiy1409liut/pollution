package pollution;

import arc.Core;
import arc.Events;
import arc.files.Fi;
import arc.scene.ui.ScrollPane;
import arc.scene.ui.layout.Table;
import arc.util.Log;
import mindustry.game.EventType.SaveWriteEvent;
import mindustry.game.Saves.SaveSlot;
import mindustry.io.SaveIO;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;

import java.text.SimpleDateFormat;
import java.util.Date;

import static mindustry.Vars.*;

/**
 * Keeps a few older copies of each world save, so a save that stops loading never costs the whole world.
 * Copies live in the saves folder under "pollution-backups". Settings > Pollution > "Restore Backup Saves" puts one back.
 */
public class PollutionBackup{
    /** How many older copies to keep for each save. */
    private static final int generations = 5;
    /** A new copy is only made when the newest one is at least this old, so the copies reach further back. */
    private static final long spacing = 10L * 60L * 1000L;

    private static Fi dir(){
        return saveDirectory.child("pollution-backups");
    }

    static void init(){
        //SaveWriteEvent comes right before a save is written, when the game has just moved the previous save aside
        Events.on(SaveWriteEvent.class, new arc.func.Cons<SaveWriteEvent>(){
            @Override
            public void get(SaveWriteEvent e){
                backup();
            }
        });
    }

    private static void backup(){
        try{
            if(net.client() || control == null || control.saves == null) return;
            SaveSlot slot = control.saves.getCurrent();
            if(slot == null || slot.file == null) return;

            Fi previous = SaveIO.backupFileFor(slot.file);
            if(!previous.exists() || previous.length() < 100) return;

            Fi d = dir();
            d.mkdirs();
            String base = slot.file.nameWithoutExtension();
            Fi newest = d.child(base + ".1.bak");
            if(newest.exists() && System.currentTimeMillis() - newest.lastModified() < spacing) return;

            for(int i = generations - 1; i >= 1; i--){
                Fi from = d.child(base + "." + i + ".bak");
                if(from.exists()) d.child(base + "." + (i + 1) + ".bak").writeBytes(from.readBytes(), false);
            }
            newest.writeBytes(previous.readBytes(), false);
        }catch(Throwable t){
            Log.err("[pollution] Could not back up the save.", t);
        }
    }

    private static String describe(Fi f){
        return new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(f.lastModified())) + ", " + (f.length() / 1024) + " KB";
    }

    /** The "Restore Backup Saves" window. */
    static void showDialog(){
        final BaseDialog dialog = new BaseDialog("Restore Backup Saves");
        dialog.addCloseButton();

        Table list = new Table();
        Fi d = dir();
        Fi[] files = d.exists() ? d.list() : new Fi[0];
        java.util.Arrays.sort(files, new java.util.Comparator<Fi>(){
            @Override
            public int compare(Fi a, Fi b){
                return a.name().compareTo(b.name());
            }
        });

        int shown = 0;
        for(final Fi f : files){
            if(!f.extEquals("bak")) continue;
            //name looks like  <save>.<number>.bak
            String name = f.nameWithoutExtension();
            int dot = name.lastIndexOf('.');
            if(dot <= 0) continue;
            final String base = name.substring(0, dot);
            String gen = name.substring(dot + 1);
            shown++;

            list.add("[accent]" + base + "[]  [lightgray]copy " + gen + " (1 = newest)\n" + describe(f)).left().pad(6f).growX();
            list.button("Restore", Styles.defaultt, new Runnable(){
                @Override
                public void run(){
                    ui.showConfirm("Restore Backup", "Replace the save '" + base + "' with this older copy?\nThe save it replaces is kept as a backup too.", new Runnable(){
                        @Override
                        public void run(){
                            restore(f, base);
                            dialog.hide();
                        }
                    });
                }
            }).size(130f, 50f).pad(6f);
            list.row();
        }

        if(shown == 0){
            list.add("[lightgray]No backups yet. They are made automatically each time a world is saved.").pad(20f);
        }

        ScrollPane pane = new ScrollPane(list);
        dialog.cont.add(pane).grow().width(Math.min(Core.graphics.getWidth() / Core.settings.getInt("uiscale", 100) * 100f - 40f, 620f));
        dialog.show();
    }

    private static void restore(Fi backup, String base){
        try{
            Fi target = saveDirectory.child(base + "." + saveExtension);
            if(target.exists()){
                Fi d = dir();
                d.mkdirs();
                d.child(base + ".before-restore.bak").writeBytes(target.readBytes(), false);
            }
            target.writeBytes(backup.readBytes(), false);
            Fi vanillaBackup = SaveIO.backupFileFor(target);
            if(vanillaBackup.exists()) vanillaBackup.delete();
            control.saves.load();
            ui.showInfoFade("Restored '" + base + "'");
        }catch(Throwable t){
            Log.err("[pollution] Could not restore the backup.", t);
            ui.showErrorMessage("Could not restore the backup:\n" + t);
        }
    }
}
