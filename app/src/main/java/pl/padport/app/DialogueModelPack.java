package pl.padport.app;

import android.content.Context;
import java.io.*;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import javax.net.ssl.HttpsURLConnection;

/** Fixed, data-only download. No dialogue, cookies, credentials, or arbitrary URL enters this class. */
final class DialogueModelPack {
    static final String REV="692f14c2c2c98e27f627bbf572076bf9a7dda345";
    static final String BASE="https://huggingface.co/client-onnx-hub/opus-mt-en-ar/resolve/"+REV+"/";
    record Part(int size,String sha256){}
    private static final Map<String,Part> PARTS=new LinkedHashMap<>();
    static {
        PARTS.put("config.json",new Part(1311,"7c77177714053465bce0a9a248f28a553f3c1b763732095eab6b82f17ae193ab"));
        PARTS.put("generation_config.json",new Part(288,"7c1f7ee1f7d56e22d08e0563f8f250b06de3095bbb56420027fb252adb475e27"));
        PARTS.put("tokenizer.json",new Part(3806993,"a09d81b2552f22257ea8040d69aa6cd4a7e32f7ac2a032fd416c2e6f8a1d796b"));
        PARTS.put("tokenizer_config.json",new Part(848,"702272586cf755c26785099e880e3861c0cb217c6bcbc99a3ac101ba9a955271"));
        PARTS.put("onnx/encoder_model_quantized.onnx",new Part(51595533,"de332a31ea38a4aa1e045ba3963b137eb2736eb0f64977530ab44482c2e0be40"));
        PARTS.put("onnx/decoder_model_merged_quantized.onnx",new Part(90744695,"19d45118007deb1550bc3eaeae19a41a36b7818b9131acf50b808c4d6b40a25f"));
    }
    static final long SIZE=PARTS.values().stream().mapToLong(Part::size).sum();
    private final File root;
    DialogueModelPack(Context context){root=new File(context.getNoBackupFilesDir(),"dialogue-en-ar-"+REV);}
    File file(String name){return PARTS.containsKey(name)?new File(root,name):null;}
    boolean ready(){
        for(var entry:PARTS.entrySet()) {
            File f=file(entry.getKey());if(!f.isFile()||f.length()!=entry.getValue().size())return false;
        }
        return true;
    }
    private static boolean allowed(URL url){
        String host=url.getHost().toLowerCase(Locale.ROOT);
        return "https".equals(url.getProtocol())&&(url.getPort()==-1||url.getPort()==443)&&url.getUserInfo()==null&&
            (host.equals("huggingface.co")||host.endsWith(".huggingface.co")||host.endsWith(".xethub.hf.co"));
    }
    private static HttpsURLConnection connect(String name) throws IOException {
        URL url=new URL(BASE+name);
        for(int attempt=0;attempt<5;attempt++){
            if(!allowed(url))throw new IOException("Unexpected download host");
            HttpsURLConnection link=(HttpsURLConnection)url.openConnection();
            link.setInstanceFollowRedirects(false);link.setUseCaches(false);
            link.setConnectTimeout(15000);link.setReadTimeout(20000);
            link.setRequestProperty("Accept-Encoding","identity");
            int code;
            try{code=link.getResponseCode();}catch(IOException e){link.disconnect();throw e;}
            if(code==200)return link;
            String location=link.getHeaderField("Location");link.disconnect();
            if((code==301||code==302||code==303||code==307||code==308)&&location!=null)url=new URL(url,location);
            else throw new IOException("Model download HTTP "+code);
        }
        throw new IOException("Too many model redirects");
    }
    private static String hex(byte[] bytes){
        StringBuilder result=new StringBuilder(2*bytes.length);
        for(byte b:bytes){result.append(Character.forDigit((b>>4)&15,16));result.append(Character.forDigit(b&15,16));}
        return result.toString();
    }
    void install(BooleanSupplier cancelled,LongConsumer progress) throws Exception {
        long complete=0;
        if(root.getParentFile().getUsableSpace()<SIZE+20*1024*1024 && !ready())throw new IOException("Insufficient device storage");
        for(var entry:PARTS.entrySet()) {
            if(cancelled.getAsBoolean())throw new InterruptedIOException();
            String name=entry.getKey();Part part=entry.getValue();File output=file(name);
            if(output.isFile()&&output.length()==part.size()){
                complete+=part.size();progress.accept(complete);continue; // Verified before atomic rename, app-private since then.
            }
            File parent=output.getParentFile();if(!parent.isDirectory()&&!parent.mkdirs())throw new IOException("Cannot create model folder");
            File temporary=new File(parent,output.getName()+".partial");
            long received=0;MessageDigest hash=MessageDigest.getInstance("SHA-256");
            HttpsURLConnection connection=connect(name);
            try {
                try(InputStream input=new BufferedInputStream(connection.getInputStream());FileOutputStream out=new FileOutputStream(temporary)) {
                    byte[] buffer=new byte[65536];int n;
                    while((n=input.read(buffer))!=-1) {
                        if(cancelled.getAsBoolean())throw new InterruptedIOException();
                        received+=n;if(received>part.size())throw new IOException("Model file size mismatch");
                        hash.update(buffer,0,n);out.write(buffer,0,n);progress.accept(complete+received);
                    }
                    out.getFD().sync();
                }
                if(received!=part.size()||!hex(hash.digest()).equals(part.sha256()))throw new IOException("Model checksum mismatch");
                if(cancelled.getAsBoolean())throw new InterruptedIOException();
                Files.move(temporary.toPath(),output.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            } finally {connection.disconnect();temporary.delete();}
            complete+=received;
        }
    }
}
