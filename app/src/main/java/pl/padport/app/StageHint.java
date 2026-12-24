package pl.padport.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONObject;

/** Holds only a short-lived local hint snapshot. No player state is sent over the internet. */
final class StageHint {
    private final Activity activity;
    private final String title;
    private int serial;
    private boolean current,answered;
    private final android.os.Handler timer=new android.os.Handler(android.os.Looper.getMainLooper());
    private JSONObject clue;
    StageHint(Activity activity,String title){this.activity=activity;this.title=title;}
    int begin(){serial=serial>=999_999_998?1:serial+1;current=true;answered=false;clue=null;return serial;}
    void invalidate(){current=false;answered=false;clue=null;}
    void reply(String payload){
        if(!current||answered||payload==null||payload.length()>1500)return;
        try{
            JSONArray result=new JSONArray(payload);
            if(result.length()==2&&result.optInt(0,-1)==serial){clue=result.optJSONObject(1);answered=true;}
        }catch(Exception ignored){}
    }
    void show(){
        int wanted=serial;
        if(answered)showNow();else timer.postDelayed(()->{if(current&&serial==wanted)showNow();},450);
    }
    private void showNow(){
        if(activity.isFinishing()||activity.isDestroyed())return;
        String text=field(clue,"text",220),area=field(clue,"area",100);
        String hint=switch(field(clue,"kind",16)){
            case "instruction"->text.isEmpty()?null:activity.getString(R.string.hint_instruction,text);
            case "hint"->text.isEmpty()?null:activity.getString(R.string.hint_authored,text);
            case "sign"->text.isEmpty()?null:activity.getString(R.string.hint_sign,text);
            case "exit"->activity.getString(R.string.hint_exit);
            default->null;
        };
        if(hint==null)hint=activity.getString(R.string.hint_no_clue);
        String query=field(title,100)+(area.isEmpty()?"":" "+area)+" walkthrough";
        AlertDialog.Builder dialog=new AlertDialog.Builder(activity).setTitle(R.string.hint_title)
            .setMessage(area.isEmpty()?hint:activity.getString(R.string.hint_in_area,area,hint))
            .setPositiveButton(R.string.close,null);
        if(!field(title,100).isEmpty())dialog.setNeutralButton(R.string.hint_web,(d,n)->confirmSearch(query));
        dialog.show();
    }
    private void confirmSearch(String query){
        if(activity.isFinishing()||activity.isDestroyed())return;
        new AlertDialog.Builder(activity).setTitle(R.string.hint_web).setMessage(activity.getString(R.string.hint_web_preview,query))
            .setNegativeButton(R.string.cancel,null).setPositiveButton(R.string.hint_web_open,(d,n)->{
                Uri url=new Uri.Builder().scheme("https").authority("www.google.com").path("/search").appendQueryParameter("q",query).build();
                try{activity.startActivity(new Intent(Intent.ACTION_VIEW,url).addCategory(Intent.CATEGORY_BROWSABLE));}
                catch(android.content.ActivityNotFoundException unavailable){android.widget.Toast.makeText(activity,R.string.hint_no_browser,android.widget.Toast.LENGTH_SHORT).show();}
            }).show();
    }
    private static String field(JSONObject source,String key,int max){return source==null?"":field(source.optString(key,""),max);}
    private static String field(String source,int max){
        if(source==null||source.length()>max||source.codePoints().anyMatch(cp->Character.isISOControl(cp)||cp>=0x202a&&cp<=0x202e||cp>=0x2066&&cp<=0x2069))return "";
        return source.trim();
    }
}
