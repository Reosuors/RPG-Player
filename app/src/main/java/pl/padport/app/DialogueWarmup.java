package pl.padport.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.SystemClock;
import android.os.Handler;
import android.os.Looper;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Prepares supported on-disk game dialogue before starting either renderer. No network. */
final class DialogueWarmup {
    private static final int MAX_SOURCE=12*1024*1024, MAX_CACHE=4*1024*1024;
    private static final long LIMIT=180000;
    private record Cached(String game,Map<String,String> words,Map<String,String> display){}
    private static volatile Cached last;
    static Map<String,String> current(String game){
        Cached c=last;return c!=null&&c.game.equals(game)?c.words:Collections.emptyMap();
    }
    static Map<String,String> display(String game){
        Cached c=last;return c!=null&&c.game.equals(game)?c.display:Collections.emptyMap();
    }
    static boolean shouldRun(Activity a,JSONObject game){
        String engine=game.optString("engine"),id=game.optString("id");
        return (engine.equals("MV")||engine.equals("MZ"))&&id.matches("[0-9a-f]{24}")&&DialogueSettings.enabled(a,id)&&new DialogueModelPack(a).ready();
    }
    private static Map<String,String> load(File file){
        Map<String,String> stored=new LinkedHashMap<>();
        if(file.isFile()&&file.length()<=MAX_CACHE){
            try {
                JSONObject cache=new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
                Iterator<String> keys=cache.keys();
                while(keys.hasNext()&&stored.size()<DialogueBatch.MAX_PHRASES){
                    String key=keys.next(),value=cache.optString(key,"");
                    if(key.matches("[a-f0-9]{64}")&&DialogueBatch.valid(value))stored.put(key,value);
                }
            }catch(Exception ignored){}
        }
        return stored;
    }
    private static void save(File file,Map<String,String> values) throws Exception {
        File parent=file.getParentFile();if(!parent.isDirectory()&&!parent.mkdirs())return;
        Path temp=Files.createTempFile(parent.toPath(),"dialogue-",".tmp");
        try {
            byte[] json=new JSONObject(values).toString().getBytes(StandardCharsets.UTF_8);
            if(json.length>MAX_CACHE)return;
            Files.write(temp,json);
            Files.move(temp,file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally {Files.deleteIfExists(temp);}
    }
    private static Object json(GameSource game,String path) throws IOException,JSONException {
        String text=new String(game.read(path,MAX_SOURCE),StandardCharsets.UTF_8);
        if(text.startsWith("\uFEFF"))text=text.substring(1);
        return new JSONTokener(text).nextValue();
    }
    static void start(Activity a,JSONObject game,Runnable launch){
        String id=game.optString("id");
        File file=new File(new File(a.getNoBackupFilesDir(),"dialogue-prepared-v1-"+DialogueModelPack.REV),id+".json");
        AtomicBoolean skip=new AtomicBoolean();
        AtomicBoolean finished=new AtomicBoolean();
        LinearLayout box=Ui.column(a);
        TextView hint=Ui.text(a,R.string.dialogue_prepare_scan,14,Ui.TEXT);box.addView(hint);
        ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);bar.setIndeterminate(true);box.addView(bar);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(R.string.dialogue_prepare_title).setView(Ui.dialogContent(a,box))
            .setNegativeButton(R.string.dialogue_prepare_skip,(d,n)->{
                skip.set(true);
                if(finished.compareAndSet(false,true)&&!a.isFinishing()&&!a.isDestroyed())launch.run();
            }).setCancelable(false).show();
        long deadline=SystemClock.elapsedRealtime()+LIMIT;
        Handler handler=new Handler(Looper.getMainLooper());
        Runnable endWait=()->{
            skip.set(true);
            if(finished.compareAndSet(false,true)&&!a.isFinishing()&&!a.isDestroyed()){
                if(dialog.isShowing())dialog.dismiss();launch.run();
            }
        };
        handler.postDelayed(endWait,LIMIT);
        BooleanSupplier stop=()->skip.get()||a.isDestroyed()||a.isFinishing()||SystemClock.elapsedRealtime()>=deadline;
        LocalDialogue.CPU.execute(()->{
            Map<String,String> stored=load(file);
            Map<String,String> shown=new LinkedHashMap<>();
            if(!stored.isEmpty())last=new Cached(id,Collections.unmodifiableMap(new LinkedHashMap<>(stored)),Collections.emptyMap());
            int total=0,done=0,prepared=0;
            try {
                if(stop.getAsBoolean())return;
                GameSource source=GameSource.restore(a,game);
                Set<String> phrases=new LinkedHashSet<>(), display=new LinkedHashSet<>(), choices=new LinkedHashSet<>();
                boolean mv="MV".equals(source.engine);
                String first="";
                try {Object sys=json(source,"data/System.json");DialogueBatch.display("data/System.json",sys,display);if(sys instanceof JSONObject){int map=((JSONObject)sys).optInt("startMapId");if(map>0&&map<10000)first=String.format(Locale.ROOT,"data/Map%03d.json",map);}}
                catch(IOException|JSONException ignored){}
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
                    if(stop.getAsBoolean()||phrases.size()>=DialogueBatch.MAX_PHRASES||count++>=1200)break;
                    try{DialogueBatch.collect(path,path.equals(first)&&firstData!=null?firstData:json(source,path),mv,phrases,choices,stop);}
                    catch(IOException|JSONException ignored){}
                }
                for(String data:new String[]{"Items","Skills","Weapons","Armors","States"}){
                    if(stop.getAsBoolean())break;
                    String path="data/"+data+".json";
                    try{DialogueBatch.display(path,json(source,path),display);}catch(IOException|JSONException ignored){}
                }
                Set<String> ordered=new LinkedHashSet<>();
                // Interleave early dialogue and stock labels so neither consumes the entire time budget.
                Iterator<String> text=phrases.iterator(), labels=display.iterator();
                while(ordered.size()<DialogueBatch.MAX_PHRASES&&(text.hasNext()||labels.hasNext())){
                    if(labels.hasNext())ordered.add(labels.next());
                    for(int i=0;i<3&&text.hasNext()&&ordered.size()<DialogueBatch.MAX_PHRASES;i++)ordered.add(text.next());
                }
                total=ordered.size();
                DialogueModelPack model=new DialogueModelPack(a);
                MarianInference setup=null;
                try{
                    long lastUpdate=0,lastSnapshot=0;
                    for(String phrase:ordered){
                        if(stop.getAsBoolean())break;
                        String key=DialogueBatch.key(phrase);
                        if(!stored.containsKey(key)){
                            if(setup==null)setup=new MarianInference(model.file("tokenizer.json"),model.file("onnx/encoder_model_quantized.onnx"),
                                model.file("onnx/decoder_model_merged_quantized.onnx"),Runtime.getRuntime().availableProcessors());
                            String value=setup.translate(phrase,stop);
                            if(DialogueBatch.valid(value)){
                                if(stored.size()>=DialogueBatch.MAX_PHRASES)stored.remove(stored.keySet().iterator().next());
                                stored.put(key,value);
                            }
                        }
                        if(stored.containsKey(key)){
                            prepared++;
                            if(display.contains(phrase)||choices.contains(phrase))shown.put(phrase,stored.get(key));
                        }
                        done++;
                        long now=SystemClock.elapsedRealtime();
                        if(now-lastSnapshot>=1000){
                            lastSnapshot=now;last=new Cached(id,Collections.unmodifiableMap(new LinkedHashMap<>(stored)),Collections.unmodifiableMap(new LinkedHashMap<>(shown)));
                        }
                        if(now-lastUpdate>=200||done==total){
                            lastUpdate=now;int index=done,maximum=total;
                            a.runOnUiThread(()->{if(!finished.get()&&dialog.isShowing()){
                                hint.setText(a.getString(R.string.dialogue_prepare_progress,index,maximum));bar.setIndeterminate(false);bar.setMax(maximum);bar.setProgress(index);
                            }});
                        }
                    }
                }finally{if(setup!=null)setup.close();}
            }catch(Exception|LinkageError|OutOfMemoryError ignored){
                // Loading the game still works with its original dialogue and completed cached lines.
            }finally{
                Map<String,String> ready=Collections.unmodifiableMap(stored);
                last=new Cached(id,ready,Collections.unmodifiableMap(shown));
                try{if(!stored.isEmpty())save(file,stored);}catch(Exception ignored){}
                int matched=prepared,eligible=total;
                a.runOnUiThread(()->{
                    handler.removeCallbacks(endWait);
                    if(!finished.compareAndSet(false,true)||a.isFinishing()||a.isDestroyed())return;
                    if(dialog.isShowing())dialog.dismiss();
                    if(matched<eligible)Toast.makeText(a,a.getString(R.string.dialogue_prepare_partial,matched,eligible),Toast.LENGTH_SHORT).show();
                    launch.run();
                });
            }
        });
    }
}
