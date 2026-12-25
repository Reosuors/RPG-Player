package pl.padport.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class DialogueSettings {
    static final String MODEL_UPDATED="model_updated";
    static void modelUpdated(Context context){prefs(context).edit().putLong(MODEL_UPDATED,android.os.SystemClock.elapsedRealtime()).apply();}
    static boolean supports(GameSource game){return game!=null&&("MV".equals(game.engine)||"MZ".equals(game.engine));}
    static SharedPreferences prefs(Context c){return c.getApplicationContext().getSharedPreferences("dialogue",Context.MODE_PRIVATE);}
    static boolean enabled(Context c,String game){return game!=null&&prefs(c).getBoolean(game,false);}
    static void set(Context c,String game,boolean enabled){if(game!=null)prefs(c).edit().putBoolean(game,enabled).apply();}
    static void enableLibrary(Context context,java.util.List<org.json.JSONObject> games){
        SharedPreferences.Editor edit=prefs(context).edit();
        for(var game:games)edit.putBoolean(game.optString("id"),true);
        edit.apply();
    }
    static void show(Activity activity,String game,BooleanSupplier ready,Consumer<Boolean> setEnabled,Runnable selfTest){
        DialogueModelPack model=new DialogueModelPack(activity);
        boolean local=model.ready(), enabled=enabled(activity,game);
        String status=activity.getString(!local?R.string.dialogue_not_downloaded:
            game==null?R.string.dialogue_downloaded:!enabled?R.string.dialogue_off:ready.getAsBoolean()?R.string.dialogue_ready:R.string.dialogue_loading);
        AlertDialog.Builder sheet=new AlertDialog.Builder(activity).setTitle(R.string.dialogue_title)
            .setMessage(activity.getString(R.string.dialogue_description)+"\n\n"+status+"\n\n"+activity.getString(R.string.dialogue_credit))
            .setNegativeButton(R.string.close,null);
        if(!local)sheet.setPositiveButton(R.string.dialogue_download,(d,n)->DialogueWorkService.launch(activity,false,game));
        else if(game!=null) {
            sheet.setPositiveButton(enabled?R.string.dialogue_disable:R.string.dialogue_enable,(d,n)->{
                set(activity,game,!enabled);setEnabled.accept(!enabled);
            });
            if(enabled&&ready.getAsBoolean())sheet.setNeutralButton(R.string.dialogue_test,(d,n)->selfTest.run());
        }
        sheet.show();
    }
}
