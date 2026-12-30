package pl.padport.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.graphics.Bitmap;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.os.Bundle;
import android.text.format.Formatter;
import android.util.Log;
import android.view.ViewTreeObserver;
import android.widget.*;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends LocalizedActivity {
    private static final int FOLDER=101,ARTWORK=102,RENPY_APK=103;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private LinearLayout root;
    private boolean scanning;
    private boolean recentOrderChanged, preparing;
    private String artworkGame;
    private int generation,tab,settingsTab;
    private String libraryQuery="";
    private int librarySort;
    private LinearLayout libraryGrid;
    private List<JSONObject> libraryGames=List.of();
    private int libraryWidth=0;
    private final List<GameCard> cards=new ArrayList<>();
    private ViewTreeObserver artworkObserver;
    private final ViewTreeObserver.OnScrollChangedListener artworkScroll=this::loadVisibleArtwork;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Intent intent=getIntent();
        // Some launchers resend MAIN above the existing task (including a running game).
        // Drop that duplicate rather than clearing the game activity underneath it.
        if(!isTaskRoot()&&intent!=null&&Intent.ACTION_MAIN.equals(intent.getAction())&&intent.hasCategory(Intent.CATEGORY_LAUNCHER)){
            finish();return;
        }
        if(state!=null){artworkGame=state.getString("artworkGame");tab=state.getInt("tab");settingsTab=state.getInt("settingsTab");}show();showWorkFrom(intent);
    }
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);showWorkFrom(intent);}
    private void showWorkFrom(Intent intent){if(intent!=null&&"translate.status".equals(intent.getAction()))DialogueWorkUi.showProgress(this);}
    @Override protected void onResume(){
        super.onResume();
        if(recentOrderChanged){recentOrderChanged=false;show();}
        else if(root!=null)root.post(this::loadVisibleArtwork);
    }
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putString("artworkGame",artworkGame);out.putInt("tab",tab);out.putInt("settingsTab",settingsTab);}
    private void show() {
        if(artworkObserver!=null&&artworkObserver.isAlive())artworkObserver.removeOnScrollChangedListener(artworkScroll);
        generation++;for(GameCard card:cards)card.releaseArtwork();cards.clear();
        LauncherShell shell=new LauncherShell(this,tab,this::selectTab);
        root=shell.content;
        List<JSONObject> games=Library.all(this);
        boolean sideSettings=tab==LauncherShell.SETTINGS&&shell.available>=775;
        if(tab==LauncherShell.HOME||sideSettings){
            showHome(games,shell.available-(sideSettings?259:0));
            if(sideSettings)shell.aside(settingsPanel());
        }else if(tab==LauncherShell.LIBRARY){
            libraryHeader(games);
            if(!games.isEmpty())root.addView(searchField(libraryQuery,value->{libraryQuery=value;fillLibrary(games,shell.available);}));
            if(!games.isEmpty())root.addView(Ui.button(this,R.string.dialogue_work_library,()->DialogueWorkUi.prepareLibrary(this)));
            libraryGrid=Ui.column(this);root.addView(libraryGrid,new LinearLayout.LayoutParams(-1,-2));
            libraryGames=games;libraryWidth=shell.available;
            fillLibrary(games,shell.available);
            if(games.isEmpty())root.addView(emptyLibrary());
        }else if(tab==LauncherShell.SETTINGS)root.addView(settingsPanel(),new LinearLayout.LayoutParams(-1,-2));
        else about();
        artworkObserver=root.getViewTreeObserver();artworkObserver.addOnScrollChangedListener(artworkScroll);
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->loadVisibleArtwork());
        root.post(this::loadVisibleArtwork);
    }
    private void selectTab(int page){tab=page;show();}
    @Override public void onBackPressed(){
        if(tab!=LauncherShell.HOME)selectTab(LauncherShell.HOME);else super.onBackPressed();
    }
    private int dp(int value){return Ui.dp(this,value);}
    /** The rounded crown banner at the top of Home, as he draws it. */
    private LinearLayout crownPill(){
        LinearLayout pill=Ui.row(this);pill.setGravity(android.view.Gravity.CENTER_VERTICAL);
        pill.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LTR);
        pill.setPadding(dp(8),0,dp(14),0);
        android.graphics.drawable.GradientDrawable bg=LauncherShell.gradient(this,0xE62A1B4E,0xE61B1230,32);
        bg.setStroke(Math.max(1,dp(1)),0xFF9B6FE0);pill.setBackground(bg);pill.setClipToOutline(true);
        TextView crown=LauncherShell.text(this,"\u265B",22,0xFFFFE6A8);crown.setGravity(android.view.Gravity.CENTER);
        android.graphics.drawable.GradientDrawable ring=LauncherShell.gradient(this,0xFF3A2A5E,0xFF231639,24);
        ring.setStroke(Math.max(1,dp(2)),0xFFD8B45E);crown.setBackground(ring);
        pill.addView(crown,new LinearLayout.LayoutParams(dp(46),dp(46)));
        TextView name=LauncherShell.text(this,getString(R.string.app_name),19,Ui.TEXT);name.setTypeface(Ui.medium());
        name.setGravity(android.view.Gravity.CENTER);
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(0,-2,1);np.setMarginStart(dp(10));pill.addView(name,np);
        pill.addView(LauncherShell.text(this,"\u2726",15,0xFFE9D6FF),new LinearLayout.LayoutParams(-2,-2));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(64));lp.bottomMargin=dp(10);
        pill.setLayoutParams(lp);
        return pill;
    }
    private void showHome(List<JSONObject> games,int width){
        JSONObject last=!games.isEmpty()&&games.get(0).optLong("lastPlayed",0)>0?games.get(0):null;
        root.addView(crownPill(),new LinearLayout.LayoutParams(-1,dp(64)));
        // His banner, drawn exactly as he drew it, with the app title already in the art.
        LinearLayout bannerCard=Ui.column(this);bannerCard.setClipToOutline(true);
        bannerCard.setBackground(LauncherShell.panel(this,0xFF1B1030,12,0xFF8A5CD0));
        ImageView banner=new ImageView(this);banner.setImageResource(R.drawable.home_banner);
        banner.setScaleType(ImageView.ScaleType.CENTER_CROP);banner.setContentDescription(getString(R.string.app_name));
        bannerCard.addView(banner,new LinearLayout.LayoutParams(-1,Math.max(dp(92),Math.round(width*332f/957f))));
        root.addView(continueCard(last,width),new LinearLayout.LayoutParams(-1,-2));
        // One adventure banner only, below the continue card, as in his picture.
        LinearLayout.LayoutParams bannerLp=new LinearLayout.LayoutParams(-1,-2);bannerLp.topMargin=dp(10);bannerLp.bottomMargin=dp(10);
        root.addView(bannerCard,bannerLp);
        heading(R.string.launcher_games,true);
        grid(games,width,true);
        if(games.isEmpty())root.addView(emptyLibrary());
    }
    /** Continue playing: the last game's own artwork, its name, and one play control. */
    private LinearLayout continueCard(JSONObject last,int width){
        LinearLayout card=Ui.row(this);card.setGravity(android.view.Gravity.CENTER_VERTICAL);card.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LTR);
        card.setPadding(dp(8),dp(7),dp(8),dp(7));card.setBackground(LauncherShell.panel(this,0xFF221640,12,0xFF8A5CD0));
        card.setClipToOutline(true);
        android.view.View thumb=new android.view.View(this);thumb.setBackground(LauncherShell.gradient(this,0xFF4B2A85,0xFF2A1748,8));
        card.addView(thumb,new LinearLayout.LayoutParams(dp(Math.min(96,Math.max(64,width/5))),dp(62)));
        LinearLayout text=Ui.column(this);text.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LOCALE);
        text.setPadding(dp(10),0,dp(10),0);
        TextView title=LauncherShell.text(this,getString(R.string.continue_playing),20,Ui.TEXT);title.setTypeface(Ui.medium());title.setMaxLines(1);
        TextView detail=LauncherShell.text(this,last==null?getString(R.string.launcher_none):last.optString("title"),14,0xFFD9C6FF);
        detail.setMaxLines(1);detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(title,new LinearLayout.LayoutParams(-1,-2));text.addView(detail,new LinearLayout.LayoutParams(-1,-2));
        card.addView(text,new LinearLayout.LayoutParams(0,-2,1));
        TextView play=LauncherShell.text(this,"▶",20,Ui.TEXT);play.setGravity(android.view.Gravity.CENTER);play.setTypeface(Ui.medium());
        play.setBackground(LauncherShell.gradient(this,0xFF9A5CE0,0xFF6A34B8,24));
        card.addView(play,new LinearLayout.LayoutParams(dp(44),dp(44)));
        if(last!=null){card.setFocusable(true);card.setClickable(true);card.setForeground(Ui.focusRing(this,dp(12)));
            card.setOnClickListener(v->launchGame(last,GameEngine.player(this,last)));}
        else card.setAlpha(.76f);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(10);card.setLayoutParams(lp);
        return card;
    }
    /** Library search: matches the game title the way the library shows it. */
    private static List<JSONObject> filter(List<JSONObject> games,String query){
        String needle=query==null?"":query.trim().toLowerCase(java.util.Locale.ROOT);
        if(needle.isEmpty())return games;
        List<JSONObject> out=new ArrayList<>();
        for(JSONObject game:games){
            if(game.optString("title").toLowerCase(java.util.Locale.ROOT).contains(needle))out.add(game);
        }
        return out;
    }
    private LinearLayout searchField(String value,java.util.function.Consumer<String> change){
        LinearLayout box=Ui.row(this);box.setGravity(android.view.Gravity.CENTER_VERTICAL);
        box.setPadding(dp(12),0,dp(10),0);box.setMinimumHeight(dp(46));
        box.setBackground(LauncherShell.panel(this,0xFF241A42,14,0xFF7B57C4));
        TextView icon=LauncherShell.text(this,"\u2315",18,0xFFB9A6DE);box.addView(icon,new LinearLayout.LayoutParams(-2,-2));
        EditText field=new EditText(this);field.setText(value);field.setHint(R.string.library_search);
        field.setTextSize(15);field.setTextColor(Ui.TEXT);field.setHintTextColor(Ui.MUTED);
        field.setBackground(null);field.setSingleLine(true);field.setPadding(dp(8),0,dp(4),0);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        field.addTextChangedListener(new android.text.TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            @Override public void onTextChanged(CharSequence s,int a,int b,int c){}
            @Override public void afterTextChanged(android.text.Editable s){change.accept(s.toString());}
        });
        box.addView(field,new LinearLayout.LayoutParams(0,dp(46),1f));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(10);box.setLayoutParams(lp);
        return box;
    }
    /** Library header: emblem, app name, his subtitle, the count pill and the sort chip. */
    private void libraryHeader(List<JSONObject> games){
        LinearLayout card=Ui.row(this);card.setGravity(android.view.Gravity.CENTER_VERTICAL);
        card.setPadding(dp(10),dp(9),dp(10),dp(9));
        card.setBackground(LauncherShell.panel(this,0xE61B1230,14,0xFF8A5CD0));card.setClipToOutline(true);
        TextView emblem=LauncherShell.text(this,"\u25C8",20,0xFFF0DCFF);emblem.setGravity(android.view.Gravity.CENTER);
        emblem.setBackground(LauncherShell.gradient(this,0xFF9A5CE0,0xFF4B2A85,24));
        card.addView(emblem,new LinearLayout.LayoutParams(dp(38),dp(38)));
        LinearLayout names=Ui.column(this);names.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LOCALE);names.setPadding(dp(10),0,dp(10),0);
        TextView name=LauncherShell.text(this,getString(R.string.app_name),18,Ui.TEXT);name.setTypeface(Ui.medium());name.setMaxLines(1);
        TextView sub=LauncherShell.text(this,getString(R.string.library_subtitle),12,0xFFCDB6F5);sub.setMaxLines(1);
        names.addView(name,new LinearLayout.LayoutParams(-1,-2));names.addView(sub,new LinearLayout.LayoutParams(-1,-2));
        card.addView(names,new LinearLayout.LayoutParams(0,-2,1));
        TextView spark=LauncherShell.text(this,"\u2726",16,0xFFE9D6FF);
        card.addView(spark,new LinearLayout.LayoutParams(-2,-2));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(10);root.addView(card,lp);

        LinearLayout line=Ui.row(this);line.setMinimumHeight(dp(44));line.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView title=LauncherShell.text(this,getString(R.string.launcher_games),20,Ui.TEXT);title.setTypeface(Ui.medium());
        line.addView(title,new LinearLayout.LayoutParams(-2,-2));
        if(!games.isEmpty()){
            TextView count=LauncherShell.text(this,getString(R.string.library_count,games.size()),12,0xFFD9C6FF);
            count.setBackground(Ui.surface(this,0xFF2A1D4C,dp(11),true));count.setPadding(dp(8),dp(2),dp(8),dp(2));
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,-2);cp.setMarginStart(dp(8));line.addView(count,cp);
        }
        line.addView(Ui.space(this),new LinearLayout.LayoutParams(0,-2,1));
        Button sort=Ui.button(this,librarySort==0?getString(R.string.library_sort_recent):getString(R.string.library_sort_name),
            ()->{librarySort=librarySort==0?1:0;show();});
        sort.setTextSize(12);sort.setMinWidth(0);sort.setMinimumWidth(0);sort.setMinHeight(dp(36));sort.setMinimumHeight(dp(36));
        sort.setPadding(dp(10),0,dp(10),0);sort.setBackground(Ui.surface(this,0xFF2A1D4C,dp(10),true));
        line.addView(sort,new LinearLayout.LayoutParams(-2,dp(36)));
        root.addView(line,new LinearLayout.LayoutParams(-1,-2));
        android.view.View rule=new android.view.View(this);rule.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,dp(1));rp.bottomMargin=dp(9);root.addView(rule,rp);
    }

    /** Rebuilds only the grid, so typing in the search field never loses focus. */
    private void fillLibrary(List<JSONObject> games,int width){
        if(libraryGrid==null)return;
        libraryGrid.removeAllViews();
        List<JSONObject> shown=filter(games,libraryQuery);
        if(librarySort==1)shown=new ArrayList<>(shown);
        if(librarySort==1)shown.sort((a,b)->a.optString("title").compareToIgnoreCase(b.optString("title")));
        if(shown.isEmpty()&&!games.isEmpty()){
            libraryGrid.addView(Ui.text(this,getString(R.string.library_no_match),14,Ui.MUTED));
            return;
        }
        grid(shown,width,false,libraryGrid);
    }
    private void heading(int label,boolean seeAll){
        LinearLayout line=Ui.row(this);line.setMinimumHeight(dp(44));
        TextView title=LauncherShell.text(this,getString(label),20,Ui.TEXT);title.setTypeface(Ui.medium());
        line.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        if(seeAll){
            Button all=Ui.button(this,getString(R.string.launcher_all),()->selectTab(LauncherShell.LIBRARY));
            all.setTextColor(Ui.MUTED);all.setTextSize(12);all.setMinHeight(dp(44));all.setMinimumHeight(dp(44));
            all.setBackground(Ui.surface(this,0,dp(7),false));all.setPadding(dp(5),0,dp(4),0);all.setMinWidth(0);all.setMinimumWidth(0);
            line.addView(all,new LinearLayout.LayoutParams(-2,dp(44)));
        }
        root.addView(line,new LinearLayout.LayoutParams(-1,-2));
        android.view.View rule=new android.view.View(this);rule.setBackgroundColor(Ui.LINE);
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,dp(1));rp.bottomMargin=dp(9);root.addView(rule,rp);
    }
    private void grid(List<JSONObject> games,int width,boolean home){grid(games,width,home,root);}
    private void grid(List<JSONObject> games,int width,boolean home,LinearLayout container){
        int gap=dp(8),columns=width>=600?3:2;
        int count=home?Math.min(games.size(),Math.max(1,columns-1)):games.size();
        int total=count+1;LinearLayout line=null;
        for(int i=0;i<total;i++){
            int slot=i%columns;
            if(slot==0){line=Ui.row(this);line.setGravity(android.view.Gravity.TOP);line.setBaselineAligned(false);
                LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.bottomMargin=gap;container.addView(line,rp);}
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-2,1);if(slot>0)cp.setMarginStart(gap);
            if(i<count)line.addView(card(games.get(i),GameCard.Style.TILE,width>=540),cp);else{
                int tileWidth=Math.max(70,(width-8*(columns-1))/columns);
                Button add=Ui.button(this,"+\n"+getString(scanning?R.string.indexing:R.string.add_game_short),this::pickSource);
                add.setTextColor(0xFFCEB8F2);add.setTextSize(15);add.setGravity(android.view.Gravity.CENTER);add.setPadding(dp(4),0,dp(4),0);
                add.setBackground(Ui.surface(this,0xFF261D44,dp(8),true));add.setEnabled(!scanning);
                cp.height=dp(Math.round(tileWidth*9f/16f)+64);line.addView(add,cp);
            }
        }
        int rest=total%columns;
        for(int i=rest;rest>0&&i<columns;i++){
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,1,1);cp.setMarginStart(gap);line.addView(Ui.space(this),cp);
        }
    }
    /** His display tab: the 60 Hz cap, a refresh-rate picker, brightness, fullscreen, keep awake. */
    private void displayRows(LinearLayout body){
        rowIcon(body,"\u23F1",DisplayRate.checkbox(this));
        LinearLayout picker=Ui.column(this);picker.setPadding(dp(6),dp(4),dp(6),dp(8));
        picker.addView(LauncherShell.text(this,getString(R.string.display_refresh),13,Ui.MUTED),new LinearLayout.LayoutParams(-1,-2));
        LinearLayout options=Ui.row(this);int[] rates={0,60,90,120};
        for(int i=0;i<rates.length;i++){
            int hz=rates[i];boolean on=DisplayOptions.refresh(this)==hz;
            Button b=Ui.button(this,hz==0?getString(R.string.display_refresh_auto):String.valueOf(hz),
                ()->{DisplayOptions.setRefresh(this,hz);DisplayOptions.apply(this);show();});
            b.setTextSize(13);b.setPadding(dp(2),0,dp(2),0);
            b.setBackground(Ui.surface(this,on?0xFF7146B5:0xFF261D44,dp(6),true));b.setSelected(on);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(40),1);if(i>0)lp.setMarginStart(dp(5));options.addView(b,lp);
        }
        picker.addView(options,new LinearLayout.LayoutParams(-1,-2));
        rowIcon(body,"\u27F3",picker);

        LinearLayout bright=Ui.column(this);bright.setPadding(dp(6),dp(2),dp(6),dp(8));
        int current=DisplayOptions.brightness(this);
        TextView label=LauncherShell.text(this,getString(R.string.display_brightness)+"  "
            +(current==DisplayOptions.AUTO?getString(R.string.display_brightness_auto):Math.round(current*100f/255f)+"%"),13,Ui.MUTED);
        bright.addView(label,new LinearLayout.LayoutParams(-1,-2));
        android.widget.SeekBar bar=new android.widget.SeekBar(this);
        bar.setMax(255);bar.setProgress(current==DisplayOptions.AUTO?128:current);
        bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(android.widget.SeekBar b,int value,boolean fromUser){
                if(!fromUser)return;
                DisplayOptions.setBrightness(MainActivity.this,Math.max(8,value));DisplayOptions.apply(MainActivity.this);
                label.setText(getString(R.string.display_brightness)+"  "+Math.round(Math.max(8,value)*100f/255f)+"%");
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar b){}
            @Override public void onStopTrackingTouch(android.widget.SeekBar b){}
        });
        bright.addView(bar,new LinearLayout.LayoutParams(-1,dp(40)));
        rowIcon(body,"\u2600",bright);

        rowIcon(body,"\u26F6",switchRow(R.string.display_fullscreen,DisplayOptions.fullscreen(this),
            on->{DisplayOptions.setFullscreen(this,on);DisplayOptions.apply(this);}));
        rowIcon(body,"\u26A1",switchRow(R.string.display_keep_awake,DisplayOptions.keepAwake(this),
            on->{DisplayOptions.setKeepAwake(this,on);DisplayOptions.apply(this);}));
    }
    private android.widget.CheckBox switchRow(int label,boolean checked,java.util.function.Consumer<Boolean> change){
        android.widget.CheckBox box=new android.widget.CheckBox(this);box.setText(label);box.setChecked(checked);
        box.setOnCheckedChangeListener((v,on)->change.accept(on));
        return box;
    }
    private LinearLayout settingsPanel(){
        LinearLayout panel=Ui.column(this);panel.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LOCALE);panel.setPadding(dp(8),dp(7),dp(8),dp(12));
        LinearLayout title=Ui.row(this);TextView name=LauncherShell.text(this,"⚙  "+getString(R.string.app_settings_title),19,Ui.TEXT);name.setTypeface(Ui.medium());
        title.addView(name,new LinearLayout.LayoutParams(0,-2,1));Button close=Ui.button(this,"×",()->selectTab(LauncherShell.HOME));
        close.setContentDescription(getString(R.string.close));close.setMinWidth(0);close.setMinimumWidth(0);close.setPadding(0,0,0,0);title.addView(close,new LinearLayout.LayoutParams(dp(44),dp(44)));panel.addView(title);
        int[] labels={R.string.launcher_display,R.string.launcher_controls,R.string.launcher_other};
        LinearLayout tabs=Ui.row(this);panel.addView(tabs,new LinearLayout.LayoutParams(-1,-2));
        for(int i=0;i<labels.length;i++){
            int index=i;Button b=Ui.button(this,labels[i],()->{settingsTab=index;show();});b.setPadding(dp(2),0,dp(2),0);b.setTextSize(12);
            b.setBackground(Ui.surface(this,settingsTab==i?0xFF7146B5:0xFF261D44,dp(6),true));b.setSelected(settingsTab==i);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(44),1);if(i>0)lp.setMarginStart(dp(4));tabs.addView(b,lp);
        }
        LinearLayout body=Ui.column(this);body.setPadding(0,0,0,0);
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,-2);bp.topMargin=dp(8);panel.addView(body,bp);
        if(settingsTab==0)displayRows(body);
        else if(settingsTab==1){
            row(body,VirtualControllerSettings.checkbox(this,ignored->{}));
            row(body,VirtualControllerSettings.transparencyControl(this));
            row(body,Ui.button(this,R.string.controllers_button,()->startActivity(new Intent(this,ControllerActivity.class))));
        }else {
            row(body,Ui.button(this,R.string.dialogue_title,()->DialogueSettings.show(this,null,()->false,ignored->{},()->{})));
            row(body,Ui.button(this,R.string.dialogue_work_library,()->DialogueWorkUi.prepareLibrary(this)));
            row(body,Ui.button(this,R.string.dialogue_work_progress,()->DialogueWorkUi.showProgress(this)));
        }
        return panel;
    }
    /** A settings card with the icon tile his picture shows at the start of each row. */
    private void rowIcon(LinearLayout body,String icon,android.view.View control){
        LinearLayout plate=Ui.row(this);plate.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LOCALE);
        plate.setGravity(android.view.Gravity.CENTER_VERTICAL);plate.setPadding(dp(10),dp(8),dp(10),dp(8));
        plate.setBackground(LauncherShell.panel(this,0xFF241A42,14,0xFF6E4BB0));
        TextView tile=LauncherShell.text(this,icon,17,0xFFE3D2FF);tile.setGravity(android.view.Gravity.CENTER);
        tile.setBackground(Ui.surface(this,0xFF3A2A5E,dp(11),true));
        plate.addView(tile,new LinearLayout.LayoutParams(dp(40),dp(40)));
        if(control.getParent()!=null)((android.view.ViewGroup)control.getParent()).removeView(control);
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-2,1);cp.setMarginStart(dp(10));
        plate.addView(control,cp);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(10);
        body.addView(plate,lp);
    }
    /** One settings card, in the shape of the reference: rounded plate, one control inside. */
    private void row(LinearLayout body,android.view.View control){
        LinearLayout plate=Ui.column(this);plate.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LOCALE);
        plate.setPadding(dp(12),dp(10),dp(12),dp(10));
        plate.setBackground(LauncherShell.panel(this,0xFF241A42,14,0xFF6E4BB0));
        if(control.getParent()!=null)((android.view.ViewGroup)control.getParent()).removeView(control);
        plate.addView(control,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(10);
        body.addView(plate,lp);
    }
    private void about(){
        LinearLayout head=Ui.row(this);head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView mark=LauncherShell.text(this,"\u2726",22,0xFFC9A6FF);mark.setGravity(android.view.Gravity.CENTER);
        head.addView(mark,new LinearLayout.LayoutParams(dp(44),dp(44)));
        LinearLayout names=Ui.column(this);names.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LOCALE);
        TextView name=LauncherShell.text(this,getString(R.string.app_name),20,Ui.TEXT);name.setTypeface(Ui.medium());
        TextView version=LauncherShell.text(this,getString(R.string.about_version,BuildConfig.VERSION_NAME),12,0xFFC9A6FF);
        names.addView(name);names.addView(version);
        head.addView(names,new LinearLayout.LayoutParams(0,-2,1));
        root.addView(head,new LinearLayout.LayoutParams(-1,-2));
        heading(R.string.launcher_about,false);
        // Version card
        LinearLayout plate=aboutPlate();
        LinearLayout line=Ui.row(this);line.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout left=Ui.column(this);left.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LOCALE);
        TextView big=LauncherShell.text(this,getString(R.string.app_name)+" "+BuildConfig.VERSION_NAME,28,Ui.TEXT);big.setTypeface(Ui.medium());
        left.addView(big);
        TextView badge=LauncherShell.text(this,getString(R.string.about_current_version),12,0xFFEAD9FF);
        badge.setBackground(Ui.surface(this,0xFF3A2A5E,dp(10),true));badge.setPadding(dp(8),dp(2),dp(8),dp(2));
        LinearLayout.LayoutParams blp=new LinearLayout.LayoutParams(-2,-2);blp.topMargin=dp(4);left.addView(badge,blp);
        line.addView(left,new LinearLayout.LayoutParams(0,-2,1));
        TextView chip=LauncherShell.text(this,"R2",20,0xFFE9D9FF);chip.setGravity(android.view.Gravity.CENTER);chip.setTypeface(Ui.medium());
        chip.setBackground(LauncherShell.gradient(this,0xFF9A5CE0,0xFF5A2FA8,18));line.addView(chip,new LinearLayout.LayoutParams(dp(64),dp(64)));
        plate.addView(line);
        plate.addView(LauncherShell.text(this,getString(R.string.launcher_about_text),13,Ui.MUTED));
        root.addView(plate,plateParams());
        // Engines card
        LinearLayout engines=aboutPlate();
        engines.addView(LauncherShell.text(this,getString(R.string.launcher_engines),17,Ui.TEXT));
        engines.addView(LauncherShell.text(this,getString(R.string.library_hint),13,Ui.MUTED));
        for(String engine:new String[]{"RPG Maker MV / MZ","RPG Maker XP / VX / VX Ace","RPG Maker 2000 / 2003"})engines.addView(engineRow(engine));
        root.addView(engines,plateParams());
        // Licences card
        LinearLayout licences=aboutPlate();
        licences.addView(LauncherShell.text(this,getString(R.string.launcher_licenses),17,Ui.TEXT));
        for(String entry:new String[]{"RPG Player / PadPort — GPL-3.0-or-later","EasyRPG Player","mkxp-z","GeckoView"})
            licences.addView(LauncherShell.text(this,entry,13,Ui.MUTED));
        root.addView(licences,plateParams());
    }
    private LinearLayout aboutPlate(){
        LinearLayout plate=Ui.column(this);plate.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LOCALE);
        plate.setPadding(dp(14),dp(12),dp(14),dp(12));
        plate.setBackground(LauncherShell.panel(this,0xFF201640,16,0xFF6E4BB0));
        return plate;
    }
    private LinearLayout.LayoutParams plateParams(){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(10);return lp;
    }
    private LinearLayout engineRow(String engine){
        LinearLayout row=Ui.row(this);row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10),dp(9),dp(10),dp(9));row.setBackground(LauncherShell.panel(this,0xFF2A1D4E,12,0xFF5B3F9B));
        TextView tick=LauncherShell.text(this,"\u2713",15,0xFF9BE6A8);row.addView(tick,new LinearLayout.LayoutParams(dp(24),-2));
        TextView name=LauncherShell.text(this,engine,14,Ui.TEXT);
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(0,-2,1);np.setMarginStart(dp(6));np.setMarginEnd(dp(10));row.addView(name,np);
        TextView rtl=LauncherShell.text(this,"RTL",12,0xFFC9A6FF);rtl.setBackground(Ui.surface(this,0xFF3A2A5E,dp(8),true));
        rtl.setPadding(dp(7),dp(1),dp(7),dp(1));row.addView(rtl);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(8);row.setLayoutParams(lp);
        return row;
    }
    private GameCard card(JSONObject game,GameCard.Style style,boolean wide){
        // Engine is read at launch time, so a change in the ⋮ menu applies to the next Play.
        GameCard card=new GameCard(this,game,style,wide,()->launchGame(game,GameEngine.player(this,game)),()->gameOptions(game));
        cards.add(card);return card;
    }
    private LinearLayout emptyLibrary(){
        LinearLayout box=Ui.card(this);
        LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)box.getLayoutParams();p.topMargin=Ui.dp(this,20);
        box.setPadding(Ui.dp(this,20),Ui.dp(this,18),Ui.dp(this,20),Ui.dp(this,20));
        TextView head=Ui.text(this,R.string.tagline,20,Ui.TEXT);head.setTypeface(Ui.medium());box.addView(head);
        box.addView(Ui.text(this,R.string.empty_library,15,Ui.MUTED));
        box.addView(Ui.text(this,R.string.library_hint,13,Ui.META));
        return box;
    }
    private void pickSource(){
        if(scanning)return;
        new AlertDialog.Builder(this).setTitle(R.string.add_game_short)
            .setItems(new CharSequence[]{getText(R.string.vn_add_folder),getText(R.string.vn_add_renpy_apk)},(d,n)->{
                if(n==0){pickFolder();return;}
                Intent choose=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
                choose.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                try{startActivityForResult(choose,RENPY_APK);}catch(ActivityNotFoundException e){error(e);}
            }).setNegativeButton(R.string.cancel,null).show();
    }
    private void pickFolder(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION|Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        startActivityForResult(i,FOLDER);
    }
    private void launchGame(JSONObject game,Class<?> player){
        if(preparing)return;
        if(!DialogueWorkService.libraryRunning()&&DialogueWarmup.shouldRun(this,game)){
            preparing=true;DialogueWarmup.start(this,game,()->{preparing=false;openGame(game,player);});return;
        }
        openGame(game,player);
    }
    private void openGame(JSONObject game,Class<?> player){
        String id=game.optString("id");
        startActivity(new Intent(this,player).putExtra("game",id));
        Library.markPlayed(this,id);
        recentOrderChanged=true;
    }
    private void loadVisibleArtwork(){
        if(isDestroyed())return;
        for(GameCard card:cards){
            if(!card.visible()){card.releaseArtwork();continue;}
            if(card.loading||card.finished)continue;
            card.loading=true;int current=generation;
            worker.execute(()->{
                Bitmap loaded=null;
                try{
                    loaded=ArtworkStore.load(getApplicationContext(),card.game);
                }
                catch(Exception e){Log.w("PadPort","Unable to load artwork: "+card.game.optString("title"),e);}
                Bitmap image=loaded;
                runOnUiThread(()->{
                    card.loading=false;
                    if(!isDestroyed()&&current==generation&&card.visible())card.artwork(image);
                });
            });
        }
    }
    private void gameOptions(JSONObject game){
        LinearLayout settings=Ui.column(this);
        // Only non-empty panels: menuDialog pads the settings area when it has children.
        for(LinearLayout panel:new LinearLayout[]{GameEngine.controls(this,game,this::show),DualScreenOptions.controls(this,game,this::show)})
            if(panel.getChildCount()>0)settings.addView(panel);
        Ui.menuDialog(this,game.optString("title"),
                    new String[]{getString(R.string.refresh_game),getString(R.string.card_artwork),getString(R.string.remove_game)},settings,(d,n)->{
                if(n==0){
                    if(GameSource.RENPY_APK.equals(game.optString("engine")))scanApk(Uri.parse(game.optString("uri")),game,false);
                    else scanOne(null,game);
                }
                else if(n==1)artworkOptions(game);
                else{
                    Library.remove(this,game.optString("id"));
                    if(GameSource.RENPY_APK.equals(game.optString("engine")))releaseUnusedApk(Uri.parse(game.optString("uri")));
                    show();
                    // Native games keep a private copy of their files; saves stay for a later re-add.
                    if(!GameEngine.isWebGame(game))worker.execute(()->{
                        try{new RgssRuntime(getApplicationContext(),game.optString("id"),GameEngine.isClassicGame(game)).deleteGameCopy();}
                        catch(Exception e){Log.w("PadPort","Nie można usunąć kopii gry",e);}
                    });
                }
            }).show();
    }
    private void artworkOptions(JSONObject game){
        new AlertDialog.Builder(this).setTitle(getString(R.string.artwork_title,game.optString("title")))
            .setItems(new String[]{getString(R.string.choose_image),getString(R.string.restore_artwork),getString(R.string.search_steamgriddb),getString(R.string.search_steam)},(d,n)->{
                if(n==0){
                    artworkGame=game.optString("id");
                    Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
                    i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"image/png","image/jpeg","image/webp"});
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivityForResult(i,ARTWORK);
                }else if(n==1){
                    worker.execute(()->{
                        try{ArtworkStore.useAutomatic(getApplicationContext(),game.optString("id"));runOnUiThread(()->{if(!isDestroyed())show();});}
                        catch(Exception e){runOnUiThread(()->{if(!isDestroyed())artworkError(e);});}
                    });
                }else{
                    String base=n==2?"https://www.steamgriddb.com/search/grids":"https://store.steampowered.com/search/";
                    Uri url=Uri.parse(base).buildUpon().appendQueryParameter("term",game.optString("title")).build();
                    try{startActivity(new Intent(Intent.ACTION_VIEW,url));}
                    catch(ActivityNotFoundException e){Toast.makeText(this,R.string.no_browser,Toast.LENGTH_LONG).show();}
                }
            }).show();
    }
    private void artworkError(Exception e){
        new AlertDialog.Builder(this).setTitle(R.string.artwork_error).setMessage(e.getMessage()).setPositiveButton(R.string.ok,null).show();
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==ARTWORK){
            String id=artworkGame;artworkGame=null;
            if(result!=RESULT_OK||data==null||data.getData()==null||id==null||Library.get(this,id)==null)return;
            Uri image=data.getData();
            worker.execute(()->{
                try{ArtworkStore.choose(getApplicationContext(),id,image);runOnUiThread(()->{
                    if(!isDestroyed()){show();Toast.makeText(this,R.string.artwork_saved,Toast.LENGTH_SHORT).show();}
                });}
                catch(Exception e){runOnUiThread(()->{if(!isDestroyed())artworkError(e);});}
            });
            return;
        }
        if(request==RENPY_APK){
            if(scanning||result!=RESULT_OK||data==null||data.getData()==null)return;
            Uri uri=data.getData();
            try{
                if(!"content".equals(uri.getScheme())||(data.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION)==0)
                    throw new SecurityException(getString(R.string.vn_renpy_apk_read));
                boolean already=hasReadGrant(uri);
                getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
                scanApk(uri,null,!already);
            }catch(RuntimeException e){new AlertDialog.Builder(this).setTitle(R.string.launch_error).setMessage(R.string.vn_renpy_apk_read).setPositiveButton(R.string.ok,null).show();}
            return;
        }
        if(request==FOLDER && result==RESULT_OK && data!=null && data.getData()!=null) {
            try {
                Uri uri=data.getData();
                if((data.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION)==0) throw new SecurityException(getString(R.string.folder_permission_missing));
                getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
                scanPicked(uri,(data.getFlags()&Intent.FLAG_GRANT_WRITE_URI_PERMISSION)!=0);
            } catch(Exception e) {error(e);}
        }
    }
    private boolean hasReadGrant(Uri uri){
        return getContentResolver().getPersistedUriPermissions().stream().anyMatch(p->p.getUri().equals(uri)&&p.isReadPermission());
    }
    private void releaseUnusedApk(Uri uri){
        if(Library.all(this).stream().anyMatch(r->uri.toString().equals(r.optString("uri"))))return;
        try{getContentResolver().releasePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(SecurityException ignored){}
    }
    private void scanApk(Uri uri,JSONObject existing,boolean newGrant){
        if(scanning)return;if(tab!=LauncherShell.HOME)tab=LauncherShell.LIBRARY;scanning=true;show();
        worker.execute(()->{
            try{
                GameSource source=RenPyApkSource.select(getApplicationContext(),uri);
                if(existing!=null&&!source.id.equals(existing.optString("id")))throw new java.io.IOException("APK changed");
                JSONObject record=source.metadata();
                runOnUiThread(()->{
                    JSONObject prior=Library.get(this,source.id);Library.put(this,record);
                    if(prior!=null&&!uri.toString().equals(prior.optString("uri")))releaseUnusedApk(Uri.parse(prior.optString("uri")));
                    scanning=false;if(!isDestroyed()){show();Toast.makeText(this,getString(R.string.game_added,source.title),Toast.LENGTH_SHORT).show();}
                });
            }catch(Exception e){runOnUiThread(()->{
                if(newGrant)releaseUnusedApk(uri);
                scanning=false;if(isDestroyed())return;show();
                String reason=e instanceof RenPyApkSource.ImportException?e.getMessage():getString(R.string.vn_renpy_apk_failed);
                new AlertDialog.Builder(this).setTitle(R.string.launch_error).setMessage(reason).setPositiveButton(R.string.ok,null).show();
            });}
        });
    }
    private void scanPicked(Uri uri,boolean mayWrite) {
        if(scanning)return;if(tab!=LauncherShell.HOME)tab=LauncherShell.LIBRARY;scanning=true;show();
        worker.execute(()->{
            try{
                String rootId=DocumentsContract.getTreeDocumentId(uri);
                GameCollection.Result result=new FolderBatch(getApplicationContext(),uri).discover();
                runOnUiThread(()->{
                    if(isDestroyed())return;
                    scanning=false;
                    if(result.hits().size()==1&&result.hits().get(0).document().equals(rootId)){
                        // Only the existing single-game cleanup flow can retain write access.
                        if(mayWrite&&!GameEngine.isVisualNovel(result.hits().get(0).engine()))try{getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_WRITE_URI_PERMISSION);}
                        catch(SecurityException ignored){}
                        scanOne(uri,null);
                    }else{
                        show();offerBatch(uri,result);
                    }
                });
            }catch(Exception e){runOnUiThread(()->{scanning=false;if(!isDestroyed()){show();error(e);}});}
        });
    }
    private HashSet<String> libraryIds(){
        var ids=new HashSet<String>();for(JSONObject record:Library.all(this))ids.add(record.optString("id"));return ids;
    }
    private void offerBatch(Uri uri,GameCollection.Result result){
        var known=libraryIds();var candidates=new ArrayList<GameCollection.Hit>();int existing=0;
        for(var hit:result.hits()){
            if(GameCollection.contains(known,hit)){existing++;continue;}
            known.add(hit.id());if(!hit.alias().isEmpty())known.add(hit.alias());candidates.add(hit);
        }
        var notes=new ArrayList<String>();
        if(existing>0)notes.add(getString(R.string.batch_existing,existing));
        if(result.unreadable()>0)notes.add(getString(R.string.batch_unreadable,result.unreadable()));
        if(result.limited())notes.add(getString(R.string.batch_limit));
        if(candidates.isEmpty()){
            String message=result.hits().isEmpty()?getString(R.string.index_missing):getString(R.string.batch_no_new);
            if(!notes.isEmpty())message+="\n\n"+String.join("\n",notes);
            new AlertDialog.Builder(this).setTitle(R.string.batch_title).setMessage(message).setPositiveButton(R.string.ok,null).show();return;
        }
        if(candidates.stream().anyMatch(h->h.engine().equals("XP")||h.engine().equals("VX")||h.engine().equals("VX Ace")))notes.add(getString(R.string.batch_rgss));
        CharSequence[] labels=new CharSequence[candidates.size()];boolean[] selected=new boolean[candidates.size()];
        for(int i=0;i<candidates.size();i++){
            var hit=candidates.get(i);
            labels[i]=getString(R.string.batch_row,hit.title(),hit.engine(),hit.label());selected[i]=true;
        }
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(R.string.batch_title)
            .setNegativeButton(R.string.cancel,null).setPositiveButton(R.string.batch_add,(d,n)->{
                var chosen=new ArrayList<GameCollection.Hit>();for(int i=0;i<selected.length;i++)if(selected[i])chosen.add(candidates.get(i));
                addBatch(uri,chosen);
            }).create();
        ListView list=new ListView(this);
        list.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
        list.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LOCALE);
        list.setPadding(dp(10),0,dp(10),0);
        final int offset=notes.isEmpty()?0:1;
        if(offset!=0){
            TextView summary=Ui.text(this,String.join("\n",notes),13,Ui.MUTED);
            summary.setPadding(dp(8),dp(8),dp(8),dp(8));list.addHeaderView(summary,null,false);
        }
        list.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_list_item_multiple_choice,labels));
        for(int i=0;i<selected.length;i++)list.setItemChecked(i+offset,true);
        list.setOnItemClickListener((parent,row,pos,id)->{
            int n=pos-offset;if(n<0||n>=selected.length)return;
            selected[n]=list.isItemChecked(pos);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(list.getCheckedItemCount()>0);
        });
        // Give only the list a height. It scrolls independently of the dialog's action row.
        FrameLayout body=new FrameLayout(this);
        int available=getResources().getDisplayMetrics().heightPixels;
        int rowBudget=candidates.size()>=10?dp(540):dp(64*candidates.size()+(offset==0?0:86));
        body.addView(list,new FrameLayout.LayoutParams(-1,Math.max(dp(72),Math.min(rowBudget,available*44/100))));
        dialog.setView(body);dialog.show();
    }
    private void addBatch(Uri uri,List<GameCollection.Hit> choices){
        if(scanning||choices.isEmpty())return;
        scanning=true;show();
        worker.execute(()->{
            var records=new ArrayList<JSONObject>();var failed=new ArrayList<String>();var known=libraryIds();
            int skipped=0;
            for(var hit:choices){
                if(GameCollection.contains(known,hit)){skipped++;continue;}
                try{
                    GameSource source=new GameSource(getApplicationContext(),uri,hit.document());
                    if(!source.id.equals(hit.id()))throw new IllegalStateException("Folder identity changed");
                    source.scan();
                    if(!source.engine.equals(hit.engine())||!source.title.equals(hit.title()))throw new IllegalStateException("Game identity changed");
                    records.add(source.metadata());known.add(hit.id());if(!hit.alias().isEmpty())known.add(hit.alias());
                }catch(Exception e){failed.add(hit.label());}
            }
            int skippedEarly=skipped;
            runOnUiThread(()->{
                int added=Library.addNew(getApplicationContext(),records);
                scanning=false;if(isDestroyed())return;show();
                String status=getString(R.string.batch_result,added,skippedEarly+records.size()-added,failed.size());
                if(!failed.isEmpty())new AlertDialog.Builder(this).setTitle(R.string.batch_title).setMessage(status+"\n\n"+String.join("\n",failed)).setPositiveButton(R.string.ok,null).show();
                else Toast.makeText(this,status,Toast.LENGTH_LONG).show();
            });
        });
    }
    private void scanOne(Uri uri,JSONObject existing) {
        if(scanning)return;if(tab!=LauncherShell.HOME)tab=LauncherShell.LIBRARY;scanning=true;show();
        worker.execute(()->{
            try {
                GameSource source=existing==null?new GameSource(this,uri):GameSource.forRecord(this,existing);
                source.scan();JSONObject record=source.metadata();
                try{ArtworkStore.invalidateAutomatic(getApplicationContext(),source.id);}catch(Exception e){Log.w("PadPort","Unable to refresh thumbnail",e);}
                PcRuntimeFiles.Result pcFiles=!source.isClassic()&&!source.isVisualNovel()&&writable(source.tree)?PcRuntimeFiles.find(source.sizes(),source.isRgss()):null;
                runOnUiThread(()->{
                    if(isDestroyed()) return;
                    scanning=false;
                    if(pcFiles!=null&&pcFiles.worthAsking())offerCleanup(source,record,pcFiles);
                    else continueAdding(source,record);
                });
            } catch(Exception e) {runOnUiThread(()->{scanning=false;if(!isDestroyed()){show();error(e);}});}
        });
    }
    private void continueAdding(GameSource source,JSONObject record){
        Runnable add=()->{Library.put(this,record);show();Toast.makeText(this,getString(R.string.game_added,source.title),Toast.LENGTH_SHORT).show();};
        Runnable offerDual=()->offerDualScreen(record,add);
        // XP/VX/VX Ace run on the experimental native engine: ask once, when the game is added.
        if(source.isRgss()&&Library.get(this,source.id)==null){
            show();
            new AlertDialog.Builder(this).setTitle(R.string.rgss_experimental_title)
                .setMessage(getString(R.string.rgss_experimental_message,source.title,source.engine))
                .setPositiveButton(R.string.rgss_experimental_continue,(d,n)->offerDual.run())
                .setNegativeButton(R.string.cancel,null).setCancelable(false).show();
        }else offerDual.run();
    }
    private boolean writable(Uri uri){
        for(var permission:getContentResolver().getPersistedUriPermissions())
            if(permission.getUri().equals(uri)&&permission.isWritePermission())return true;
        return false;
    }
    /** MV/MZ folders copied from a PC carry the Windows NW.js runtime (often 400+ MB); offer to delete it. */
    private void offerCleanup(GameSource source,JSONObject record,PcRuntimeFiles.Result files){
        show();
        String size=Formatter.formatShortFileSize(this,files.bytes());
        String examples=String.join(", ",PcRuntimeFiles.examples(files.paths(),5));
        new AlertDialog.Builder(this).setTitle(R.string.cleanup_title)
            .setMessage(getString(R.string.cleanup_message,source.title,files.paths().size(),examples,size))
            .setPositiveButton(getString(R.string.cleanup_delete,size),(d,n)->deletePcFiles(source,record,files))
            .setNegativeButton(R.string.cleanup_keep,(d,n)->continueAdding(source,record))
            .setCancelable(false).show();
    }
    private void deletePcFiles(GameSource source,JSONObject record,PcRuntimeFiles.Result files){
        scanning=true;show();
        worker.execute(()->{
            Map<String,Long> before=source.sizes();
            List<String> failed=source.delete(files.paths());
            long freed=0;
            for(String path:files.paths())if(!failed.contains(path))freed+=Math.max(0,before.getOrDefault(path,0L));
            Exception rescan=null;
            try{source.scan();}catch(Exception e){rescan=e;}   // the index must not list deleted files
            Exception error=rescan;long freedBytes=freed;
            runOnUiThread(()->{
                scanning=false;
                if(isDestroyed())return;
                if(error!=null){show();error(error);return;}
                int deleted=files.paths().size()-failed.size();
                if(failed.isEmpty())Toast.makeText(this,getString(R.string.cleanup_done,deleted,Formatter.formatShortFileSize(this,freedBytes)),Toast.LENGTH_LONG).show();
                else Toast.makeText(this,getString(R.string.cleanup_failed,failed.size(),String.join(", ",PcRuntimeFiles.examples(failed,3))),Toast.LENGTH_LONG).show();
                continueAdding(source,record);
            });
        });
    }
    private void error(Exception e) {new AlertDialog.Builder(this).setTitle(R.string.open_game_error).setMessage(e.toString()).setPositiveButton(R.string.ok,null).show();}
    private void offerDualScreen(JSONObject game,Runnable add){
        if(!DualScreenProfile.shouldOffer(game,Library.get(this,game.optString("id"))!=null,SecondaryDisplays.find(this)!=null)){add.run();return;}
        show();
        new AlertDialog.Builder(this).setTitle(R.string.dual_screen_question_title)
            .setMessage(getString(R.string.dual_screen_question,game.optString("title"),DualScreenOptions.description(this,game)))
            .setPositiveButton(R.string.dual_screen_enable,(d,n)->{
                add.run();
                if(!Library.setDualScreen(this,game.optString("id"),true))Toast.makeText(this,R.string.controller_setting_error,Toast.LENGTH_LONG).show();
                show();
            }).setNegativeButton(R.string.dual_screen_not_now,(d,n)->add.run()).setCancelable(false).show();
    }
    @Override protected void onDestroy() {
        if(artworkObserver!=null&&artworkObserver.isAlive())artworkObserver.removeOnScrollChangedListener(artworkScroll);
        worker.shutdown();super.onDestroy();
    }
}
