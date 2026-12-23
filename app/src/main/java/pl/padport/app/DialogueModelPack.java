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
    DialogueModelPack(Context context){this(new File(context.getNoBackupFilesDir(),"dialogue-en-ar-"+REV),url->(HttpsURLConnection)url.openConnection());}
    File file(String name){return PARTS.containsKey(name)?new File(root,name):null;}
    boolean ready(){
        for(var entry:PARTS.entrySet()) {
            File f=file(entry.getKey());if(!f.isFile()||f.length()!=entry.getValue().size())return false;
        }
        return true;
    }
    enum Problem { STORAGE, NETWORK, SERVER, INTEGRITY }
    static final class DownloadFailure extends IOException {
        final Problem problem;
        DownloadFailure(Problem problem){super(problem.name());this.problem=problem;}
    }
    static boolean allowed(URL url){
        String host=url.getHost().toLowerCase(Locale.ROOT);
        return "https".equals(url.getProtocol())&&(url.getPort()==-1||url.getPort()==443)&&url.getUserInfo()==null&&
            (host.equals("huggingface.co")||host.endsWith(".huggingface.co")||host.endsWith(".xethub.hf.co")||host.endsWith(".cdn.hf.co"));
    }
    @FunctionalInterface interface ConnectionFactory { HttpsURLConnection open(URL url) throws IOException; }
    private final ConnectionFactory factory;
    DialogueModelPack(File root,ConnectionFactory factory){this.root=root;this.factory=factory;}
    static boolean validRange(String header,long offset,long size){
        if(header==null)return false;
        return header.equals("bytes "+offset+"-"+(size-1)+"/"+size);
    }
    private HttpsURLConnection connect(String name,long offset,long size) throws IOException {
        URL url=new URL(BASE+name);
        for(int attempt=0;attempt<6;attempt++){
            if(!allowed(url))throw new DownloadFailure(Problem.SERVER);
            HttpsURLConnection link=factory.open(url);
            link.setInstanceFollowRedirects(false);link.setUseCaches(false);
            link.setConnectTimeout(12000);link.setReadTimeout(15000);
            link.setRequestProperty("Accept-Encoding","identity");
            link.setRequestProperty("Cache-Control","no-cache");
            if(offset>0)link.setRequestProperty("Range","bytes="+offset+"-");
            boolean keep=false;
            try {
                int code=link.getResponseCode();
                if(code==200||(code==206&&validRange(link.getHeaderField("Content-Range"),offset,size))){keep=true;return link;}
                if(offset>0&&(code==416||code==206))return connect(name,0,size);
                String location=link.getHeaderField("Location");
                if((code==301||code==302||code==303||code==307||code==308)&&location!=null) {
                    try{url=new URL(url,location);}catch(java.net.MalformedURLException e){throw new DownloadFailure(Problem.SERVER);}
                } else throw new DownloadFailure(Problem.SERVER);
            } finally {if(!keep)link.disconnect();}
        }
        throw new DownloadFailure(Problem.SERVER);
    }
    private static void check(BooleanSupplier cancelled) throws InterruptedIOException {
        if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");
    }
    private static File partial(File f){return new File(f.getParentFile(),f.getName()+".partial");}
    private static long kept(File f,Part p){return f.isFile()&&f.length()<=p.size()?f.length():0;}
    long remaining(){
        long remaining=0;
        for(var item:PARTS.entrySet()){
            File output=file(item.getKey());Part part=item.getValue();
            if(!output.isFile()||output.length()!=part.size())remaining+=part.size()-kept(partial(output),part);
        }
        return remaining;
    }
    private void requireSpace(long remaining) throws DownloadFailure {
        File storage=root.getParentFile();
        if(storage==null||storage.getUsableSpace()<remaining+20L*1024*1024)throw new DownloadFailure(Problem.STORAGE);
    }
    private static String hex(byte[] bytes){
        StringBuilder result=new StringBuilder(2*bytes.length);
        for(byte b:bytes){result.append(Character.forDigit((b>>4)&15,16));result.append(Character.forDigit(b&15,16));}
        return result.toString();
    }
    private static boolean verified(File file,Part part,BooleanSupplier cancelled) throws IOException {
        if(file.length()!=part.size())return false;
        try(InputStream stream=new BufferedInputStream(new FileInputStream(file))){
            MessageDigest hash;
            try{hash=MessageDigest.getInstance("SHA-256");}catch(java.security.NoSuchAlgorithmException e){throw new AssertionError(e);}
            byte[] buffer=new byte[65536];int count;
            while((count=stream.read(buffer))!=-1){check(cancelled);hash.update(buffer,0,count);}
            return hex(hash.digest()).equals(part.sha256());
        }
    }
    private static void erase(File f) throws DownloadFailure {if(f.exists()&&!f.delete())throw new DownloadFailure(Problem.STORAGE);}
    private void one(String name,Part part,File tmp,long done,BooleanSupplier cancelled,LongConsumer progress) throws IOException {
        long offset=kept(tmp,part);
        if(tmp.exists()&&offset==0)erase(tmp);
        if(offset==part.size())return;
        HttpsURLConnection connection=connect(name,offset,part.size());
        try {
            if(offset!=0&&(connection.getResponseCode()==200||validRange(connection.getHeaderField("Content-Range"),0,part.size())))offset=0; // Truncate, reclaiming the previous partial bytes.
            final FileOutputStream out;
            try{out=new FileOutputStream(tmp,offset>0);}catch(IOException e){throw new DownloadFailure(Problem.STORAGE);}
            long received=offset;
            try(out;InputStream in=new BufferedInputStream(connection.getInputStream())) {
                progress.accept(done+received);
                byte[] buffer=new byte[65536];
                for(;;){
                    check(cancelled);
                    int n=in.read(buffer);if(n<0)break;
                    received+=n;
                    if(received>part.size()){erase(tmp);throw new DownloadFailure(Problem.INTEGRITY);}
                    try{out.write(buffer,0,n);}catch(IOException e){throw new DownloadFailure(Problem.STORAGE);}
                    progress.accept(done+received);
                }
                try{out.getFD().sync();}catch(IOException e){throw new DownloadFailure(Problem.STORAGE);}
            }
            if(received!=part.size())throw new DownloadFailure(Problem.NETWORK);
        } finally {connection.disconnect();}
    }
    void install(BooleanSupplier cancelled,LongConsumer progress) throws IOException {
        if(ready()){progress.accept(SIZE);return;}
        requireSpace(remaining());
        progress.accept(SIZE-remaining());
        long done=0;
        for(var entry:PARTS.entrySet()) {
            check(cancelled);
            String name=entry.getKey();Part part=entry.getValue();File output=file(name);
            if(output.isFile()&&output.length()==part.size()){done+=part.size();continue;}
            File parent=output.getParentFile();
            if(!parent.isDirectory()&&!parent.mkdirs())throw new DownloadFailure(Problem.STORAGE);
            File tmp=partial(output);
            for(int attempt=0;;attempt++){
                try {
                    check(cancelled);requireSpace(remaining());
                    one(name,part,tmp,done,cancelled,progress);
                    boolean ok;
                    try{ok=verified(tmp,part,cancelled);}catch(InterruptedIOException e){throw e;}
                    catch(IOException e){throw new DownloadFailure(Problem.STORAGE);}
                    if(!ok){erase(tmp);throw new DownloadFailure(Problem.INTEGRITY);}
                    check(cancelled);
                    try{Files.move(tmp.toPath(),output.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
                    catch(IOException e){throw new DownloadFailure(Problem.STORAGE);}
                    done+=part.size();progress.accept(done);break;
                }catch(IOException error){
                    check(cancelled);
                    Problem problem=error instanceof DownloadFailure?((DownloadFailure)error).problem:Problem.NETWORK;
                    if(problem==Problem.STORAGE||attempt>=2)throw new DownloadFailure(problem);
                    try{Thread.sleep(500L*(attempt+1));}catch(InterruptedException e){Thread.currentThread().interrupt();throw new InterruptedIOException("Cancelled");}
                }
            }
        }
    }
}
