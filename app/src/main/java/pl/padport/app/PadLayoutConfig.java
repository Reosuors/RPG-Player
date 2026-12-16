package pl.padport.app;

import android.content.Context;
import org.json.JSONObject;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Custom on-screen controller layout: per element a position offset (in
 * layout-unit multiples, so it survives rotation and screen sizes) and a scale.
 * Stored per game as padlayout-<id>.json; the shared default is
 * padlayout-default.json. A game without its own file uses the default.
 */
final class PadLayoutConfig {
    static final class Element {
        float ox,oy,scale;
        Element(float ox,float oy,float scale){this.ox=ox;this.oy=oy;this.scale=scale;}
    }
    final Map<String,Element> elements=new HashMap<>();

    Element get(String name){return elements.get(name);}
    Element ensure(String name){
        Element e=elements.get(name);
        if(e==null){e=new Element(0,0,1f);elements.put(name,e);}
        return e;
    }
    void clear(){elements.clear();}

    private static File file(Context context,String gameId){
        if(gameId==null)return new File(context.getFilesDir(),"padlayout-default.json");
        if(!gameId.matches("[0-9a-f]{24}"))throw new IllegalArgumentException("Invalid game id");
        return new File(context.getFilesDir(),"padlayout-"+gameId+".json");
    }
    /** Effective layout for a game: its own profile, else the default profile, else built-in. */
    static PadLayoutConfig load(Context context,String gameId){
        PadLayoutConfig config=null;
        try{config=read(file(context,gameId));}catch(IllegalArgumentException e){config=null;}
        if(config==null&&gameId!=null)config=read(file(context,null));
        return config!=null?config:new PadLayoutConfig();
    }
    /** Profile the editor starts from: the game's own if it exists, else what it currently uses. */
    static PadLayoutConfig forEditing(Context context,String gameId){
        PadLayoutConfig own=null;
        try{own=read(file(context,gameId));}catch(IllegalArgumentException e){own=null;}
        return own!=null?own:load(context,gameId);
    }
    private static PadLayoutConfig read(File file){
        try{
            JSONObject obj=new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
            PadLayoutConfig config=new PadLayoutConfig();
            Iterator<String> keys=obj.keys();
            while(keys.hasNext()){
                String name=keys.next();
                JSONObject e=obj.getJSONObject(name);
                config.elements.put(name,new Element((float)e.optDouble("ox"),(float)e.optDouble("oy"),(float)e.optDouble("scale",1)));
            }
            return config;
        }catch(Exception e){return null;}
    }
    static void save(Context context,String gameId,PadLayoutConfig config) throws IOException {
        JSONObject obj=new JSONObject();
        for(Map.Entry<String,Element> entry:config.elements.entrySet()){
            Element v=entry.getValue();
            JSONObject e=new JSONObject();
            try{
                e.put("ox",(double)v.ox);e.put("oy",(double)v.oy);e.put("scale",(double)v.scale);
                obj.put(entry.getKey(),e);
            }catch(org.json.JSONException ignored){}
        }
        File target=file(context,gameId);
        Path tmp=new File(target+".tmp").toPath();
        try{
            Files.write(tmp,obj.toString().getBytes(StandardCharsets.UTF_8));
            Files.move(tmp,target.toPath(),StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(tmp);}
    }
    static void reset(Context context,String gameId){
        try{file(context,gameId).delete();}catch(IllegalArgumentException ignored){}
    }
}
