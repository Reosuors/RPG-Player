package pl.padport.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONException;

/** Only display known engine entries and send bounded primitive IDs back to the current game. */
final class CheatCatalog {
    private final Activity activity;
    private final String title;
    private final Consumer<String> send;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private int serial;
    private int pending;
    private Consumer<Object> receive;
    CheatCatalog(Activity activity,String title,Consumer<String> send){this.activity=activity;this.title=title;this.send=send;}
    void clear(){pending=0;receive=null;}
    private void ask(String type,String verb,int id,int actor,Consumer<Object> callback){
        int seq=serial=serial>=199999?1:serial+1;pending=seq;receive=callback;
        send.accept(new JSONArray().put(seq).put(type).put(verb).put(id).put(actor).toString());
        handler.postDelayed(()->{if(pending==seq){clear();LocalCheats.result(activity,"unavailable");}},2300);
    }
    void reply(String payload){
        if(payload==null||payload.length()>50000||pending==0||activity.isDestroyed()||activity.isFinishing())return;
        try {
            JSONArray data=new JSONArray(payload);
            if(data.getInt(0)!=pending)return;
            Object result=data.get(1);Consumer<Object> callback=receive;clear();callback.accept(result);
        }catch(JSONException ignored){}
    }
    void open(){
        int[] labels={R.string.cheats_recover,R.string.cheats_gold,R.string.cheats_items,R.string.cheats_states};
        String[] names=new String[labels.length];for(int i=0;i<labels.length;i++)names[i]=activity.getString(labels[i]);
        new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.cheats_title_game,title))
            .setItems(names,(d,n)->{
                if(n==0||n==1)confirm(names[n],n==0?"recover":"gold",0,0);
                else if(n==2)items();
                else if(n==3)choose("actor",R.string.cheats_choose_actor,actor->states(actor.id(),actor.name()));
            }).setNegativeButton(R.string.close,null).show();
    }
    private record Entry(int id,String name){}
    private void items(){
        int[] labels={R.string.cheats_items,R.string.cheats_weapons,R.string.cheats_armor};
        String[] names={activity.getString(labels[0]),activity.getString(labels[1]),activity.getString(labels[2])};
        String[] kinds={"item","weapon","armor"};
        new AlertDialog.Builder(activity).setTitle(R.string.cheats_items).setItems(names,(d,n)->
            choose(kinds[n],labels[n],item->confirm(activity.getString(R.string.cheats_grant_item,item.name()),kinds[n],item.id(),0)))
            .setNegativeButton(R.string.cancel,null).show();
    }
    private void states(int actor,String actorName){
        String[] actions={activity.getString(R.string.cheats_add_state),activity.getString(R.string.cheats_remove_state)};
        new AlertDialog.Builder(activity).setTitle(actorName).setItems(actions,(d,n)->
            choose("state",R.string.cheats_states,state->confirm(activity.getString(R.string.cheats_state_for,actions[n],state.name(),actorName),n==0?"add-state":"remove-state",state.id(),actor)))
            .setNegativeButton(R.string.cancel,null).show();
    }
    private void choose(String kind,int heading,Consumer<Entry> onPick){
        ask("list",kind,0,0,data->{
            ArrayList<Entry> entries=new ArrayList<>();
            if(data instanceof JSONArray rows)for(int i=0;i<Math.min(rows.length(),550);i++){
                JSONArray row=rows.optJSONArray(i);if(row==null)continue;
                int id=row.optInt(0);String name=row.optString(1,"");
                if(id<1||id>200000||name.trim().isEmpty()||name.length()>64)continue;
                entries.add(new Entry(id,name.replaceAll("[\\p{Cc}\\u202a-\\u202e\\u2066-\\u2069]","")));
            }
            if(entries.isEmpty()){new AlertDialog.Builder(activity).setTitle(heading).setMessage(R.string.cheats_no_entries).setPositiveButton(R.string.ok,null).show();return;}
            String[] names=entries.stream().map(e->e.name()+"  #"+e.id()).toArray(String[]::new);
            new AlertDialog.Builder(activity).setTitle(heading).setItems(names,(d,n)->onPick.accept(entries.get(n)))
                .setNegativeButton(R.string.cancel,null).show();
        });
    }
    private void confirm(String label,String action,int id,int actor){
        new AlertDialog.Builder(activity).setTitle(label).setMessage(R.string.cheats_warning).setNegativeButton(R.string.cancel,null)
            .setPositiveButton(R.string.cheats_apply,(d,n)->ask("apply",action,id,actor,result->LocalCheats.result(activity,String.valueOf(result)))).show();
    }
}
