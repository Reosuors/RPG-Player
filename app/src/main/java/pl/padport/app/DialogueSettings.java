package pl.padport.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class DialogueSettings {
    private static final AtomicBoolean DOWNLOADING=new AtomicBoolean();
    static boolean supports(GameSource game){return game!=null&&("MV".equals(game.engine)||"MZ".equals(game.engine));}
    private static SharedPreferences prefs(Context c){return c.getApplicationContext().getSharedPreferences("dialogue",Context.MODE_PRIVATE);}
    static boolean enabled(Context c,String game){return game!=null&&prefs(c).getBoolean(game,false);}
    static void set(Context c,String game,boolean enabled){if(game!=null)prefs(c).edit().putBoolean(game,enabled).apply();}
    static void show(Activity activity,String game,BooleanSupplier ready,Consumer<Boolean> setEnabled,Runnable selfTest){
        DialogueModelPack model=new DialogueModelPack(activity);
        boolean local=model.ready(), enabled=enabled(activity,game);
        String status=activity.getString(!local?R.string.dialogue_not_downloaded:
            game==null?R.string.dialogue_downloaded:!enabled?R.string.dialogue_off:ready.getAsBoolean()?R.string.dialogue_ready:R.string.dialogue_loading);
        AlertDialog.Builder sheet=new AlertDialog.Builder(activity).setTitle(R.string.dialogue_title)
            .setMessage(activity.getString(R.string.dialogue_description)+"\n\n"+status+"\n\n"+activity.getString(R.string.dialogue_credit))
            .setNegativeButton(R.string.close,null);
        if(!local)sheet.setPositiveButton(R.string.dialogue_download,(d,n)->download(activity,model,()->{
            if(game!=null){set(activity,game,true);setEnabled.accept(true);}
            Toast.makeText(activity,R.string.dialogue_downloaded,Toast.LENGTH_SHORT).show();
        }));
        else if(game!=null) {
            sheet.setPositiveButton(enabled?R.string.dialogue_disable:R.string.dialogue_enable,(d,n)->{
                set(activity,game,!enabled);setEnabled.accept(!enabled);
            });
            if(enabled&&ready.getAsBoolean())sheet.setNeutralButton(R.string.dialogue_test,(d,n)->selfTest.run());
        }
        sheet.show();
    }
    private static void download(Activity activity,DialogueModelPack model,Runnable done){
        if(!DOWNLOADING.compareAndSet(false,true)){Toast.makeText(activity,R.string.dialogue_download_running,Toast.LENGTH_SHORT).show();return;}
        AtomicBoolean cancelled=new AtomicBoolean();
        LinearLayout view=Ui.column(activity);
        TextView status=Ui.text(activity,R.string.dialogue_download_running,14,Ui.TEXT);view.addView(status);
        ProgressBar bar=new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(100);view.addView(bar);
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle(R.string.dialogue_title).setView(Ui.dialogContent(activity,view))
            .setNegativeButton(R.string.cancel,(d,n)->cancelled.set(true)).setOnCancelListener(d->cancelled.set(true)).show();
        Thread t=new Thread(()->{
            int error=R.string.dialogue_download_failed; boolean success=false;long[] last={0};
            try {
                model.install(()->cancelled.get()||activity.isDestroyed(),bytes->{
                    long now=SystemClock.elapsedRealtime();if(now-last[0]<250&&bytes!=DialogueModelPack.SIZE)return;
                    last[0]=now;int percent=(int)(bytes*100/DialogueModelPack.SIZE);
                    activity.runOnUiThread(()->{if(dialog.isShowing()){bar.setProgress(percent);status.setText(activity.getString(R.string.dialogue_download_percent,percent));}});
                });
                success=true;
            }catch(DialogueModelPack.DownloadFailure ex){
                error=switch(ex.problem){
                    case STORAGE->R.string.dialogue_download_storage;
                    case NETWORK->R.string.dialogue_download_network;
                    case SERVER->R.string.dialogue_download_server;
                    case INTEGRITY->R.string.dialogue_download_integrity;
                };
            }catch(java.io.IOException ignored){}finally{DOWNLOADING.set(false);}
            boolean installed=success;int errorMessage=error;
            activity.runOnUiThread(()->{
                if(activity.isDestroyed()||activity.isFinishing())return;
                if(dialog.isShowing())dialog.dismiss();
                if(cancelled.get())return;
                if(installed)done.run();
                else new AlertDialog.Builder(activity).setTitle(R.string.dialogue_title).setMessage(errorMessage).setPositiveButton(R.string.ok,null).show();
            });
        },"PadPort-model-download");t.start();
    }
}
