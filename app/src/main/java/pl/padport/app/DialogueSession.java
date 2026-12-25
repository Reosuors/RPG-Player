package pl.padport.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.widget.Toast;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

final class DialogueSession {
    private static final int SAMPLE_ID=Integer.MAX_VALUE;
    private final Activity activity;
    private final String game;
    private final LocalDialogue runtime;
    private final Consumer<String> outputState;
    private volatile String latest="off";
    private final SharedPreferences.OnSharedPreferenceChangeListener preferences;
    DialogueSession(Activity a,String game,Consumer<String> sendState,BiConsumer<Integer,String> sendResult){
        this.activity=a;this.game=game;this.outputState=sendState;
        runtime=new LocalDialogue(a,game,new DialogueModelPack(a),s->{
            latest=s;sendState.accept(s);
            if("failed".equals(s)&&!activity.isFinishing())Toast.makeText(activity,R.string.dialogue_failed,Toast.LENGTH_LONG).show();
        },(id,value)->{
            if(id==SAMPLE_ID){
                if(!activity.isFinishing()&&!activity.isDestroyed())new AlertDialog.Builder(activity).setTitle(R.string.dialogue_test)
                    .setMessage(value.trim().isEmpty()?activity.getString(R.string.dialogue_failed):value).setPositiveButton(R.string.ok,null).show();
            }else sendResult.accept(id,value);
        });
        preferences=(prefs,key)->{if(game.equals(key)||DialogueSettings.MODEL_UPDATED.equals(key))activity.runOnUiThread(()->{
            if(!activity.isFinishing()&&!activity.isDestroyed())apply(DialogueSettings.enabled(activity,game));
        });};
        DialogueSettings.prefs(activity).registerOnSharedPreferenceChangeListener(preferences);
    }
    void open(){DialogueSettings.show(activity,game,runtime::ready,ignored->{},()->runtime.request(SAMPLE_ID,"We should leave before sunrise."));}
    void sync(){outputState.accept(latest);}
    void initial(){apply(DialogueSettings.enabled(activity,game));}
    void apply(boolean enabled){
        if(enabled)runtime.start();else{runtime.stop();latest="off";sync();}
    }
    void request(int id,String text){
        if(id<1||id>0x40000000||text==null||text.length()>360||text.trim().isEmpty())return;
        runtime.request(id,text);
    }
    void yieldModel(){runtime.yieldModel();}
    void stop(){DialogueSettings.prefs(activity).unregisterOnSharedPreferenceChangeListener(preferences);runtime.stop();latest="off";}
}
