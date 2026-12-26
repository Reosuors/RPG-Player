package pl.padport.app;

import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;
import org.json.JSONObject;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Reading layout for supported visual novels; no RPG Maker keyboard/pad/cheats or native JS interface. */
public final class VisualNovelActivity extends LocalizedActivity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private LinearLayout root,controls;
    private WebView web;
    private GameSource game;
    private RenPyDesktopRunner desktop;
    private boolean renpyLaunch, desktopLaunch, apkLaunch;
    private DialogueSession dialogue;
    private Button translation;
    private boolean ready, resumed, polling, error;
    private int inFlight, pageGeneration;
    private String dialogueState="off";
    private int textZoom=100;
    private String adapter="PadPortTwine";
    private final Runnable tick=this::poll;

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().setStatusBarColor(Ui.BG);getWindow().setNavigationBarColor(Ui.BG);
        root=Ui.column(this);root.setBackgroundColor(Ui.BG);setContentView(root);
        var loading=Ui.text(this,R.string.opening_game,17,Ui.TEXT);loading.setGravity(Gravity.CENTER);
        root.addView(loading,new LinearLayout.LayoutParams(-1,-1));
        String id=getIntent().getStringExtra("game");
        worker.execute(()->{
            try{
                JSONObject record=id==null?null:Library.get(this,id);
                if(!GameEngine.isVisualNovel(record))throw new IOException("Not a supported story entry");
                boolean desktopEntry=GameSource.RENPY_DESKTOP.equals(record.optString("engine"));
                boolean apkEntry=GameSource.RENPY_APK.equals(record.optString("engine"));
                runOnUiThread(()->{desktopLaunch=desktopEntry;apkLaunch=apkEntry;});
                GameSource data=GameSource.restore(this,record);
                if(!data.isVisualNovel())throw new IOException("Story type changed");
                RenPyDesktopRunner runner;
                try{runner=data.isRenPyApk()?RenPyApkSource.reopen(data):data.isRenPyDesktop()?RenPyDesktopRunner.stage(getApplicationContext(),data.desktopSource()):null;}
                catch(IOException e){runOnUiThread(()->{renpyLaunch=data.isRenPy();showFailure();});return;}
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed()){closeRunner(runner);return;}
                    desktop=runner;renpyLaunch=data.isRenPy();open(data);
                });
            }catch(Exception e){runOnUiThread(this::showFailure);}
        });
    }
    @SuppressWarnings("SetJavaScriptEnabled") private void open(GameSource data){
        game=data;adapter=game.isRenPy()?"PadPortRenPy":"PadPortTwine";root.removeAllViews();web=new WebView(this);
        WebSettings settings=web.getSettings();settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setMediaPlaybackRequiresUserGesture(!game.isRenPy());settings.setSupportZoom(false);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        if(!game.isRenPy()){
            textZoom=Math.max(80,Math.min(160,getSharedPreferences("TwinePlayerActivity",MODE_PRIVATE).getInt("zoom",100)));
            settings.setTextZoom(textZoom);
        }
        root.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        controls=new LinearLayout(this);controls.setGravity(Gravity.CENTER);controls.setPadding(dp(4),dp(3),dp(4),dp(3));
        root.addView(controls,new LinearLayout.LayoutParams(-1,-2));
        button(R.string.vn_previous,()->control("previous"));
        button(R.string.vn_next,()->control("next"));
        button(R.string.vn_saves,()->control("saves"));
        translation=button(R.string.vn_translate,this::toggleTranslation);
        button(R.string.app_menu,this::settings);
        for(int i=0;i<controls.getChildCount();i++)controls.getChildAt(i).setEnabled(false);
        dialogue=new DialogueSession(this,game.id,this::state,this::receive);
        StoryWebClient client=new StoryWebClient(game,desktop);
        client.start=()->{
            pageGeneration++;ready=false;dialogue.apply(false);inFlight=0;
        };
        client.ready=()->{
            if(error||isFinishing())return;
            ready=true;for(int i=0;i<controls.getChildCount();i++)controls.getChildAt(i).setEnabled(true);
            dialogue.initial();dialogue.sync();
        };
        client.failed=this::showFailure;
        web.setWebViewClient(client);
        web.loadUrl(client.entry);
    }
    private int dp(int value){return Ui.dp(this,value);}
    private Button button(int label,Runnable action){
        Button button=Ui.button(this,label,action);button.setTextSize(12);button.setMinWidth(0);button.setMinimumWidth(0);
        button.setPadding(dp(3),dp(4),dp(3),dp(4));button.setMaxLines(2);
        var params=new LinearLayout.LayoutParams(0,-2,1);params.setMargins(dp(2),0,dp(2),0);controls.addView(button,params);
        return button;
    }
    private void control(String action){
        if(!ready||web==null)return;
        web.evaluateJavascript("window."+adapter+"?.control("+LocalDialogue.quote(action)+")",value->{
            if(!"true".equals(value)&&!isFinishing()&&!isDestroyed())Toast.makeText(this,R.string.vn_control_unavailable,Toast.LENGTH_SHORT).show();
        });
    }
    private void settings(){
        if(game.isRenPy()){
            CharSequence[] items=game.isRenPyApk()?new CharSequence[]{getText(R.string.vn_apk_keyboard),getText(R.string.vn_exit)}:
                new CharSequence[]{getText(R.string.vn_exit)};
            new AlertDialog.Builder(this).setTitle(R.string.vn_options)
                .setItems(items,(d,n)->{if(game.isRenPyApk()&&n==0)typeInApkGame();else finish();})
                .setNegativeButton(R.string.close,null).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle(R.string.vn_options).setItems(new CharSequence[]{getText(R.string.vn_larger),getText(R.string.vn_smaller),getText(R.string.vn_normal),getText(R.string.vn_exit)},(d,n)->{
                if(n==3){finish();return;}
                textZoom=n==2?100:Math.max(80,Math.min(160,textZoom+(n==0?10:-10)));
                if(web!=null)web.getSettings().setTextZoom(textZoom);
                getSharedPreferences("TwinePlayerActivity",MODE_PRIVATE).edit().putInt("zoom",textZoom).apply();
            }).setNegativeButton(R.string.close,null).show();
    }
    private void typeInApkGame(){
        if(!ready||web==null||game==null||!game.isRenPyApk())return;
        var input=new android.widget.EditText(this);input.setSingleLine(true);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(64)});
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setHint(R.string.vn_apk_keyboard_hint);
        var inset=Ui.column(this);inset.setPadding(dp(20),0,dp(20),0);inset.addView(input);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(R.string.vn_apk_keyboard).setMessage(R.string.vn_apk_keyboard_help)
            .setView(inset).setNegativeButton(R.string.cancel,null).setPositiveButton(R.string.vn_apk_keyboard_send,(d,n)->{
                if(!ready||web==null)return;
                String command=RenPyApkTextInput.command(input.getText().toString());
                if(command!=null)web.evaluateJavascript("window.renpy_exec?.("+LocalDialogue.quote(command)+")?.catch(()=>{})",null);
            }).create();
        dialog.setOnShowListener(d->{input.requestFocus();if(dialog.getWindow()!=null)dialog.getWindow().setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE|android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);});
        dialog.show();
    }
    private void toggleTranslation(){
        if(game==null||!ready)return;
        if(DialogueSettings.enabled(this,game.id)){
            DialogueSettings.set(this,game.id,false);return;
        }
        if(new DialogueModelPack(this).ready()){
            DialogueSettings.set(this,game.id,true);return;
        }
        new AlertDialog.Builder(this).setTitle(R.string.vn_translate)
            .setMessage(getString(R.string.vn_translation_help)+"\n\n"+getString(R.string.dialogue_not_downloaded))
            .setPositiveButton(R.string.dialogue_download,(d,n)->DialogueWorkService.launch(this,false,game.id))
            .setNegativeButton(R.string.cancel,null).show();
    }
    private void state(String state){
        dialogueState=state;
        if(translation!=null)translation.setText("ready".equals(state)?R.string.vn_original:"loading".equals(state)?R.string.vn_loading:R.string.vn_translate);
        if(web!=null&&ready)web.evaluateJavascript("window."+adapter+"?.enable("+"ready".equals(state)+")",null);
        ui.removeCallbacks(tick);schedule();
    }
    private void receive(Integer id,String output){
        if(inFlight!=id)return;
        inFlight=0;
        if(web!=null&&ready)web.evaluateJavascript("window."+adapter+"?.result("+id+","+LocalDialogue.quote(output)+")",null);
        schedule();
    }
    private void schedule(){
        ui.removeCallbacks(tick);
        if(ready&&resumed&&inFlight==0&&!polling&&"ready".equals(dialogueState))ui.postDelayed(tick,350);
    }
    private void poll(){
        if(!ready||!resumed||inFlight!=0||polling||!"ready".equals(dialogueState)||web==null)return;
        int epoch=pageGeneration;polling=true;
        web.evaluateJavascript("window."+adapter+"?.take()",value->{
            polling=false;
            if(epoch==pageGeneration&&ready&&"ready".equals(dialogueState))try{
                JSONObject request=new JSONObject(value);
                int id=request.optInt("id");String text=request.optString("text");
                if(id>0&&id<=0x3fffffff&&!text.trim().isEmpty()&&text.length()<=360){inFlight=id;dialogue.request(id,text);}
            }catch(Exception ignored){/* No linked passage yet or no pending display text. */}
            schedule();
        });
    }
    @Override protected void onResume(){super.onResume();resumed=true;if(web!=null)web.onResume();DialogueWorkService.gameVisible(true);schedule();}
    @Override protected void onPause(){resumed=false;ui.removeCallbacks(tick);if(web!=null)web.onPause();DialogueWorkService.gameVisible(false);super.onPause();}
    @Override public void onBackPressed(){finish();}
    private void showFailure(){
        if(isFinishing()||isDestroyed()||error)return;error=true;ready=false;
        if(dialogue!=null)dialogue.apply(false);
        if(web!=null){root.removeView(web);web.destroy();web=null;}
        new AlertDialog.Builder(this).setTitle(R.string.launch_error).setMessage(apkLaunch?R.string.vn_renpy_apk_failed:desktopLaunch?R.string.vn_renpy_desktop_failed:renpyLaunch?R.string.vn_renpy_open_failed:R.string.vn_open_failed)
            .setPositiveButton(R.string.back,(d,n)->finish()).setOnCancelListener(d->finish()).show();
    }
    private static void closeRunner(RenPyDesktopRunner runner){
        if(runner!=null)try{runner.close();}catch(IOException ignored){}
    }
    @Override protected void onDestroy(){
        resumed=false;ready=false;ui.removeCallbacksAndMessages(null);worker.shutdownNow();
        if(dialogue!=null)dialogue.stop();
        if(web!=null){root.removeView(web);web.destroy();web=null;}
        closeRunner(desktop);desktop=null;
        super.onDestroy();
    }
}
