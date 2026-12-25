package pl.padport.app;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.widget.Toast;
import java.util.Locale;
import org.json.JSONObject;

/** User-started foreground work. Reads game files locally and writes only translation caches. */
public final class DialogueWorkService extends Service {
    private static final String LIBRARY="translate.library", MODEL="translate.model", STOP="translate.stop";
    private static final String CHANNEL="dialogue_work", PREFS="dialogue_work_state";
    private static final int NOTIFICATION=2941;
    private static final long LIMIT=4*60*60*1000L;
    private static final DialogueWorkGate GATE=new DialogueWorkGate();
    record Status(String message,int progress,int total){}
    private static volatile Status status;
    private static volatile boolean running,library;
    private volatile boolean cancelled;
    private volatile boolean timedOut;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private Thread worker;
    private PowerManager.WakeLock power;
    private long lastNotification;

    static boolean running(){return running;}
    static boolean libraryRunning(){return library;}
    static void gameVisible(boolean visible){GATE.gameVisible(visible);}
    static Status status(Context c){
        Status live=status;if(live!=null)return live;
        var old=c.getSharedPreferences(PREFS,MODE_PRIVATE);
        return new Status(old.getBoolean("running",false)?c.getString(R.string.dialogue_work_interrupted):
            old.getString("message",c.getString(R.string.dialogue_work_idle)),0,0);
    }
    static void launch(Activity activity,boolean all,String game){
        if(running){DialogueWorkUi.showProgress(activity);return;}
        try{activity.startForegroundService(new Intent(activity,DialogueWorkService.class).setAction(all?LIBRARY:MODEL).putExtra("game",game));}
        catch(RuntimeException unavailable){Toast.makeText(activity,R.string.dialogue_work_unavailable,Toast.LENGTH_LONG).show();return;}
        DialogueWorkUi.showProgress(activity);
        if(android.os.Build.VERSION.SDK_INT>=33&&activity.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            var flags=activity.getSharedPreferences(PREFS,MODE_PRIVATE);
            if(!flags.getBoolean("asked_notification",false)){
                flags.edit().putBoolean("asked_notification",true).apply();
                activity.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},2942);
            }
        }
    }
    static void cancel(Activity activity){
        if(running)activity.startService(new Intent(activity,DialogueWorkService.class).setAction(STOP));
    }
    @Override protected void attachBaseContext(Context base){
        Configuration adjusted=new Configuration(base.getResources().getConfiguration());
        adjusted.setLocale(new Locale("ar"));super.attachBaseContext(base.createConfigurationContext(adjusted));
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        String action=intent==null?"":intent.getAction();
        if(STOP.equals(action)){
            cancelled=true;
            if(worker!=null)worker.interrupt();else stopSelf(id);
            return START_NOT_STICKY;
        }
        if(!LIBRARY.equals(action)&&!MODEL.equals(action)){stopSelf(id);return START_NOT_STICKY;}
        if(worker!=null)return START_NOT_STICKY;
        boolean all=LIBRARY.equals(action);String game=intent.getStringExtra("game");
        String initial=getString(R.string.dialogue_work_starting);
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL,getString(R.string.dialogue_title),NotificationManager.IMPORTANCE_LOW));
        try{startForeground(NOTIFICATION,notification(new Status(initial,0,0),true));}
        catch(RuntimeException denied){save(getString(R.string.dialogue_work_unavailable),false);stopSelf(id);return START_NOT_STICKY;}
        library=all;running=true;status=new Status(initial,0,0);save(initial,true);
        PowerManager pm=getSystemService(PowerManager.class);
        power=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"padport:dialogue-work");
        power.setReferenceCounted(false);power.acquire(LIMIT);
        worker=new Thread(()->run(all,game),"PadPort-library-dialogue");worker.start();
        return START_NOT_STICKY;
    }
    private void run(boolean all,String single){
        try{android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);}
        catch(SecurityException ignored){/* The job still yields its inference while the game is visible. */}
        long deadline=SystemClock.elapsedRealtime()+LIMIT;
        java.util.function.BooleanSupplier stop=()->cancelled||SystemClock.elapsedRealtime()>=deadline;
        String outcome=getString(R.string.dialogue_download_failed);
        try{
            DialogueLibraryPlan.Plan plan=all?DialogueLibraryPlan.from(Library.all(this)):null;
            if(all&&plan.games().isEmpty()){outcome=getString(R.string.dialogue_work_none);return;}
            DialogueModelPack model=new DialogueModelPack(this);
            if(!model.ready()){
                long[] last={0};
                GATE.download(model,stop,bytes->{
                    long now=SystemClock.elapsedRealtime();if(now-last[0]<600&&bytes!=DialogueModelPack.SIZE)return;
                    last[0]=now;int progress=(int)(100*bytes/DialogueModelPack.SIZE);
                    publish(getString(R.string.dialogue_download_percent,progress),progress,100);
                });
                DialogueSettings.modelUpdated(this);
            }
            if(!all){
                if(!stop.getAsBoolean()&&single!=null&&single.matches("[0-9a-f]{24}"))DialogueSettings.set(this,single,true);
                outcome=getString(R.string.dialogue_downloaded);return;
            }
            // One explicit library action enables the local translator only for titles in this snapshot.
            if(!stop.getAsBoolean())DialogueSettings.enableLibrary(this,plan.games());
            int prepared=0,limited=0;
            for(int i=0;i<plan.games().size()&&!stop.getAsBoolean();i++){
                JSONObject record=plan.games().get(i);int ordinal=i+1,total=plan.games().size();
                String id=record.optString("id");DialogueCache.Store cache=DialogueCache.get(this,id);cache.load();
                while(!stop.getAsBoolean()){
                    if(!DialogueSettings.enabled(this,id)){limited++;break;}
                    boolean paused=false;
                    while(GATE.pausePreparation()&&!stop.getAsBoolean()){
                        if(!paused){publish(getString(R.string.dialogue_work_paused,ordinal,total),i,total);paused=true;}
                        Thread.sleep(700);
                    }
                    if(stop.getAsBoolean())break;
                    publish(getString(R.string.dialogue_work_game,ordinal,total),i,total);
                    var yielded=new java.util.concurrent.atomic.AtomicBoolean();
                    DialogueWarmup.Result result=LocalDialogue.CPU.submit(()->{
                        long until=SystemClock.elapsedRealtime()+DialogueWarmup.LIMIT;
                        return DialogueWarmup.run(this,record,cache,2,()->{
                            if(GATE.pausePreparation())yielded.set(true);
                            return stop.getAsBoolean()||yielded.get()||SystemClock.elapsedRealtime()>=until;
                        },(done,count)->publish(getString(R.string.dialogue_work_game_detail,ordinal,total,done,count),done,count));
                    }).get();
                    if(result.checked()>0||result.complete())cache.complete();
                    if(result.complete()&&result.total()>0)prepared++;
                    if(cache.hasWords())cache.flushIfLoaded();
                    if(!result.complete()&&yielded.get()&&!stop.getAsBoolean())continue;
                    if(!result.complete()||result.total()==0)limited++;
                    break;
                }
            }
            outcome=getString(R.string.dialogue_work_finished,prepared,limited,plan.unsupported());
        }catch(DialogueModelPack.DownloadFailure err){outcome=getString(switch(err.problem){
            case STORAGE->R.string.dialogue_download_storage;
            case NETWORK->R.string.dialogue_download_network;
            case SERVER->R.string.dialogue_download_server;
            case INTEGRITY->R.string.dialogue_download_integrity;
        });}catch(InterruptedException err){Thread.currentThread().interrupt();}
        catch(Exception|LinkageError ignored){/* The status below does not claim completion. */}
        finally{
            String finalText=timedOut||SystemClock.elapsedRealtime()>=deadline?getString(R.string.dialogue_work_interrupted):
                cancelled?getString(R.string.dialogue_work_cancelled):outcome;
            ui.post(()->finishWork(finalText));
        }
    }
    private void save(String text,boolean active){
        getSharedPreferences(PREFS,MODE_PRIVATE).edit().putString("message",text).putBoolean("running",active).apply();
    }
    private void publish(String message,int progress,int total){
        if(cancelled)return;
        Status next=new Status(message,progress,total);status=next;
        long now=SystemClock.elapsedRealtime();
        if(now-lastNotification>=650||progress==total){lastNotification=now;postNotification(next,true);}
    }
    private void postNotification(Status snapshot,boolean active){
        try{getSystemService(NotificationManager.class).notify(NOTIFICATION,notification(snapshot,active));}
        catch(SecurityException ignored){/* In-app progress also works with notifications off. */}
    }
    private Notification notification(Status snapshot,boolean active){
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class).setAction("translate.status")
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b=new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_translate_notification)
            .setContentTitle(getString(R.string.dialogue_title)).setContentText(snapshot.message()).setStyle(new Notification.BigTextStyle().bigText(snapshot.message()))
            .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open).setOnlyAlertOnce(true).setOngoing(active).setAutoCancel(!active);
        if(active){
            PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,DialogueWorkService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE);
            b.setProgress(snapshot.total(),snapshot.progress(),snapshot.total()==0)
                .addAction(new Notification.Action.Builder(null,getString(R.string.dialogue_work_stop),stop).build());
        }
        return b.build();
    }
    private void finishWork(String text){
        status=new Status(text,0,0);save(text,false);
        running=false;library=false;
        releaseWakeLock();
        stopForeground(STOP_FOREGROUND_REMOVE);
        postNotification(status,false);
        stopSelf();
    }
    private void releaseWakeLock(){if(power!=null&&power.isHeld())power.release();}
    @Override public void onTimeout(int id,int type){
        timedOut=true;cancelled=true;if(worker!=null)worker.interrupt();
        stopForeground(STOP_FOREGROUND_REMOVE);stopSelf(id);
    }
    @Override public void onDestroy(){
        cancelled=true;releaseWakeLock();super.onDestroy();
    }
}
