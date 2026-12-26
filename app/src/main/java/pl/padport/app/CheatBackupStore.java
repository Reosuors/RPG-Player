package pl.padport.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import org.json.JSONObject;

/** App-private copies of the game's saved slots, never written into an original save store. */
final class CheatBackupStore {
    private static final int MAX_BYTES=8*1024*1024, MAX_COPIES=8;
    private CheatBackupStore(){}
    static String save(GameSource source,String payload){
        if(source==null||!DialogueSettings.supports(source))return "unsupported";
        return save(source.context.getFilesDir(),source.id,source.title,source.engine,payload);
    }
    static String latest(GameSource source){
        return source==null?null:latest(source.context.getFilesDir(),source.id);
    }
    static synchronized String latest(File files,String gameId){
        if(files==null||gameId==null||!gameId.matches("[a-f0-9]{24}"))return null;
        File dir=new File(new File(files,"cheat-backups"),gameId);
        File[] copies=dir.listFiles((base,name)->name.matches("backup-[0-9A-Za-z-]+\\.json"));
        if(copies==null||copies.length==0)return null;
        File latest=java.util.Arrays.stream(copies).max(java.util.Comparator.comparingLong(File::lastModified).thenComparing(File::getName)).orElse(null);
        if(latest==null||latest.length()<1||latest.length()>MAX_BYTES)return null;
        try{return new String(Files.readAllBytes(latest.toPath()),StandardCharsets.UTF_8);}catch(IOException|RuntimeException e){return null;}
    }
    static synchronized String save(File files,String gameId,String title,String engine,String payload){
        if(files==null||gameId==null||!gameId.matches("[a-f0-9]{24}")||!Objects.equals("MV",engine)&&!Objects.equals("MZ",engine)
            ||payload==null||payload.isEmpty()||payload.length()>MAX_BYTES)return "invalid";
        File temp=null;
        try{
            byte[] bytes=payload.getBytes(StandardCharsets.UTF_8);if(bytes.length>MAX_BYTES)return "too-large";
            JSONObject pack=new JSONObject(payload),local=pack.optJSONObject("local"),forage=pack.optJSONObject("forage");
            if(!"PadPort saves".equals(pack.optString("format"))||pack.optInt("version")!=1||!Objects.equals(title,pack.optString("title"))||!engine.equals(pack.optString("engine"))||local==null||forage==null)return "invalid";
            boolean slot=false;
            // Current stock slot names. Custom layouts need a verified adapter, never 'backup OK' on guessed keys.
            for(var keys=local.keys();keys.hasNext();){String key=keys.next();if("MV".equals(engine)&&key.matches("RPG File[1-9][0-9]*")&&local.opt(key) instanceof String value&&!value.trim().isEmpty())slot=true;}
            for(var keys=forage.keys();keys.hasNext();){String key=keys.next();if("MZ".equals(engine)&&key.matches("rmmzsave\\.[0-9]+\\.file(?:0|[1-9][0-9]*)")&&forage.opt(key) instanceof String value&&!value.trim().isEmpty())slot=true;}
            if(!slot)return "no-slots";
            File dir=new File(new File(files,"cheat-backups"),gameId);if(!dir.isDirectory()&&!dir.mkdirs())return "io-error";
            File[] copies=dir.listFiles((base,name)->name.matches("backup-[0-9A-Za-z-]+\\.json"));
            if(copies==null)return "io-error";
            for(File f:copies)if(f.length()==bytes.length&&java.util.Arrays.equals(Files.readAllBytes(f.toPath()),bytes))return "ok";
            if(copies.length>=MAX_COPIES)return "limit";
            temp=File.createTempFile("pending-",".tmp",dir);
            try(FileOutputStream out=new FileOutputStream(temp)){out.write(bytes);out.getFD().sync();}
            File finalFile=new File(dir,"backup-"+java.util.UUID.randomUUID()+".json");
            try{Files.move(temp.toPath(),finalFile.toPath(),StandardCopyOption.ATOMIC_MOVE);}
            catch(AtomicMoveNotSupportedException ex){return "io-error";}
            return finalFile.isFile()&&finalFile.length()==bytes.length?"ok":"io-error";
        }catch(IOException|org.json.JSONException|RuntimeException e){return "io-error";}
        finally{if(temp!=null)temp.delete();}
    }
}
