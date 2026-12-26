package pl.padport.app;

import android.content.Context;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** An app-owned Web runner; none of its executable bootstrap comes from a selected game. */
final class RenPyDesktopRunner implements AutoCloseable {
    private static String root(RenPyContentImport.TrustedRuntime engine){
        return switch(engine){
            case RENPY_8_6_2 -> "renpy-desktop-runtime/";
            case RENPY_8_5_3 -> "renpy-apk-runtime-8.5.3/";
        };
    }
    private static final String MANIFEST="verified.sha256";
    private static final String BOOT="bootstrap.zip";
    private static final Set<String> FILES=Set.of("index.html","renpy-pre.js","renpy.js","renpy.wasm","renpy.data","web-presplash.jpg",BOOT);
    private static final long RUNNER_LIMIT=64L*1024*1024;
    private record Spec(byte[] digest,long length){}
    private final Context context;
    private final Path gameZip;
    private final String root;
    private final Map<String,Spec> specs;

    private RenPyDesktopRunner(Context context,Path gameZip,Map<String,Spec> specs,String root){this.context=context;this.gameZip=gameZip;this.specs=specs;this.root=root;}

    static boolean available(Context context){
        return available(context,RenPyContentImport.TrustedRuntime.RENPY_8_6_2);
    }
    static boolean available(Context context,RenPyContentImport.TrustedRuntime engine){
        try(InputStream ignored=context.getAssets().open(root(engine)+MANIFEST)){return true;}
        catch(IOException ignored){return false;}
    }

    static RenPyDesktopRunner stage(Context context,RenPyContentImport.Source source)throws IOException {
        return stage(context,source,RenPyContentImport.Layout.DESKTOP,RenPyContentImport.TrustedRuntime.RENPY_8_6_2);
    }
    static RenPyDesktopRunner stage(Context context,RenPyContentImport.Source source,RenPyContentImport.Layout layout,
                                    RenPyContentImport.TrustedRuntime engine)throws IOException {
        String root=root(engine);
        RenPyContentImport.Plan plan=RenPyContentImport.inspect(source,layout,engine);
        Map<String,Spec> specs=manifest(context,root);
        File cache=new File(context.getCacheDir(),"renpy-games");
        if(!cache.isDirectory()&&!cache.mkdirs())throw new IOException("Cannot open private game cache");
        // A forced app close can leave a uniquely-named temporary file. Never touch a recent session.
        File[] old=cache.listFiles(f->f.isFile()&&f.getName().endsWith(".zip")&&
            (f.getName().startsWith("game-")||f.getName().startsWith("engine-")||f.getName().startsWith("renpy-staging-"))&&
            f.lastModified()<System.currentTimeMillis()-7L*24*60*60*1000);
        if(old!=null)for(File f:old)f.delete();
        if(cache.getUsableSpace()<plan.bytes()+32L*1024*1024)throw new IOException("Not enough private game storage");
        File game=File.createTempFile("game-",".zip",cache);
        File boot=null;boolean ready=false;
        try{
            boot=File.createTempFile("engine-",".zip",cache);
            for(var e:specs.entrySet())verify(context,root,e.getKey(),e.getValue(),e.getKey().equals(BOOT)?boot.toPath():null);
            RenPyContentImport.stage(source,layout,engine,boot.toPath(),specs.get(BOOT).digest(),game.toPath());
            ready=true;
            return new RenPyDesktopRunner(context,game.toPath(),specs,root);
        }finally{
            if(boot!=null)boot.delete();
            if(!ready)game.delete();
        }
    }

    private static Map<String,Spec> manifest(Context context,String root)throws IOException{
        Map<String,Spec> map=new LinkedHashMap<>();long total=0;
        try(InputStream in=context.getAssets().open(root+MANIFEST)){
            String text=new String(GameSource.readBounded(in,2048),StandardCharsets.US_ASCII);
            for(String line:text.split("\n")){
                String[] f=line.split(" ",-1);
                if(f.length!=3||!f[0].matches("[a-f0-9]{64}")||!f[1].matches("[1-9][0-9]{0,8}")||!FILES.contains(f[2]))throw new IOException("Invalid engine manifest");
                byte[] pin=new byte[32];for(int i=0;i<pin.length;i++)pin[i]=(byte)Integer.parseInt(f[0].substring(i*2,i*2+2),16);
                long size=Long.parseLong(f[1]);total+=size;
                if(total>RUNNER_LIMIT||map.put(f[2],new Spec(pin,size))!=null)throw new IOException("Unexpected engine assets");
            }
        }
        if(!map.keySet().equals(FILES))throw new IOException("Runner assets incomplete");
        return map;
    }

    private static void verify(Context context,String root,String name,Spec spec,Path copy)throws IOException{
        final MessageDigest sha;
        try{sha=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new IOException(e);}
        try(InputStream in=context.getAssets().open(root+name);
            java.io.OutputStream out=copy==null?null:Files.newOutputStream(copy)){
            long count=0;byte[] buf=new byte[16384];
            for(int n;(n=in.read(buf))!=-1;){
                if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();
                if(n==0||(count+=n)>spec.length())throw new IOException("Engine length mismatch");
                sha.update(buf,0,n);if(out!=null)out.write(buf,0,n);
            }
            if(count!=spec.length()||!MessageDigest.isEqual(spec.digest(),sha.digest()))throw new IOException("Engine integrity check failed");
        }
    }

    long size(String name)throws IOException{
        if(name.equals("game.zip"))return Files.size(gameZip);
        Spec spec=specs.get(name);return name.equals(BOOT)||spec==null?-1:spec.length();
    }

    InputStream open(String name)throws IOException{
        if(name.equals("game.zip"))return Files.newInputStream(gameZip);
        if(!name.equals(BOOT)&&specs.containsKey(name))return context.getAssets().open(root+name);
        throw new FileNotFoundException(name);
    }

    @Override public void close()throws IOException{Files.deleteIfExists(gameZip);}
}
