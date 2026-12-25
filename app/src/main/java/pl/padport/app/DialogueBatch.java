package pl.padport.app;

import org.json.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/** Extract only stock MV/MZ Show Text commands from their structured event lists. */
final class DialogueBatch {
    static final int MAX_PHRASES=4500, MAX_TIMED=96;
    private static final Pattern TIMED_END=Pattern.compile("(?<!\\\\)\\\\\\^\\s*$");
    private static final Pattern TIMED_SAFE=Pattern.compile("\\\\(?:[NP]\\[\\d{1,4}\\]|C\\[\\d{1,3}\\]|[.|^><])",Pattern.CASE_INSENSITIVE);
    private static final Pattern MV_TIMED_SAFE=Pattern.compile("\\\\(?:[NP]\\[\\d{1,4}\\]|[.|^><])",Pattern.CASE_INSENSITIVE);
    private static final Pattern ESC=Pattern.compile("\\\\(?:[A-Za-z]+(?:\\[[^\\]\\r\\n]{0,128}\\])?|[^\\r\\n])|[\\r\\n\\f\\x1b]");
    // Keep in step with the MV live parser: do not feed nameplates, name tokens or waits to the model.
    private static final Pattern MV_ESC=Pattern.compile("<(?:WordWrap|BR|line break)>|\\\\N(?:[1-5]|C|R)?<(?:[^<>\\\\\\r\\n]+|\\\\[NVP]\\[\\d{1,4}\\])+>|\\\\[NVP]\\[\\d{1,4}\\]|\\\\[.!|^><]|\\r?\\n",Pattern.CASE_INSENSITIVE);
    private static final Pattern MV_INVALID=Pattern.compile("[\\x00-\\x09\\x0b-\\x0d\\x0e-\\x1f\\x7f]");
    private static final Pattern LATIN=Pattern.compile("[a-zA-Z]");
    private static final Pattern ARABIC=Pattern.compile("(?=\\p{L})[\\x{0600}-\\x{06ff}\\x{0750}-\\x{077f}\\x{08a0}-\\x{08ff}]");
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
        collect(path,json,mv,result,choices,null,done);
    }
    static void collect(String path,Object json,boolean mv,Set<String> result,Set<String> choices,Set<String> timed,BooleanSupplier done){
        if(path.equalsIgnoreCase("data/CommonEvents.json")){visit(json,"list",mv,result,choices,timed,done);return;}
        if(path.equalsIgnoreCase("data/Troops.json")){visit(json,"pages",mv,result,choices,timed,done);return;}
        if(json instanceof JSONObject)visit(((JSONObject)json).optJSONArray("events"),"pages",mv,result,choices,timed,done);
    }
    private static void visit(Object data,String method,boolean mv,Set<String> result,Set<String> choices,Set<String> timed,BooleanSupplier done){
        if(!(data instanceof JSONArray))return;JSONArray objects=(JSONArray)data;
        for(int i=0;i<objects.length()&&!done.getAsBoolean()&&result.size()<MAX_PHRASES;i++){
            JSONObject row=objects.optJSONObject(i);if(row==null)continue;
            if(method.equals("pages"))visit(row.optJSONArray("pages"),"list",mv,result,choices,timed,done);
            else list(row.optJSONArray("list"),mv,result,choices,timed,done);
        }
    }
    private static void list(JSONArray commands,boolean mv,Set<String> result,Set<String> choiceNames,Set<String> timed,BooleanSupplier done){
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
            if(code==105&&!mv&&timed!=null){
                // The scroll window has its own drawing path. Only index short plain rows for it.
                List<String> lines=new ArrayList<>();int size=0,count=0;
                while(i+1<commands.length()){
                    JSONObject line=commands.optJSONObject(i+1);
                    if(line==null||line.optInt("code")!=405)break;
                    ++i;count++;if(count>12||size>1600)continue;
                    JSONArray fields=line.optJSONArray("parameters");
                    String value=fields==null?"":fields.optString(0,"");size+=value.length()+1;lines.add(value);
                }
                if(count>0&&count<=12&&size<=1600&&lines.stream().noneMatch(value->MV_INVALID.matcher(value).find()||value.indexOf('\n')>=0||value.indexOf('\\')>=0||value.indexOf('<')>=0||value.indexOf('>')>=0)){
                    for(String line:lines){
                        add(line,result);
                        String phrase=line.trim();
                        if(timed.size()<MAX_TIMED&&result.contains(phrase))timed.add(phrase);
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
            if(block.length()>1600||block.indexOf("\u001b")>=0||(mv&&MV_INVALID.matcher(block).find()))continue;
            String[] split=(mv?MV_ESC:ESC).split(block,-1);if(split.length>17)continue;
            if(mv&&Arrays.stream(split).anyMatch(value->value.indexOf('\\')>=0||value.indexOf('<')>=0||value.indexOf('>')>=0))continue;
            int next=i+1<commands.length()&&commands.optJSONObject(i+1)!=null?commands.optJSONObject(i+1).optInt("code"):0;
            boolean timedStock=false;
            if(timed!=null&&timed.size()<MAX_TIMED&&next!=102&&next!=103&&next!=104&&
                TIMED_END.matcher(block).find()&&!MV_INVALID.matcher(block).find()){
                String prose=(mv?MV_TIMED_SAFE:TIMED_SAFE).matcher(block).replaceAll("");
                timedStock=prose.indexOf('\\')<0&&(!mv||(prose.indexOf('<')<0&&prose.indexOf('>')<0));
            }
            for(String part:split){
                add(part,result);
                if(timedStock&&timed.size()<MAX_TIMED){
                    String phrase=part.trim();
                    if(result.contains(phrase))timed.add(phrase);
                }
            }
        }
    }
    static Set<Integer> nearbyMaps(Object map, BooleanSupplier stop){
        Set<Integer> found=new LinkedHashSet<>();
        if(!(map instanceof JSONObject))return found;
        JSONArray events=((JSONObject)map).optJSONArray("events");if(events==null)return found;
        for(int i=0;i<events.length()&&!stop.getAsBoolean();i++){
            JSONObject event=events.optJSONObject(i);JSONArray pages=event==null?null:event.optJSONArray("pages");if(pages==null)continue;
            for(int n=0;n<pages.length()&&!stop.getAsBoolean();n++){
                JSONObject page=pages.optJSONObject(n);JSONArray list=page==null?null:page.optJSONArray("list");if(list==null)continue;
                for(int k=0;k<list.length()&&!stop.getAsBoolean();k++){
                    JSONObject row=list.optJSONObject(k);if(row==null||row.optInt("code")!=201)continue;
                    JSONArray params=row.optJSONArray("parameters");if(params==null||params.optInt(0,-1)!=0)continue;
                    int target=params.optInt(1,-1);if(target>0&&target<10000)found.add(target);
                    if(found.size()==4)return found;
                }
            }
        }
        return found;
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
