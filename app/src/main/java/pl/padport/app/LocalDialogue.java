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
    private final String game;
    private java.util.Map<String,String> prepared=java.util.Collections.emptyMap();
    private final Consumer<String> status;
    private final BiConsumer<Integer,String> translated;
    private MarianInference inference; // access only on CPU
    private volatile int generation;
    private boolean active,ready;
    private int pending;
    LocalDialogue(Activity activity,String game,DialogueModelPack model,Consumer<String> status,BiConsumer<Integer,String> translated){
        this.activity=activity;this.game=game;this.model=model;this.status=status;this.translated=translated;
    }
    boolean ready(){return ready;}
    void start(){
        if(active||!model.ready())return;
        final int epoch=++generation;active=true;
        prepared=DialogueWarmup.current(game);
        ready=!prepared.isEmpty();status.accept(ready?"ready":"loading");
        CPU.execute(()->{
            if(epoch!=generation)return;
            try {
                inference=new MarianInference(model.file("tokenizer.json"),model.file("onnx/encoder_model_quantized.onnx"),
                    model.file("onnx/decoder_model_merged_quantized.onnx"),Runtime.getRuntime().availableProcessors());
                String probe=inference.translate("Good morning.",()->epoch!=generation);
                if(epoch!=generation)return;
                if(!probe.matches(".*[\\p{IsArabic}].*"))throw new IllegalStateException("Model self-check failed");
                activity.runOnUiThread(()->{if(epoch==generation){ready=true;status.accept("ready");}});
            }catch(Exception|LinkageError|OutOfMemoryError failed){
                closeOnWorker();
                activity.runOnUiThread(()->{if(epoch==generation&&prepared.isEmpty()){active=false;ready=false;status.accept("failed");}});
            }
        });
    }
    void request(int id,String text){
        if(active&&!prepared.isEmpty()){
            String cached=prepared.get(DialogueBatch.key(text));
            if(cached!=null){translated.accept(id,cached);return;}
        }
        if(!ready||pending!=0){translated.accept(id,"");return;}
        final int epoch=generation;pending=id;
        CPU.execute(()->{
            if(epoch!=generation)return;
            String output="";
            try{if(inference!=null)output=inference.translate(text,()->epoch!=generation);}
            catch(Exception|LinkageError ignored){}
            catch(OutOfMemoryError oom){closeOnWorker();activity.runOnUiThread(()->{if(epoch==generation){stop();status.accept("failed");}});}
            String result=output;
            activity.runOnUiThread(()->{if(epoch==generation&&pending==id){pending=0;translated.accept(id,result);}});
        });
    }
    static String quote(String value){return JSONObject.quote(value).replace("\u2028","\\u2028").replace("\u2029","\\u2029");}
    void stop(){
        ++generation;active=false;ready=false;prepared=java.util.Collections.emptyMap();
        if(pending!=0){int id=pending;pending=0;translated.accept(id,"");}
        CPU.execute(this::closeOnWorker);
    }
    private void closeOnWorker(){
        if(inference!=null){try{inference.close();}catch(Exception ignored){}finally{inference=null;}}
    }
}
