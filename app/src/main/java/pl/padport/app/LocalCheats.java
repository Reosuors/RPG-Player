package pl.padport.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;
import java.util.function.Consumer;

final class LocalCheats {
    static boolean allowed(String action){return "recover".equals(action)||"gold".equals(action);}
    static void open(Activity activity,String title,Consumer<String> apply){
        new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.cheats_title_game,title))
            .setItems(new String[]{activity.getString(R.string.cheats_recover),activity.getString(R.string.cheats_gold)},(d,n)->{
                if(n!=0&&n!=1)return;
                new AlertDialog.Builder(activity).setTitle(n==0?R.string.cheats_recover:R.string.cheats_gold)
                    .setMessage(R.string.cheats_warning).setNegativeButton(R.string.cancel,null)
                    .setPositiveButton(R.string.cheats_apply,(confirm,which)->apply.accept(n==0?"recover":"gold")).show();
            }).setNegativeButton(R.string.close,null).show();
    }
    static void result(Activity activity,String status){
        if(activity.isDestroyed()||activity.isFinishing())return;
        int message=switch(status){
            case "done" -> R.string.cheats_done;
            case "max" -> R.string.cheats_max;
            case "unchanged" -> R.string.cheats_unchanged;
            case "wait-event" -> R.string.cheats_wait_event;
            case "scene-changing" -> R.string.cheats_scene_changing;
            case "map-only" -> R.string.cheats_map_only;
            case "no-reply" -> R.string.cheats_no_reply;
            case "modes-reset" -> R.string.cheats_modes_reset;
            default -> R.string.cheats_unavailable;
        };
        Toast.makeText(activity,message,Toast.LENGTH_SHORT).show();
    }
}
