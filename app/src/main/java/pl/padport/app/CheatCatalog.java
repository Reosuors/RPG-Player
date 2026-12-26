package pl.padport.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.text.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import org.json.JSONArray;
import org.json.JSONException;

/** Displays known engine entries and asks for confirmation before sending primitive actions. */
final class CheatCatalog {
    private final Activity activity;
    private final String title;
    private final Consumer<String> send;
    private final boolean expanded;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private int serial,pending;
    private Consumer<Object> receive;
    CheatCatalog(Activity activity,String title,Consumer<String> send){this(activity,title,send,true);}
    CheatCatalog(Activity activity,String title,Consumer<String> send,boolean expanded){this.activity=activity;this.title=title;this.send=send;this.expanded=expanded;}
    void clear(){pending=0;receive=null;}
    private void ask(String type,String verb,int id,int actor,Integer value,Integer expected,Consumer<Object> callback){
        int seq=serial=serial>=199999?1:serial+1;pending=seq;receive=callback;
        JSONArray body=new JSONArray().put(seq).put(type).put(verb).put(id).put(actor);
        if(value!=null)body.put(value);if(expected!=null)body.put(expected);
        send.accept(body.toString());
        handler.postDelayed(()->{if(pending==seq){clear();if(!activity.isDestroyed()&&!activity.isFinishing())LocalCheats.result(activity,"unavailable");}},2300);
    }
    void reply(String payload){
        if(payload==null||payload.length()>50000||pending==0||activity.isDestroyed()||activity.isFinishing())return;
        try {
            JSONArray data=new JSONArray(payload);
            if(data.getInt(0)!=pending)return;
            Object result=data.get(1);Consumer<Object> callback=receive;clear();callback.accept(result);
        }catch(JSONException ignored){}
    }
    private String text(int id){return activity.getString(id);}
    void open(){
        int[] labels=expanded?new int[]{R.string.cheats_recover_mv_mz,R.string.cheats_currency,R.string.cheats_items,R.string.cheats_states,R.string.cheats_progression,R.string.cheats_session_modes,R.string.cheats_advanced}:
            new int[]{R.string.cheats_recover,R.string.cheats_gold,R.string.cheats_items,R.string.cheats_states};
        String[] names=new String[labels.length];for(int i=0;i<labels.length;i++)names[i]=text(labels[i]);
        new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.cheats_title_game,title))
            .setItems(names,(d,n)->{
                if(n==0)confirm(names[n],"recover",0,0,null,null,false);
                else if(n==1&&expanded)number(R.string.cheats_currency,names[n],1000,1,100000,value->
                    confirm(activity.getString(R.string.cheats_add_amount,names[n],value),"gold",0,0,value,null,false));
                else if(n==1)confirm(names[n],"gold",0,0,null,null,false);
                else if(n==2)items();
                else if(n==3)choose("actor",R.string.cheats_choose_actor,actor->states(actor.id(),actor.name()));
                else if(n==4)choose("actor",R.string.cheats_choose_actor,this::progression);
                else if(n==5)modes();
                else if(n==6)advanced();
            }).setNegativeButton(R.string.close,null).show();
    }
    private record Entry(int id,String name,int current){}
    private void items(){
        int[] labels={R.string.cheats_items,R.string.cheats_weapons,R.string.cheats_armor};
        String[] names={text(labels[0]),text(labels[1]),text(labels[2])};
        String[] kinds={"item","weapon","armor"};
        new AlertDialog.Builder(activity).setTitle(R.string.cheats_items).setItems(names,(d,n)->
            choose(kinds[n],labels[n],item->{
                if(!expanded)confirm(activity.getString(R.string.cheats_grant_item,item.name()),kinds[n],item.id(),0,null,null,false);
                else number(R.string.cheats_quantity,item.name(),1,1,99,count->confirm(activity.getString(R.string.cheats_grant_amount,item.name(),count),kinds[n],item.id(),0,count,null,false));
            })).setNegativeButton(R.string.cancel,null).show();
    }
    private void states(int actor,String actorName){
        String[] actions={text(R.string.cheats_add_state),text(R.string.cheats_remove_state)};
        new AlertDialog.Builder(activity).setTitle(actorName).setItems(actions,(d,n)->
            choose("state",R.string.cheats_states,state->confirm(activity.getString(R.string.cheats_state_for,actions[n],state.name(),actorName),n==0?"add-state":"remove-state",state.id(),actor,null,null,false)))
            .setNegativeButton(R.string.cancel,null).show();
    }
    private void progression(Entry actor){
        int[] labels={R.string.cheats_add_level,R.string.cheats_add_exp};
        new AlertDialog.Builder(activity).setTitle(actor.name()).setItems(new String[]{text(labels[0]),text(labels[1])},(d,n)->
            number(labels[n],actor.name(),n==0?1:500,1,n==0?10:1000000,value->
                confirm(activity.getString(R.string.cheats_add_amount,text(labels[n]),value)+"\n"+actor.name(),n==0?"level":"exp",1,actor.id(),value,null,false)))
            .setNegativeButton(R.string.cancel,null).show();
    }
    private void modes(){
        ask("list","modes",0,0,null,null,data->{
            if(!(data instanceof JSONArray current)||current.length()!=3){LocalCheats.result(activity,"unavailable");return;}
            int[] titles={R.string.cheats_battle_guard,R.string.cheats_no_encounters,R.string.cheats_speed};
            String[] verbs={"guard","encounters","speed"};
            String[] options={text(R.string.cheats_mode_off),text(R.string.cheats_mode_on)};
            String[] speed={text(R.string.cheats_speed_normal),"1.25×","1.5×"};
            String[] names=new String[3];
            for(int i=0;i<3;i++){
                int mode=current.optInt(i,-1);String[] values=i==2?speed:options;
                names[i]=text(titles[i])+"  ·  "+(mode>=0&&mode<values.length?values[mode]:text(R.string.cheats_unavailable));
            }
            new AlertDialog.Builder(activity).setTitle(R.string.cheats_session_modes).setItems(names,(d,n)->{
                String[] values=n==2?speed:options;int selected=current.optInt(n,-1);
                if(selected<0||selected>=values.length){LocalCheats.result(activity,"unavailable");return;}
                new AlertDialog.Builder(activity).setTitle(titles[n]).setSingleChoiceItems(values,selected,(pick,value)->{
                    pick.dismiss();confirm(text(titles[n])+": "+values[value],verbs[n],0,0,value,null,true);
                }).setNegativeButton(R.string.cancel,null).show();
            }).setNegativeButton(R.string.close,null).show();
        });
    }
    private void advanced(){
        String[] names={text(R.string.cheats_switches),text(R.string.cheats_variables)};
        new AlertDialog.Builder(activity).setTitle(R.string.cheats_advanced).setMessage(R.string.cheats_advanced_warning)
            .setPositiveButton(R.string.cheats_continue,(d,n)->new AlertDialog.Builder(activity).setTitle(R.string.cheats_advanced)
                .setItems(names,(pick,which)->{
                    int title=which==0?R.string.cheats_switches:R.string.cheats_variables;
                    String kind=which==0?"switch":"variable";
                    choose(kind,title,entry->{
                        if(which==0){
                            int next=entry.current()==0?1:0;
                            String label=activity.getString(R.string.cheats_value_change,entry.name(),text(next==0?R.string.cheats_mode_on:R.string.cheats_mode_off),text(next==0?R.string.cheats_mode_off:R.string.cheats_mode_on));
                            confirm(label,kind,entry.id(),0,next,entry.current(),false);
                        }else number(title,entry.name(),entry.current(),-1000000,1000000,value->
                            confirm(activity.getString(R.string.cheats_value_change,entry.name(),Integer.toString(entry.current()),Integer.toString(value)),kind,entry.id(),0,value,entry.current(),false));
                    });
                }).setNegativeButton(R.string.cancel,null).show())
            .setNegativeButton(R.string.cancel,null).show();
    }
    private void number(int heading,String name,int initial,int min,int max,IntConsumer next){
        LinearLayout box=Ui.column(activity);box.addView(Ui.text(activity,name,15,Ui.TEXT));
        EditText input=new EditText(activity);input.setSingleLine();input.setInputType(InputType.TYPE_CLASS_NUMBER|(min<0?InputType.TYPE_NUMBER_FLAG_SIGNED:0));
        input.setText(Integer.toString(initial));input.selectAll();input.setContentDescription(text(heading));box.addView(input);
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle(heading).setView(Ui.dialogContent(activity,box))
            .setPositiveButton(R.string.cheats_continue,null).setNegativeButton(R.string.cancel,null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view->{
            try{int value=Integer.parseInt(input.getText().toString().trim());if(value<min||value>max)throw new NumberFormatException();dialog.dismiss();next.accept(value);}
            catch(NumberFormatException fail){input.setError(activity.getString(R.string.cheats_enter_range,min,max));}
        });
    }
    private void choose(String kind,int heading,Consumer<Entry> onPick){
        ask("list",kind,0,0,null,null,data->{
            ArrayList<Entry> entries=new ArrayList<>();
            if(data instanceof JSONArray rows)for(int i=0;i<Math.min(rows.length(),550);i++){
                JSONArray row=rows.optJSONArray(i);if(row==null)continue;
                int id=row.optInt(0);String name=row.optString(1,"");
                if(id<1||id>200000||name.trim().isEmpty()||name.length()>64)continue;
                entries.add(new Entry(id,name.replaceAll("[\\p{Cc}\\u202a-\\u202e\\u2066-\\u2069]",""),row.optInt(2,0)));
            }
            if(entries.isEmpty()){new AlertDialog.Builder(activity).setTitle(heading).setMessage(R.string.cheats_no_entries).setPositiveButton(R.string.ok,null).show();return;}
            if(!expanded){
                String[] names=entries.stream().map(e->e.name()+"  #"+e.id()).toArray(String[]::new);
                new AlertDialog.Builder(activity).setTitle(heading).setItems(names,(d,n)->onPick.accept(entries.get(n))).setNegativeButton(R.string.cancel,null).show();return;
            }
            LinearLayout content=Ui.column(activity);EditText search=new EditText(activity);search.setSingleLine();search.setHint(R.string.cheats_search);content.addView(search);
            ListView list=new ListView(activity);list.setNestedScrollingEnabled(true);content.addView(list,new LinearLayout.LayoutParams(-1,Ui.dp(activity,200)));
            ArrayAdapter<String> adapter=new ArrayAdapter<>(activity,android.R.layout.simple_list_item_1,new ArrayList<>());list.setAdapter(adapter);
            ArrayList<Entry> filtered=new ArrayList<>();
            Consumer<String> render=query->{
                filtered.clear();adapter.clear();String q=query.trim().toLowerCase(Locale.ROOT);
                for(Entry entry:entries){
                    String display=entry.name()+"  #"+entry.id();
                    if(!display.toLowerCase(Locale.ROOT).contains(q))continue;
                    if(kind.equals("actor")&&entry.current()>0)display+="  ·  "+activity.getString(R.string.cheats_current_level,entry.current());
                    else if(kind.equals("switch"))display+="  ·  "+text(entry.current()==0?R.string.cheats_mode_off:R.string.cheats_mode_on);
                    else if(kind.equals("variable"))display+="  ·  "+entry.current();
                    filtered.add(entry);adapter.add(display);
                }
            };
            render.accept("");search.addTextChangedListener(new TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after){} public void onTextChanged(CharSequence s,int start,int before,int count){render.accept(s.toString());} public void afterTextChanged(Editable value){}
            });
            AlertDialog dialog=new AlertDialog.Builder(activity).setTitle(heading).setView(Ui.dialogContent(activity,content)).setNegativeButton(R.string.cancel,null).show();
            list.setOnItemClickListener((listView,view,n,id)->{Entry picked=filtered.get(n);dialog.dismiss();onPick.accept(picked);});
        });
    }
    private void confirm(String label,String action,int id,int actor,Integer value,Integer expected,boolean sessionOnly){
        new AlertDialog.Builder(activity).setTitle(label).setMessage(sessionOnly?R.string.cheats_session_warning:
            action.equals("level")||action.equals("exp")?R.string.cheats_level_warning:R.string.cheats_warning).setNegativeButton(R.string.cancel,null)
            .setPositiveButton(R.string.cheats_apply,(d,n)->ask("apply",action,id,actor,value,expected,result->LocalCheats.result(activity,String.valueOf(result)))).show();
    }
}
