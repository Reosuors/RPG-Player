package pl.padport.app;

import android.app.Activity;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.json.JSONObject;

/** App-private, native CPU inference. This class has no network or browser capability. */
final class LocalDialogue {
    static final ExecutorService CPU=Executors.newSingleThreadExecutor(r->{
        Thread thread=new Thread(r,"PadPort-offline-translation");thread.setDaemon(true);return thread;
    });
    private final Activity activity;
    private final DialogueModelPack model;
    private final DialogueCache.Store cache;
    private final Consumer<String> status;
    private final BiConsumer<Integer,String> translated;
    private MarianInference inference; // access only on CPU
    private volatile int generation;
    private boolean active,ready,missDisabled;
    private int pending;
    LocalDialogue(Activity activity,String game,DialogueModelPack model,Consumer<String> status,BiConsumer<Integer,String> translated){
        this.activity=activity;this.cache=DialogueCache.get(activity,game);this.model=model;this.status=status;this.translated=translated;
    }
    boolean ready(){return ready;}
    void start(){
        if(active||!model.ready())return;
        final int epoch=++generation;active=true;missDisabled=false;
        status.accept("loading");
        DialogueCache.IO.execute(()->{
            cache.load();
            activity.runOnUiThread(()->{if(epoch==generation){ready=true;status.accept("ready");}});
        });
    }
    void request(int id,String text){
        String saved=ready?cache.get(text):null;
        if(saved!=null){translated.accept(id,saved);return;}
        if(!ready||missDisabled||pending!=0){translated.accept(id,"");return;}
        final int epoch=generation;pending=id;
        CPU.execute(()->{
            if(epoch!=generation)return;
            String output="";boolean failed=false;
            try{
                if(inference==null)inference=new MarianInference(model.file("tokenizer.json"),model.file("onnx/encoder_model_quantized.onnx"),
                    model.file("onnx/decoder_model_merged_quantized.onnx"),Runtime.getRuntime().availableProcessors());
                if(epoch==generation)output=inference.translate(text,()->epoch!=generation);
            }catch(Exception|LinkageError|OutOfMemoryError unexpected){
                failed=epoch==generation;closeOnWorker();
            }
            final String result=DialogueBatch.valid(output)?output:"";
            final boolean error=failed;
            if(epoch==generation&&id!=Integer.MAX_VALUE&&!result.isEmpty()){cache.put(text,result);cache.complete();}
            activity.runOnUiThread(()->{
                if(epoch!=generation||pending!=id)return;
                pending=0;translated.accept(id,result);
                if(error){missDisabled=true;if(!cache.hasWords())status.accept("failed");}
            });
        });
    }
    static String quote(String value){return JSONObject.quote(value).replace("\u2028","\\u2028").replace("\u2029","\\u2029");}
    void stop(){
        ++generation;active=false;ready=false;
        if(pending!=0){int id=pending;pending=0;translated.accept(id,"");}
        DialogueCache.IO.execute(cache::flushIfLoaded);
        CPU.execute(this::closeOnWorker);
    }
    void yieldModel(){CPU.execute(this::closeOnWorker);}
    private void closeOnWorker(){
        if(inference!=null){try{inference.close();}catch(Exception ignored){}finally{inference=null;}}
    }
}
