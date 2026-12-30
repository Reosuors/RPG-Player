package pl.padport.app;

import android.content.ContentResolver;
import android.net.Uri;
import android.database.Cursor;
import android.provider.DocumentsContract;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.InflaterInputStream;

/** Import matching native MV or MZ slot/index pairs from the picked tree. */
final class FolderSaves {
    private static final int MAX_FILE=512*1024, MAX_JSON=4*1024*1024, MAX_BATCH=450*1024;
    private static final Pattern SLOT=Pattern.compile("file(0|[1-9][0-9]?)\\.rmmzsave",Pattern.CASE_INSENSITIVE);
    private static final Pattern MV_SLOT=Pattern.compile("file([1-9][0-9]?)\\.rpgsave",Pattern.CASE_INSENSITIVE);
    private static final List<String> SAVE_DIRS=List.of("save","saves",".save",".saves");
    private static final List<String> CONTENTS=List.of("system","screen","timer","switches","variables","selfSwitches","actors","party","map","player");
    private FolderSaves() { }

    interface Data {byte[] read(String path,int limit) throws IOException;}
    record Candidate(String engine,String title,int found,int rejected,JSONArray slots,String diagnostics) {
        Candidate(String engine,String title,int found,int rejected,JSONArray slots){this(engine,title,found,rejected,slots,"");}
        String logLine(){return "Folder save scan: "+engine+", found="+found+", ready="+slots.length()+", rejected="+rejected+diagnostics;}
        JSONObject toJson() throws Exception {return new JSONObject().put("engine",engine).put("title",title).put("slots",slots);}
    }
    static Candidate scan(GameSource source) {
        String engine=source.engine;
        if(!"MV".equals(engine)&&!"MZ".equals(engine))return new Candidate(engine,source.title,0,0,new JSONArray());
        // Refresh only save dirs in the selected tree; copying a save later needs no re-import.
        Map<String,GameSource.Entry> current=new LinkedHashMap<>();
        try{
            ContentResolver store=source.context.getContentResolver();
            String root=source.rootDocumentId;
            for(String name:SAVE_DIRS)readSaveDirectory(store,source.tree,root,name+"/",current,engine);
            if("www/".equals(source.prefix)){
                String www=childDirectory(store,source.tree,root,"www");
                if(www!=null)for(String name:SAVE_DIRS)readSaveDirectory(store,source.tree,www,"www/"+name+"/",current,engine);
            }
        }catch(Exception ignored){return new Candidate(engine,source.title,0,0,new JSONArray(),", source directory unreadable or ambiguous");}
        Data reader=(path,limit)->{
            var entry=current.get(path);
            if(entry==null||entry.size()>limit)throw new IOException("Invalid save size");
            Uri file=DocumentsContract.buildDocumentUriUsingTree(source.tree,entry.documentId());
            try(InputStream in=source.context.getContentResolver().openInputStream(file)){
                if(in==null)throw new IOException("Unreadable save");
                return GameSource.readBounded(in,limit);
            }
        };
        if("MZ".equals(engine))return scan(engine,source.title,source.prefix,current.keySet(),reader);
        int version=0;
        try{if(!current.isEmpty())version=new JSONObject(new String(source.read("data/System.json",8*1024*1024),StandardCharsets.UTF_8)).optInt("versionId",0);}
        catch(Exception ignored){}
        return scanMv(source.title,source.prefix,current.keySet(),reader,version,
            id->source.entry(String.format(Locale.ROOT,"data/Map%03d.json",id))!=null);
    }
    static String extension(GameSource source){return "MV".equals(source.engine)?".rpgsave":"MZ".equals(source.engine)?".rmmzsave":null;}
    static Candidate manual(GameSource source,List<SaveSourcePicker.Entry> files)throws IOException{
        Map<String,SaveSourcePicker.Entry> selected=new LinkedHashMap<>();
        boolean mv="MV".equals(source.engine);
        Pattern pattern=mv?MV_SLOT:SLOT;
        String index=mv?"global.rpgsave":"global.rmmzsave";
        for(var file:files){
            String name=file.name();if(!name.equalsIgnoreCase(index)&&!pattern.matcher(name).matches())continue;
            if(selected.putIfAbsent("save/"+name,file)!=null)throw new IOException("Multiple selected files have the same save name");
        }
        Data reader=(path,limit)->SaveSourcePicker.read(source.context.getContentResolver(),selected.get(path),limit);
        if(!mv)return scan(source.engine,source.title,"",selected.keySet(),reader);
        int version=0;
        try{if(!selected.isEmpty())version=new JSONObject(new String(source.read("data/System.json",8*1024*1024),StandardCharsets.UTF_8)).optInt("versionId",0);}
        catch(Exception ignored){}
        return scanMv(source.title,"",selected.keySet(),reader,version,id->source.entry(String.format(Locale.ROOT,"data/Map%03d.json",id))!=null);
    }
    private static final String[] COLUMNS={DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE};
    private static Cursor children(ContentResolver store,Uri tree,String dir) throws IOException {
        Cursor cursor=store.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree,dir),COLUMNS,null,null,null);
        if(cursor==null)throw new IOException("Unreadable save directory");
        return cursor;
    }
    private static String childDirectory(ContentResolver store,Uri tree,String parent,String name) throws IOException {
        String found=null;
        try(Cursor cursor=children(store,tree,parent)){
            while(cursor.moveToNext())if(name.equalsIgnoreCase(cursor.getString(1))&&DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(2))){
                if(found!=null)throw new IOException("Ambiguous save directory");
                found=cursor.getString(0);
            }
        }
        return found;
    }
    private static void readSaveDirectory(ContentResolver store,Uri tree,String parent,String path,Map<String,GameSource.Entry> entries,String engine) throws IOException {
        String[] chunks=path.split("/");String dir=childDirectory(store,tree,parent,chunks[chunks.length-1]);if(dir==null)return;
        String global=engine.equals("MV")?"global.rpgsave":"global.rmmzsave";
        Pattern pattern=engine.equals("MV")?MV_SLOT:SLOT;
        try(Cursor cursor=children(store,tree,dir)){
            while(cursor.moveToNext()){
                String name=cursor.getString(1);
                if(name==null||DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(2))||
                    !(name.equalsIgnoreCase(global)||pattern.matcher(name).matches()))continue;
                String key=path+name;
                if(entries.put(key,new GameSource.Entry(cursor.getString(0),cursor.isNull(3)?-1:cursor.getLong(3)))!=null)
                    throw new IOException("Ambiguous save file");
            }
        }
    }
    private record SaveDir(String global,boolean duplicateIndex,Map<Integer,String> files){}
    private record SaveLayout(List<SaveDir> dirs,Set<Integer> ambiguous,int found){}
    private static SaveLayout layout(String prefix,Collection<String> paths,boolean mv){
        var folders=new LinkedHashSet<String>();
        for(String name:SAVE_DIRS){folders.add(prefix+name+"/");folders.add(name+"/");}
        List<SaveDir> dirs=new ArrayList<>();Set<Integer> activeIds=new HashSet<>(),shippedIds=new HashSet<>(),ambiguous=new HashSet<>();
        Pattern pattern=mv?MV_SLOT:SLOT;String indexName=mv?"global.rpgsave":"global.rmmzsave";
        int found=0;
        for(String folder:folders){
            // ".save"/".saves" hold the saves that shipped with the game; the game plays from
            // "save"/"saves". When both carry the same slot the played one wins, quietly.
            String lower=folder.toLowerCase(java.util.Locale.ROOT);
            boolean shipped=lower.endsWith(".saves/")||lower.endsWith(".save/");
            Map<Integer,String> entries=new TreeMap<>();String global=null;boolean dupGlobal=false;
            for(String path:paths){
                if(path.length()<=folder.length()||!path.regionMatches(true,0,folder,0,folder.length()))continue;
                String name=path.substring(folder.length());
                if(name.equalsIgnoreCase(indexName)){if(global!=null)dupGlobal=true;global=path;continue;}
                var match=pattern.matcher(name);if(!match.matches())continue;
                int id=Integer.parseInt(match.group(1));
                if(shipped&&activeIds.contains(id))continue;
                found++;
                if(shipped){if(!shippedIds.add(id))ambiguous.add(id);}
                else if(!activeIds.add(id))ambiguous.add(id);
                entries.put(id,path);
            }
            if(!entries.isEmpty())dirs.add(new SaveDir(global,dupGlobal,entries));
        }
        return new SaveLayout(dirs,ambiguous,found);
    }
    static Candidate scan(String engine,String title,String prefix,Collection<String> paths,Data data){
        if("MV".equals(engine))return scanMv(title,prefix,paths,data,0,id->false);
        if(!"MZ".equals(engine))return new Candidate(engine,title,0,0,new JSONArray());
        return validate(engine,title,layout(prefix,paths,false),data,0,id->false);
    }
    static Candidate scanMv(String title,String prefix,Collection<String> paths,Data data,int version,java.util.function.IntPredicate hasMap){
        return validate("MV",title,layout(prefix,paths,true),data,version,hasMap);
    }
    private static Candidate validate(String engine,String title,SaveLayout layout,Data data,int version,java.util.function.IntPredicate hasMap){
        boolean mv=engine.equals("MV");JSONArray slots=new JSONArray();int remaining=MAX_BATCH;
        int missingIndex=0,brokenIndex=0,wrongIndex=0,wrongVersion=0,unknownMap=0,invalid=0,ambiguous=0,recovered=0,limited=0;
        for(var dir:layout.dirs()){
            if(dir.duplicateIndex()){brokenIndex+=dir.files().size();continue;}
            if(dir.global()==null&&(!mv||version<=0)){missingIndex+=dir.files().size();continue;}
            boolean indexBroken=false;
            try{
                JSONArray info=null;
                if(dir.global()!=null){
                    try{
                        byte[] raw=data.read(dir.global(),MAX_FILE);
                        info=new JSONArray(mv?MvSaveCompression.decode(mvEncoded(raw),MAX_JSON):readMz(raw).json());
                    }catch(Exception|StackOverflowError broken){
                        // An index this build cannot read must not cost the player the saves beside it:
                        // the slot payloads are still valid and are recovered below.
                        info=null;indexBroken=true;
                    }
                }
                for(var slot:dir.files().entrySet()){
                    int id=slot.getKey();JSONObject meta=info==null?null:info.optJSONObject(id);
                    if(layout.ambiguous().contains(id)){ambiguous++;continue;}
                    // Unsafe or oversized entries are never trusted, whatever they say.
                    if(meta!=null&&(meta.toString().length()>16000||!safeJson(meta,0,true))){wrongIndex++;continue;}
                    // A copy whose game title changed between releases, or an index written by another
                    // build, must not cost the player the save: drop that entry and let the payload prove
                    // itself below, exactly like a missing index entry. Every missing MZ entry stays rejected.
                    boolean conflict=meta!=null&&(!title.equals(meta.optString("title",null))||(mv&&!"RPGMV".equals(meta.optString("globalId",null))));
                    if(conflict)meta=null;
                    if(meta==null&&!indexBroken&&(!mv||(info!=null&&!info.isNull(id)&&!conflict))){missingIndex++;continue;}
                    try{
                        byte[] raw=data.read(slot.getValue(),MAX_FILE);
                        if(raw==null||raw.length>remaining){limited++;continue;}
                        String decoded,encoded;
                        if(mv){encoded=mvEncoded(raw);decoded=MvSaveCompression.decode(encoded,MAX_JSON);}
                        else{var mz=readMz(raw);decoded=mz.json();encoded=Base64.getEncoder().encodeToString(mz.zip());}
                        JSONObject payload=new JSONObject(decoded);
                        if(!CONTENTS.stream().allMatch(key->payload.optJSONObject(key)!=null)||!safeJson(payload,0,false)){invalid++;continue;}
                        // Recovery for a missing MV entry still requires exact version and a map in this game.
                        if(meta==null&&mv){
                            if(payload.getJSONObject("system").optInt("_versionId",-1)!=version){wrongVersion++;continue;}
                            int map=payload.getJSONObject("map").optInt("_mapId",0);
                            if(map<=0||map>=10000||!hasMap.test(map)){unknownMap++;continue;}
                            meta=recoverMvInfo(payload,title,version,hasMap);
                            if(meta!=null)recovered++;
                        }
                        if(meta==null&&indexBroken&&!mv){
                            meta=recoverMzInfo(payload,title);
                            if(meta!=null)recovered++;
                        }
                        if(meta==null){invalid++;continue;}
                        JSONObject accepted=new JSONObject().put("id",id).put("metadata",meta).put(mv?"mv":"zip",encoded);
                        int size=accepted.toString().getBytes(StandardCharsets.UTF_8).length;
                        if(size>remaining){limited++;continue;}
                        slots.put(accepted);remaining-=size;
                    }catch(Exception|StackOverflowError ignored){invalid++;/* A broken slot does not block sound saves. */}
                }
            }catch(Exception|StackOverflowError ignored){brokenIndex+=dir.files().size();}
        }
        return new Candidate(engine,title,layout.found(),layout.found()-slots.length(),slots,
            ", missing index="+missingIndex+", unreadable index="+brokenIndex+", conflicting index="+wrongIndex+
            ", version mismatch="+wrongVersion+", unknown map="+unknownMap+", invalid="+invalid+
            ", duplicate="+ambiguous+", limit="+limited+", index recovered="+recovered);
    }

    /** MZ slot details rebuilt from the save payload when the index is missing or unreadable. */
    private static JSONObject recoverMzInfo(JSONObject save,String title){
        JSONObject system=save.optJSONObject("system");
        if(system==null)return null;
        long frames=system.optLong("_framesOnSave",-1);
        if(frames<0)return null;
        long total=frames/60,hours=total/3600,minutes=(total%3600)/60,seconds=total%60;
        String playtime=String.format(java.util.Locale.ROOT,"%02d:%02d:%02d",hours,minutes,seconds);
        try{
            return new JSONObject().put("globalId","RPGMZ").put("title",title).put("playtime",playtime)
                .put("timestamp",0L).put("characters",new JSONArray()).put("faces",new JSONArray());
        }catch(Exception ignored){return null;}
    }
    private static JSONObject recoverMvInfo(JSONObject save,String title,int version,java.util.function.IntPredicate hasMap) throws Exception {
        JSONObject system=save.getJSONObject("system"),map=save.getJSONObject("map");
        if(version<=0||!"Game_System".equals(system.optString("@"))||!"Game_Map".equals(map.optString("@"))||
            !"Game_Player".equals(save.getJSONObject("player").optString("@"))||system.optInt("_versionId",-1)!=version)return null;
        int id=map.optInt("_mapId",0);
        if(id<=0||id>=10000||!hasMap.test(id))return null;
        long frames=system.optLong("_framesOnSave",-1);
        String playtime="";
        if(frames>=0&&frames<=2_000_000_000L){long secs=frames/60;playtime=String.format(Locale.ROOT,"%02d:%02d:%02d",secs/3600,(secs/60)%60,secs%60);}
        return new JSONObject().put("globalId","RPGMV").put("title",title).put("playtime",playtime)
            .put("timestamp",0).put("characters",new JSONArray()).put("faces",new JSONArray());
    }
    private static String mvEncoded(byte[] raw) throws IOException {
        if(raw==null||raw.length==0||raw.length>MAX_FILE)throw new IOException("Invalid MV save size");
        return StandardCharsets.US_ASCII.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(raw)).toString().trim();
    }
    private static boolean safeJson(Object node,int depth,boolean metadata){
        if(depth>80)return false;
        if(node instanceof JSONObject obj){
            for(var keys=obj.keys();keys.hasNext();){
                String key=keys.next();
                if(key.equals("__proto__")||key.equals("constructor")||key.equals("prototype")||(metadata&&key.equals("@")))return false;
                if(!safeJson(obj.opt(key),depth+1,metadata))return false;
            }
        }else if(node instanceof JSONArray arr){
            for(int i=0;i<arr.length();i++)if(!safeJson(arr.opt(i),depth+1,metadata))return false;
        }
        return true;
    }
    private record MzData(byte[] zip,String json){}
    private static MzData readMz(byte[] raw) throws IOException {
        if(raw==null||raw.length==0||raw.length>MAX_FILE)throw new IOException("Invalid MZ save size");
        try{
            byte[] zip=nativeZip(raw);
            return new MzData(zip,uncompress(zip));
        }catch(IOException notText){
            // Some exporters use raw zlib bytes instead of NW.js's UTF-8 binary string.
            return new MzData(raw,uncompress(raw));
        }
    }
    private static byte[] nativeZip(byte[] raw) throws IOException {
        // MZ 1.x writes pako's binary string as UTF-8 via Node fs.writeFileSync.
        String binary=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString();
        if(binary.isEmpty()||binary.chars().anyMatch(c->c>255))throw new IOException("Invalid MZ binary string");
        return binary.getBytes(StandardCharsets.ISO_8859_1);
    }
    private static String uncompress(byte[] zip) throws IOException {
        try(InputStream data=new InflaterInputStream(new ByteArrayInputStream(zip))){
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(GameSource.readBounded(data,MAX_JSON))).toString();
        }
    }
}
