package pl.padport.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import java.util.function.BiConsumer;
import android.os.SystemClock;
import android.os.Handler;
import android.os.Looper;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

/** Prepares supported on-disk game dialogue before starting either renderer. No network. */
final class DialogueWarmup {
    private static final int MAX_SOURCE=12*1024*1024;
    static final long LIMIT=180000;
    private static final ExecutorService LEGACY_INDEX=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"PadPort-timed-index");t.setDaemon(true);return t;});
    private static final AtomicBoolean LEGACY_BUSY=new AtomicBoolean();
    private static final int LEGACY_FILE_BYTES=384*1024;
    static boolean shouldRun(Activity a,JSONObject game){
        String engine=game.optString("engine"),id=game.optString("id");
        return (engine.equals("MV")||engine.equals("MZ"))&&id.matches("[0-9a-f]{24}")&&DialogueSettings.enabled(a,id)&&new DialogueModelPack(a).ready();
    }
    private static Object json(GameSource game,String path) throws IOException,JSONException {
        return json(game,path,MAX_SOURCE);
    }
    private static Object json(GameSource game,String path,int limit) throws IOException,JSONException {
        String text=new String(game.read(path,limit),StandardCharsets.UTF_8);
        if(text.startsWith("\uFEFF"))text=text.substring(1);
        return new JSONTokener(text).nextValue();
    }
    static void start(Activity a,JSONObject game,Runnable launch){
        DialogueCache.Store cache=DialogueCache.get(a,game.optString("id"));
        DialogueCache.IO.execute(()->{
            cache.load();
            a.runOnUiThread(()->{
                if(a.isDestroyed()||a.isFinishing())return;
                if(cache.prepared())launch.run();else prepare(a,game,cache,launch);
            });
        });
    }
    private static String mapPath(int id){return String.format(Locale.ROOT,"data/Map%03d.json",id);}
    static Map<String,String> timedSnapshot(android.content.Context context,GameSource source){
        DialogueCache.Store cache=DialogueCache.get(context,source.id);
        cache.load();
        Map<String,String> snapshot=cache.timed();
        // The renderer already opened and indexed the game; do not restore it again or wait here.
        if(cache.prepared()&&cache.hasWords()&&LEGACY_BUSY.compareAndSet(false,true)){
            if(cache.beginTimedIndex())LEGACY_INDEX.execute(()->indexSavedTimed(source,cache));
            else LEGACY_BUSY.set(false);
        }
        return snapshot;
    }
    // Do not redo warm-up for existing games. Scan a bounded local subset only to reuse stored output.
    private static void indexSavedTimed(GameSource source,DialogueCache.Store cache){
        long end=SystemClock.elapsedRealtime()+600;
        BooleanSupplier stop=()->SystemClock.elapsedRealtime()>=end;
        boolean indexed=false;
        try{
            Set<String> paths=new LinkedHashSet<>(), timed=new LinkedHashSet<>();
            Object firstData=null;String first="";boolean mv="MV".equals(source.engine);
            try{
                Object sys=json(source,"data/System.json",LEGACY_FILE_BYTES);
                int map=sys instanceof JSONObject?((JSONObject)sys).optInt("startMapId"):0;
                if(map>0&&map<10000&&!stop.getAsBoolean()){
                    first=mapPath(map);paths.add(first);firstData=json(source,first,LEGACY_FILE_BYTES);
                    for(int nearby:DialogueBatch.nearbyMaps(firstData,stop))paths.add(mapPath(nearby));
                }
            }catch(IOException|JSONException ignored){}
            paths.add("data/CommonEvents.json");
            for(String path:source.entries.keySet()){
                if(paths.size()>=9||stop.getAsBoolean())break;
                if(!path.startsWith(source.prefix))continue;
                String relative=path.substring(source.prefix.length());
                if(relative.matches("(?i)data/Map[0-9]{3,4}\\.json"))paths.add(relative);
            }
            for(String path:paths){
                if(stop.getAsBoolean()||timed.size()>=DialogueBatch.MAX_TIMED)break;
                try{DialogueBatch.collect(path,path.equals(first)&&firstData!=null?firstData:json(source,path,LEGACY_FILE_BYTES),mv,new LinkedHashSet<>(),null,timed,stop);}
                catch(IOException|JSONException ignored){}
            }
            for(String phrase:timed){String saved=cache.get(phrase);if(saved!=null)cache.timed(phrase,saved);}
            indexed=true;
        }catch(Exception ignored){/* A failed index must not delay the game or discard the cache. */}
        finally{cache.endTimedIndex(indexed);LEGACY_BUSY.set(false);}
    }
    private static void prepare(Activity a,JSONObject game,DialogueCache.Store cache,Runnable launch){
        AtomicBoolean skip=new AtomicBoolean();
        AtomicBoolean finished=new AtomicBoolean();
        LinearLayout box=Ui.column(a);
        TextView hint=Ui.text(a,R.string.dialogue_prepare_scan,14,Ui.TEXT);box.addView(hint);
        ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);bar.setIndeterminate(true);box.addView(bar);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(R.string.dialogue_prepare_title).setView(Ui.dialogContent(a,box))
            .setNegativeButton(R.string.dialogue_prepare_skip,(d,n)->{
                skip.set(true);cache.complete();
                if(finished.compareAndSet(false,true)&&!a.isFinishing()&&!a.isDestroyed())launch.run();
            }).setCancelable(false).show();
        long deadline=SystemClock.elapsedRealtime()+LIMIT;
        Handler handler=new Handler(Looper.getMainLooper());
        Runnable endWait=()->{
            skip.set(true);cache.complete();
            if(finished.compareAndSet(false,true)&&!a.isFinishing()&&!a.isDestroyed()){
                if(dialog.isShowing())dialog.dismiss();launch.run();
            }
        };
        handler.postDelayed(endWait,LIMIT);
        BooleanSupplier stop=()->skip.get()||a.isDestroyed()||a.isFinishing()||SystemClock.elapsedRealtime()>=deadline;
        LocalDialogue.CPU.execute(()->{
            Result result=run(a,game,cache,Runtime.getRuntime().availableProcessors(),stop,(index,maximum)->a.runOnUiThread(()->{
                if(!finished.get()&&dialog.isShowing()){
                    hint.setText(a.getString(R.string.dialogue_prepare_progress,index,maximum));
                    bar.setIndeterminate(false);bar.setMax(maximum);bar.setProgress(index);
                }
            }));
            cache.complete();
            a.runOnUiThread(()->{
                handler.removeCallbacks(endWait);
                if(!finished.compareAndSet(false,true)||a.isFinishing()||a.isDestroyed())return;
                if(dialog.isShowing())dialog.dismiss();
                if(result.ready()<result.total())Toast.makeText(a,a.getString(R.string.dialogue_prepare_partial,result.ready(),result.total()),Toast.LENGTH_SHORT).show();
                launch.run();
            });
        });
    }
    record Result(int ready,int total,int checked,boolean failed){
        boolean complete(){return !failed&&ready==total&&checked==total;}
    }
    static Result run(Context context,JSONObject game,DialogueCache.Store cache,int threads,BooleanSupplier stop,BiConsumer<Integer,Integer> progress){
        int total=0,done=0,prepared=0;
        try{
            if(stop.getAsBoolean())return new Result(0,0,0,true);
            GameSource source=GameSource.restore(context,game);
            Set<String> phrases=new LinkedHashSet<>(), display=new LinkedHashSet<>(), choices=new LinkedHashSet<>(), timed=new LinkedHashSet<>();
            boolean mv="MV".equals(source.engine);
            boolean scanLimited=false;
            String first="";
            try {Object sys=json(source,"data/System.json");DialogueBatch.display("data/System.json",sys,display);if(sys instanceof JSONObject){int map=((JSONObject)sys).optInt("startMapId");if(map>0&&map<10000)first=String.format(Locale.ROOT,"data/Map%03d.json",map);}}
            catch(IOException|JSONException ignored){scanLimited=true;}
            Set<String> paths=new LinkedHashSet<>();
            Object firstData=null;
            if(!first.isEmpty()){
                paths.add(first);
                // Formatted MV dialogue may fill the queue. Prepare the start map and its direct
                // exits before unrelated long maps and troop dialogue, without running events.
                if(mv&&!stop.getAsBoolean())try{
                    firstData=json(source,first);
                    for(int idNext:DialogueBatch.nearbyMaps(firstData,stop))paths.add(String.format(Locale.ROOT,"data/Map%03d.json",idNext));
                }catch(IOException|JSONException ignored){}
            }
            paths.add("data/CommonEvents.json");paths.add("data/Troops.json");
            List<String> maps=new ArrayList<>();
            for(String path:source.entries.keySet())if(path.startsWith(source.prefix)){
                String relative=path.substring(source.prefix.length());
                if(relative.matches("(?i)data/Map[0-9]{3,4}\\.json"))maps.add(relative);
            }
            maps.sort(String.CASE_INSENSITIVE_ORDER);paths.addAll(maps);
            int count=0;
            for(String path:paths){
                if(stop.getAsBoolean()||phrases.size()>=DialogueBatch.MAX_PHRASES||count++>=1200){scanLimited=true;break;}
                try{DialogueBatch.collect(path,path.equals(first)&&firstData!=null?firstData:json(source,path),mv,phrases,choices,timed,stop);}
                catch(IOException|JSONException ignored){if(source.entry(path)!=null)scanLimited=true;}
            }
            for(String data:new String[]{"Items","Skills","Weapons","Armors","States"}){
                if(stop.getAsBoolean())break;
                String path="data/"+data+".json";
                try{DialogueBatch.display(path,json(source,path),display);}catch(IOException|JSONException ignored){if(source.entry(path)!=null)scanLimited=true;}
            }
            Set<String> ordered=new LinkedHashSet<>();
            // Interleave early dialogue and stock labels so neither consumes the entire time budget.
            Iterator<String> text=phrases.iterator(), labels=display.iterator(), urgent=timed.iterator();
            while(ordered.size()<DialogueBatch.MAX_PHRASES&&(text.hasNext()||labels.hasNext()||urgent.hasNext())){
                if(urgent.hasNext())ordered.add(urgent.next());
                if(labels.hasNext()&&ordered.size()<DialogueBatch.MAX_PHRASES)ordered.add(labels.next());
                for(int i=0;i<3&&text.hasNext()&&ordered.size()<DialogueBatch.MAX_PHRASES;i++)ordered.add(text.next());
            }
            if(text.hasNext()||labels.hasNext()||urgent.hasNext()||phrases.size()>=DialogueBatch.MAX_PHRASES)scanLimited=true;
            total=ordered.size();
            DialogueModelPack model=new DialogueModelPack(context);
            MarianInference setup=null;
            try{
                long lastUpdate=0;
                for(String phrase:ordered){
                    if(stop.getAsBoolean())break;
                    String value=cache.get(phrase);
                    if(value==null){
                        if(setup==null)setup=new MarianInference(model.file("tokenizer.json"),model.file("onnx/encoder_model_quantized.onnx"),
                            model.file("onnx/decoder_model_merged_quantized.onnx"),threads);
                        value=setup.translate(phrase,stop);
                        if(DialogueBatch.valid(value))cache.put(phrase,value);
                    }
                    if(DialogueBatch.valid(value)){
                        prepared++;
                        if(display.contains(phrase)||choices.contains(phrase))cache.label(phrase,value);
                        if(timed.contains(phrase))cache.timed(phrase,value);
                    }
                    done++;
                    long now=SystemClock.elapsedRealtime();
                    if(now-lastUpdate>=200||done==total){
                        lastUpdate=now;progress.accept(done,total);
                    }
                }
            }finally{if(setup!=null)setup.close();}
            if(!stop.getAsBoolean()&&cache.beginTimedIndex())cache.endTimedIndex(true);
            return new Result(prepared,total,done,scanLimited||stop.getAsBoolean());
        }catch(Exception|LinkageError|OutOfMemoryError ignored){
            return new Result(prepared,total,done,true);
        }
    }
}
