package pl.padport.app;

import android.content.Context;
import org.json.JSONObject;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Private per-game cache, including previously prepared and live translations. */
final class DialogueCache {
    private DialogueCache(){}
    private static final int MAX_BYTES=4<<20, MAX_WORDS=10_000, MAX_LABELS=1400, MAX_TIMED_BYTES=64*1024;
    static final ScheduledExecutorService IO=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"PadPort-dialogue-cache");t.setDaemon(true);return t;});
    private static final Map<String,java.lang.ref.WeakReference<Store>> STORES=new HashMap<>();
    static Store get(Context c,String game){
        if(game==null||!game.matches("[0-9a-f]{24}"))return new Store(null);
        File file=new File(new File(c.getNoBackupFilesDir(),"dialogue-prepared-v1-"+DialogueModelPack.REV),game+".json");
        synchronized(STORES){
            STORES.values().removeIf(value->value.get()==null);
            var reference=STORES.get(file.getAbsolutePath());
            Store store=reference==null?null:reference.get();
            if(store==null){store=new Store(file);STORES.put(file.getAbsolutePath(),new java.lang.ref.WeakReference<>(store));}
            return store;
        }
    }
    static Map<String,String> display(Context c,String id){Store store=get(c,id);store.load();return store.labels();}
    static final class Store {
        private final File file;
        private final Map<String,String> words=new LinkedHashMap<>(128,.75f,true);
        private final Map<String,String> labels=new LinkedHashMap<>(), timed=new LinkedHashMap<>();
        private int bytesEstimate,labelEstimate,timedEstimate,wordRevision,timedScanRevision;
        private boolean loaded,prepared,queued,dirty,timedIndexed,timedIndexing;
        Store(File file){this.file=file;}
        synchronized void load(){
            if(loaded)return;loaded=true;
            if(file==null||!file.isFile()||file.length()>MAX_BYTES)return;
            try{
                JSONObject root=new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
                JSONObject entries=root.optJSONObject("words");boolean legacy=entries==null;if(legacy)entries=root;
                for(var keys=entries.keys();keys.hasNext();){String k=keys.next();if(k.matches("[0-9a-f]{64}"))accept(k,entries.optString(k,""));}
                JSONObject display=root.optJSONObject("labels");
                if(display!=null)for(var keys=display.keys();keys.hasNext()&&labels.size()<MAX_LABELS;){String k=keys.next();acceptLabel(k,display.optString(k,""));}
                JSONObject timedData=root.optJSONObject("timed");
                if(timedData!=null)for(var keys=timedData.keys();keys.hasNext()&&timed.size()<DialogueBatch.MAX_TIMED;){String k=keys.next();acceptTimed(k,timedData.optString(k,""));}
                timedIndexed=root.optBoolean("timedIndexed",false);
                prepared=root.optBoolean("prepared",false)||(legacy&&!words.isEmpty());
            }catch(Exception ignored){/* Ignore corrupt disk content; never prevent a game launch. */}
        }
        synchronized boolean prepared(){return prepared;}
        synchronized boolean beginTimedIndex(){if(timedIndexed||timedIndexing)return false;timedIndexing=true;timedScanRevision=wordRevision;return true;}
        synchronized void endTimedIndex(boolean success){timedIndexing=false;if(success&&!timedIndexed&&timedScanRevision==wordRevision){timedIndexed=true;queue();}}
        synchronized Map<String,String> timed(){return Collections.unmodifiableMap(new LinkedHashMap<>(timed));}
        synchronized void timed(String phrase,String value){if(acceptTimed(phrase,value))queue();}
        private boolean acceptTimed(String phrase,String value){
            if(phrase==null||phrase.trim().isEmpty()||phrase.length()>360||Set.of("__proto__","constructor","prototype").contains(phrase)||!DialogueBatch.valid(value))return false;
            String prior=timed.get(phrase);if(value.equals(prior))return false;
            int weight=weight(phrase)+weight(value)+7, old=prior==null?0:weight(phrase)+weight(prior)+7;
            if(timedEstimate+weight-old>MAX_TIMED_BYTES||(prior==null&&timed.size()>=DialogueBatch.MAX_TIMED))return false;
            timed.put(phrase,value);timedEstimate+=weight-old;return true;
        }
        synchronized boolean hasWords(){return !words.isEmpty();}
        synchronized void complete(){if(!prepared){prepared=true;queue();}}
        synchronized String get(String phrase){return words.get(DialogueBatch.key(phrase));}
        synchronized Map<String,String> labels(){return Collections.unmodifiableMap(new LinkedHashMap<>(labels));}
        synchronized void put(String phrase,String translation){
            if(accept(DialogueBatch.key(phrase),translation)){wordRevision++;timedIndexed=false;queue();}
        }
        synchronized void label(String phrase,String translation){if(acceptLabel(phrase,translation))queue();}
        private boolean acceptLabel(String label,String translation){
            if(label==null||label.trim().isEmpty()||label.length()>360||Set.of("__proto__","constructor","prototype").contains(label)||!DialogueBatch.valid(translation))return false;
            String old=labels.get(label);if(translation.equals(old))return false;
            int weight=weight(label)+weight(translation)+7, oldWeight=old==null?0:weight(label)+weight(old)+7;
            if(labelEstimate+weight-oldWeight>800_000||(old==null&&labels.size()>=MAX_LABELS))return false;
            labels.put(label,translation);labelEstimate+=weight-oldWeight;return true;
        }
        private static int weight(String s){return JSONObject.quote(s).getBytes(StandardCharsets.UTF_8).length;}
        private boolean accept(String key,String value){
            if(!DialogueBatch.valid(value))return false;
            String old=words.put(key,value);if(value.equals(old))return false;
            bytesEstimate+=weight(value)+(old==null?71:-weight(old));
            while(words.size()>MAX_WORDS||bytesEstimate>MAX_BYTES-900_000){
                var it=words.entrySet().iterator();var e=it.next();bytesEstimate-=weight(e.getValue())+71;it.remove();
            }
            return true;
        }
        private void queue(){if(file==null)return;dirty=true;if(queued)return;queued=true;IO.schedule(this::flushIfLoaded,450,TimeUnit.MILLISECONDS);}
        synchronized void flushIfLoaded(){if(loaded&&dirty)flush();}
        synchronized void flush(){
            if(file==null)return;queued=false;
            byte[] raw;
            try{raw=new JSONObject().put("prepared",prepared).put("words",new JSONObject(words)).put("labels",new JSONObject(labels)).put("timed",new JSONObject(timed)).put("timedIndexed",timedIndexed).toString().getBytes(StandardCharsets.UTF_8);}
            catch(Exception e){return;}
            if(raw.length>MAX_BYTES)return;
            File parent=file.getParentFile();if(!parent.isDirectory()&&!parent.mkdirs())return;
            Path temp=null;
            try{
                temp=Files.createTempFile(parent.toPath(),"saved-translation-",".tmp");Files.write(temp,raw);
                try{Files.move(temp,file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
                catch(AtomicMoveNotSupportedException ignored){Files.move(temp,file.toPath(),StandardCopyOption.REPLACE_EXISTING);}
                dirty=false;
            }catch(Exception ignored){}finally{if(temp!=null)try{Files.deleteIfExists(temp);}catch(Exception ignored){}}
        }
    }
}
