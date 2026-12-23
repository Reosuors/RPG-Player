package pl.padport.app;

import ai.onnxruntime.*;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.json.JSONException;

/** CPU-only inference of one pinned, quantized Marian model. It takes files, never URLs. */
final class MarianInference implements AutoCloseable {
    private final OrtEnvironment env;
    private final OrtSession encoder, decoder;
    private final MarianTokenizer tokenizer;
    private static final int HEADS=8, LAYERS=6, HEAD_DIM=64, MAX_OUTPUT=62;
    MarianInference(File tokenizerFile,File encoderFile,File decoderFile,int threads) throws IOException,OrtException,JSONException {
        tokenizer=new MarianTokenizer(tokenizerFile);
        env=OrtEnvironment.getEnvironment();
        OrtSession staging=null;
        try(OrtSession.SessionOptions options=new OrtSession.SessionOptions()){
            options.setInterOpNumThreads(1);options.setIntraOpNumThreads(Math.max(1,Math.min(2,threads)));
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            staging=env.createSession(encoderFile.getAbsolutePath(),options);
            decoder=env.createSession(decoderFile.getAbsolutePath(),options);
        }catch(OrtException|RuntimeException failure){if(staging!=null)staging.close();throw failure;}
        encoder=staging;
    }
    long[] tokenize(String source,boolean withPrefix){return tokenizer.encode(source,withPrefix);}
    private OnnxTensor longs(long[] a) throws OrtException {return OnnxTensor.createTensor(env,LongBuffer.wrap(a),new long[]{1,a.length});}
    private OnnxTensor bool(boolean yes) throws OrtException {
        ByteBuffer buffer=ByteBuffer.allocateDirect(1);buffer.put(0,(byte)(yes?1:0));
        return OnnxTensor.createTensor(env,buffer,new long[]{1},OnnxJavaType.BOOL);
    }
    private static OnnxTensor tensor(OrtSession.Result result,String key){return (OnnxTensor)result.get(key).orElseThrow();}
    private Map<String,OnnxTensor> encoderInputs(OnnxTensor ids,OnnxTensor mask){
        Map<String,OnnxTensor> inputs=new HashMap<>();inputs.put("input_ids",ids);inputs.put("attention_mask",mask);return inputs;
    }
    String translate(String source,BooleanSupplier cancelled) throws OrtException {
        long[] input=tokenizer.encode(source,true);if(input.length<3||cancelled.getAsBoolean())return "";
        long[] ones=new long[input.length];Arrays.fill(ones,1L);
        try(OnnxTensor ids=longs(input);OnnxTensor mask=longs(ones);
            OnnxTensor no=bool(false);OnnxTensor yes=bool(true);
            OnnxTensor empty=OnnxTensor.createTensor(env,FloatBuffer.allocate(0),new long[]{1,HEADS,0,HEAD_DIM});
            OrtSession.Result encoded=encoder.run(encoderInputs(ids,mask))){
            Map<String,OnnxTensor> params=new HashMap<>();params.put("encoder_attention_mask",mask);
            params.put("encoder_hidden_states",tensor(encoded,"last_hidden_state"));
            int last=MarianTokenizer.PAD;int[] output=new int[MAX_OUTPUT];int used=0;
            OrtSession.Result first=null, prior=null;
            try {
                for(int step=0;step<MAX_OUTPUT;step++){
                    if(cancelled.getAsBoolean())return "";
                    params.put("use_cache_branch",step==0?no:yes);
                    for(int layer=0;layer<LAYERS;layer++)for(String kv:new String[]{"key","value"}){
                        String enc=layer+".encoder."+kv,dec=layer+".decoder."+kv;
                        params.put("past_key_values."+enc,step==0?empty:tensor(first,"present."+enc));
                        params.put("past_key_values."+dec,step==0?empty:tensor(prior,"present."+dec));
                    }
                    OrtSession.Result next;
                    try(OnnxTensor word=longs(new long[]{last})){
                        params.put("input_ids",word);next=decoder.run(params);
                    }
                    if(prior!=null&&prior!=first)prior.close();
                    if(step==0)first=next;
                    prior=next;
                    FloatBuffer logits=tensor(next,"logits").getFloatBuffer();
                    if(logits==null||logits.remaining()!=MarianTokenizer.VOCAB)return "";
                    double best=Double.NEGATIVE_INFINITY;int choice=0;
                    for(int candidate=0;logits.hasRemaining();candidate++){
                        float value=logits.get();
                        if(candidate!=MarianTokenizer.PAD&&value>best){best=value;choice=candidate;}
                    }
                    if(choice==MarianTokenizer.STOP)break;
                    last=choice;output[used++]=choice;
                }
            } finally {if(prior!=null&&prior!=first)prior.close();if(first!=null)first.close();}
            if(used==MAX_OUTPUT)return "";
            String translated=tokenizer.decode(output,used);
            return translated.length()<=720?translated:"";
        }
    }
    @Override public void close() throws OrtException {try{decoder.close();}finally{encoder.close();}}
}
