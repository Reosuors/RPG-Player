package pl.padport.app;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.InflaterInputStream;

/** Import only the publisher's native MZ slot and index format, from the picked tree. */
final class FolderSaves {
    private static final int MAX_FILE=512*1024, MAX_JSON=4*1024*1024, MAX_BATCH=450*1024;
    private static final Pattern SLOT=Pattern.compile("file(0|[1-9][0-9]?)\\.rmmzsave",Pattern.CASE_INSENSITIVE);
    private static final List<String> CONTENTS=List.of("system","screen","timer","switches","variables","selfSwitches","actors","party","map","player");
    private FolderSaves() { }

    interface Data {byte[] read(String path,int limit) throws IOException;}
    record Candidate(String title,int found,int rejected,JSONArray slots) {
        JSONObject toJson() throws Exception {return new JSONObject().put("title",title).put("slots",slots);}
    }
    static Candidate scan(GameSource source) {
        return scan(source.engine,source.title,source.prefix,source.entries.keySet(),pathReader(source));
    }
    private static Data pathReader(GameSource source) {
        return (path,limit)->{
            var entry=source.entries.get(path);
            if(entry==null||entry.size()>limit)throw new IOException("Invalid save size");
            try(InputStream in=source.open(path.substring(source.prefix.length()))) {
                return GameSource.readBounded(source.context,in,limit);
            }
        };
    }
    static Candidate scan(String engine,String title,String prefix,Collection<String> paths,Data data){
        JSONArray slots=new JSONArray();
        if(!"MZ".equals(engine))return new Candidate(title,0,0,slots);
        // MZ uses save/ alongside its entrypoint. An imported www/ layout uses www/save/.
        String folder=prefix+"save/";
        Map<Integer,String> entries=new TreeMap<>();
        Set<Integer> duplicates=new HashSet<>();
        String global=null; boolean dupGlobal=false;
        for(String path:paths){
            if(path.length()<=folder.length()||!path.regionMatches(true,0,folder,0,folder.length()))continue;
            String name=path.substring(folder.length());
            if(name.equalsIgnoreCase("global.rmmzsave")){
                if(global!=null)dupGlobal=true;
                global=path;
            }
            var match=SLOT.matcher(name);
            if(match.matches()){
                int slot=Integer.parseInt(match.group(1));
                if(entries.put(slot,path)!=null)duplicates.add(slot);
            }
        }
        if(entries.isEmpty())return new Candidate(title,0,0,slots);
        if(global==null||dupGlobal)return new Candidate(title,entries.size(),entries.size(),slots);
        try{
            JSONArray info=new JSONArray(uncompress(nativeZip(data.read(global,MAX_FILE))));
            int max=MAX_BATCH;
            for(var slot:entries.entrySet()){
                int id=slot.getKey(); JSONObject meta=info.optJSONObject(id);
                if(duplicates.contains(id)||meta==null||!title.equals(meta.optString("title",null))
                    ||meta.toString().length()>16000 || !safeJson(meta,0,true))continue;
                try {
                    byte[] zip=nativeZip(data.read(slot.getValue(),MAX_FILE));
                    if(zip.length>max)continue;
                    JSONObject payload=new JSONObject(uncompress(zip));
                    if(!CONTENTS.stream().allMatch(key->payload.optJSONObject(key)!=null)||!safeJson(payload,0,false))continue;
                    JSONObject accepted=new JSONObject().put("id",id).put("metadata",meta)
                        .put("zip",Base64.getEncoder().encodeToString(zip));
                    int serialized=accepted.toString().getBytes(StandardCharsets.UTF_8).length;
                    if(serialized>max)continue;
                    slots.put(accepted);
                    max-=serialized;
                }catch(Exception|StackOverflowError ignored){/* A broken slot does not block sound saves. */}
            }
        }catch(Exception|StackOverflowError ignored){/* This folder has no matching native index. */}
        return new Candidate(title,entries.size(),entries.size()-slots.length(),slots);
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
