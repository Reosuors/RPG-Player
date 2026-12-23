package pl.padport.app;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/** Shared main/RGSS process settings. Classic gamepad remains the default. */
final class ControllerOutputSettings {
    static final class Config {
        boolean keyboard;
        int[] keys=KeyboardMapping.DEFAULT.clone();
    }
    private static File file(Context context){return new File(context.getFilesDir(),"controller-output.json");}
    static Config load(Context context){return read(file(context));}
    private static File gameFile(Context context, String id) {
        if (id == null || !id.matches("[0-9a-f]{24}")) throw new IllegalArgumentException("Invalid game ID");
        return new File(context.getFilesDir(), "controller-output-"+id+".json");
    }
    static Config gameOverride(Context context,String id) {
        return id == null ? null : readOrNull(gameFile(context,id));
    }
    static Config effective(Context context,String id,Config auto) {
        Config override=gameOverride(context,id);
        if (override!=null) return override;
        Config defaultConfig=load(context);
        return (auto!=null && !defaultConfig.keyboard) ? auto : defaultConfig;
    }
    static void gameSave(Context context,String id,Config config) throws IOException {
        if (id==null) save(context,config);
        else if (config==null) Files.deleteIfExists(gameFile(context,id).toPath());
        else write(gameFile(context,id),config);
    }
    static Config detect(String message) {
        if (message==null || message.length()>128) return null;
        try {
            JSONArray parsed=new JSONArray(message);
            if (parsed.length()!=6) return null;
            Config derived=new Config(); derived.keyboard=true;
            derived.keys=new int[17];
            int[] target={0,1,12,13,14,15};
            java.util.Set<Integer> seen=new java.util.HashSet<>();
            for(int i=0;i<target.length;i++) {
                Object raw=parsed.get(i);
                if (!(raw instanceof Integer value)) return null;
                int key=KeyboardMapping.fromWebKey(value);
                if (key==0 || !seen.add(key)) return null;
                derived.keys[target[i]]=key;
            }
            return derived;
        } catch(Exception e) {return null;}
    }
    static Config read(File file) { Config c=readOrNull(file); return c==null?new Config():c; }
    private static Config readOrNull(File file){
        Config config=new Config();
        try{
            JSONObject json=new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
            String mode=json.optString("mode");
            if (!mode.equals("keyboard")&&!mode.equals("gamepad")) return null;
            config.keyboard="keyboard".equals(mode);
            JSONArray keys=json.optJSONArray("keys");
            if(keys!=null&&keys.length()==17)for(int i=0;i<17;i++){
                int key=keys.optInt(i,-1);if(KeyboardMapping.allowed(key))config.keys[i]=key;
            }
        }catch(Exception ignored){return null;}
        return config;
    }
    static void save(Context context,Config config) throws IOException{write(file(context),config);}
    static void write(File file,Config config) throws IOException{
        File tmp=new File(file+".tmp");
        try{
            JSONArray keys=new JSONArray();for(int key:config.keys)keys.put(key);
            JSONObject json=new JSONObject().put("mode",config.keyboard?"keyboard":"gamepad").put("keys",keys);
            Files.write(tmp.toPath(),json.toString().getBytes(StandardCharsets.UTF_8));
            try{Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.REPLACE_EXISTING);}
        }catch(org.json.JSONException e){throw new IOException(e);}
        finally{Files.deleteIfExists(tmp.toPath());}
    }
}
