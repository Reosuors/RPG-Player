package pl.padport.app;

import org.json.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/** Extract only stock MV/MZ Show Text commands from their structured event lists. */
final class DialogueBatch {
    static final int MAX_PHRASES=4500;
    private static final Pattern ESC=Pattern.compile("\\\\(?:[A-Za-z]+(?:\\[[^\\]\\r\\n]{0,128}\\])?|[^\\r\\n])|[\\r\\n\\f\\x1b]");
    private static final Pattern LATIN=Pattern.compile("[a-zA-Z]");
    private static final Pattern ARABIC=Pattern.compile("[\\x{0600}-\\x{06ff}\\x{0750}-\\x{077f}\\x{08a0}-\\x{08ff}]");
    private static final Pattern BAD_OUTPUT=Pattern.compile("[\\\\\\x00-\\x1f\\x7f\\u202a-\\u202e]");
    static String key(String text){
        try {
            byte[] bytes=MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex=new StringBuilder(64);
            for(byte b:bytes){hex.append(Character.forDigit((b>>4)&15,16));hex.append(Character.forDigit(b&15,16));}return hex.toString();
        }catch(java.security.NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    static boolean valid(String value){return value!=null&&value.length()<=1000&&ARABIC.matcher(value).find()&&!BAD_OUTPUT.matcher(value).find();}
    static void collect(String path,Object json,boolean mv,Set<String> result,BooleanSupplier done){
        collect(path,json,mv,result,null,done);
    }
    static void collect(String path,Object json,boolean mv,Set<String> result,Set<String> choices,BooleanSupplier done){
        if(path.equalsIgnoreCase("data/CommonEvents.json")){visit(json,"list",mv,result,choices,done);return;}
        if(path.equalsIgnoreCase("data/Troops.json")){visit(json,"pages",mv,result,choices,done);return;}
        if(json instanceof JSONObject)visit(((JSONObject)json).optJSONArray("events"),"pages",mv,result,choices,done);
    }
    private static void visit(Object data,String method,boolean mv,Set<String> result,Set<String> choices,BooleanSupplier done){
        if(!(data instanceof JSONArray))return;JSONArray objects=(JSONArray)data;
        for(int i=0;i<objects.length()&&!done.getAsBoolean()&&result.size()<MAX_PHRASES;i++){
            JSONObject row=objects.optJSONObject(i);if(row==null)continue;
            if(method.equals("pages"))visit(row.optJSONArray("pages"),"list",mv,result,choices,done);
            else list(row.optJSONArray("list"),mv,result,choices,done);
        }
    }
    private static void list(JSONArray commands,boolean mv,Set<String> result,Set<String> choiceNames,BooleanSupplier done){
        if(commands==null)return;
        for(int i=0;i<commands.length()&&!done.getAsBoolean()&&result.size()<MAX_PHRASES;i++){
            JSONObject row=commands.optJSONObject(i);if(row==null)continue;
            int code=row.optInt("code");
            if(code==102){
                JSONArray params=row.optJSONArray("parameters"),choices=params==null?null:params.optJSONArray(0);
                if(choices!=null&&choices.length()<=8)for(int n=0;n<choices.length();n++){
                    String option=choices.optString(n,"");
                    if(option.indexOf('\\')<0&&option.chars().noneMatch(c->c<32||c==127)){
                        add(option,result);
                        if(choiceNames!=null&&choiceNames.size()<900&&result.contains(option.trim()))choiceNames.add(option.trim());
                    }
                }
                continue;
            }
            if(code!=101)continue;
            // Preserve the actual screen look for programs that render escapes in MV.
            StringBuilder block=new StringBuilder();
            while(i+1<commands.length()){
                JSONObject line=commands.optJSONObject(i+1);if(line==null||line.optInt("code")!=401)break;
                ++i;if(block.length()>1600)continue;
                JSONArray fields=line.optJSONArray("parameters");
                if(fields!=null){if(block.length()>0)block.append('\n');block.append(fields.optString(0,""));}
            }
            if(block.length()>1600||block.indexOf("\u001b")>=0||(mv&&(block.indexOf("\\")>=0||block.indexOf("\f")>=0)))continue;
            String[] split=ESC.split(block,-1);if(split.length>17)continue;
            for(String part:split)add(part,result);
        }
    }
    static void display(String path,Object json,Set<String> result){
        if(path.equalsIgnoreCase("data/System.json")&&json instanceof JSONObject){
            JSONObject system=(JSONObject)json, terms=system.optJSONObject("terms");
            if(terms!=null){
                for(String key:new String[]{"basic","params","commands"})displayArray(terms.optJSONArray(key),result);
                JSONObject messages=terms.optJSONObject("messages");
                if(messages!=null)for(Iterator<String> it=messages.keys();it.hasNext()&&result.size()<1100;)displayText(messages.optString(it.next(),""),result);
            }
            for(String key:new String[]{"equipTypes","skillTypes","weaponTypes","armorTypes","elements"})displayArray(system.optJSONArray(key),result);
            return;
        }
        if(!(json instanceof JSONArray))return;
        JSONArray entries=(JSONArray)json;
        for(int i=1;i<entries.length()&&result.size()<1100;i++) {
            JSONObject entry=entries.optJSONObject(i);if(entry==null)continue;
            for(String key:new String[]{"name","description","message1","message2","message3","message4"})displayText(entry.optString(key,""),result);
        }
    }
    private static void displayArray(JSONArray items,Set<String> result){
        if(items!=null)for(int i=0;i<items.length()&&result.size()<1100;i++)displayText(items.optString(i,""),result);
    }
    private static void displayText(String text,Set<String> result){
        if(result.size()<1100&&text.indexOf('\\')<0&&text.chars().noneMatch(c->c<32&&c!=10&&c!=13||c==127))add(text,result);
    }
    static void add(String raw,Set<String> result){
        String phrase=raw.trim();
        if(result.size()<MAX_PHRASES&&phrase.length()<=360&&LATIN.matcher(phrase).find()&&!ARABIC.matcher(phrase).find())result.add(phrase);
    }
}
