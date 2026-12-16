package pl.padport.app;

import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;

/**
 * Drag-and-resize editor for the on-screen controller. Launched with a "game"
 * extra it edits that game's profile; without it, the shared default layout.
 */
public final class PadLayoutEditorActivity extends LocalizedActivity {
    private String gameId;
    private PadLayoutConfig config;
    private VirtualControllerView pad;
    private String selected;
    private float lastX,lastY;
    private TextView selectedLabel,sizeLabel;
    private SeekBar size;
    private boolean applying;

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,WindowManager.LayoutParams.FLAG_FULLSCREEN);
        gameId=getIntent().getStringExtra("game");
        config=PadLayoutConfig.forEditing(this,gameId);

        FrameLayout root=new FrameLayout(this);
        root.setBackgroundColor(0xFF141314);
        pad=new VirtualControllerView(this,new ControllerHub(this));
        pad.setTouchDelegate(this::onEditTouch);
        pad.setConfigOverride(config);
        pad.configure(true,false);
        root.addView(pad,new FrameLayout.LayoutParams(-1,-1));

        LinearLayout bar=Ui.row(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this,8),Ui.dp(this,4),Ui.dp(this,8),Ui.dp(this,4));
        bar.setBackgroundColor(0xCC1D1C1D);
        // Ui.button is MATCH_PARENT wide for vertical stacks; this bar is
        // horizontal, so each button needs WRAP_CONTENT or it starves the rest.
        Button done=barButton(bar,R.string.pad_editor_done,this::finish);
        Button reset=barButton(bar,R.string.pad_editor_reset,()->{
            config.clear();selected=null;pad.setConfigOverride(config);updatePanel();
            Toast.makeText(this,R.string.pad_editor_reset_done,Toast.LENGTH_SHORT).show();
        });
        Button save=barButton(bar,R.string.pad_editor_save,()->{
            try{
                PadLayoutConfig.save(this,gameId,config);
                Toast.makeText(this,gameId!=null?R.string.pad_editor_saved_game:R.string.pad_editor_saved_default,Toast.LENGTH_SHORT).show();
            }catch(IOException|IllegalArgumentException e){
                Toast.makeText(this,R.string.controller_setting_error,Toast.LENGTH_LONG).show();
            }
        });
        selectedLabel=Ui.text(this,R.string.pad_editor_none,13,Ui.TEXT);
        selectedLabel.setPadding(Ui.dp(this,12),0,0,0);
        bar.addView(selectedLabel,new LinearLayout.LayoutParams(0,-2,1));

        LinearLayout panel=Ui.column(this);
        panel.addView(bar);
        TextView hint=Ui.text(this,gameId!=null?getString(R.string.pad_editor_hint_game):getString(R.string.pad_editor_hint_default),12,Ui.MUTED);
        hint.setPadding(Ui.dp(this,12),Ui.dp(this,2),Ui.dp(this,12),Ui.dp(this,2));
        hint.setBackgroundColor(0x991D1C1D);
        panel.addView(hint);
        LinearLayout sizeRow=Ui.row(this);
        sizeRow.setPadding(Ui.dp(this,8),0,Ui.dp(this,8),0);
        sizeRow.setBackgroundColor(0xCC1D1C1D);
        sizeLabel=Ui.text(this,getString(R.string.pad_editor_size,100),12,Ui.TEXT);
        sizeRow.addView(sizeLabel);
        size=new SeekBar(this);
        size.setMax(200); // 50..250 % (progress+50)
        size.setProgress(50);
        sizeRow.addView(size,new LinearLayout.LayoutParams(0,-2,1));
        panel.addView(sizeRow);
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int progress,boolean fromUser){
                if(applying)return;
                int percent=progress+50;
                sizeLabel.setText(getString(R.string.pad_editor_size,percent));
                if(fromUser&&selected!=null){
                    config.ensure(selected).scale=percent/100f;
                    pad.setConfigOverride(config);
                }
            }
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });

        FrameLayout.LayoutParams panelParams=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);
        root.addView(panel,panelParams);
        setContentView(root);
        updatePanel();
    }

    private Button barButton(LinearLayout bar,int resource,Runnable action){
        Button b=Ui.button(this,resource,action);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);
        p.setMargins(Ui.dp(this,4),Ui.dp(this,4),Ui.dp(this,4),Ui.dp(this,4));
        bar.addView(b,p);
        return b;
    }

    private boolean onEditTouch(MotionEvent event){
        VirtualPadLayout layout=pad.layout();
        if(layout==null)return true;
        int action=event.getActionMasked();
        float x=event.getX(),y=event.getY();
        if(action==MotionEvent.ACTION_DOWN){
            selected=layout.nameAt(x,y);
            lastX=x;lastY=y;
            updatePanel();
        }else if(action==MotionEvent.ACTION_MOVE&&selected!=null){
            float dx=x-lastX,dy=y-lastY;
            if(dx!=0||dy!=0){
                PadLayoutConfig.Element e=config.ensure(selected);
                e.ox+=dx/layout.unit;e.oy+=dy/layout.unit;
                lastX=x;lastY=y;
                pad.setConfigOverride(config);
            }
        }
        return true;
    }
    private void updatePanel(){
        applying=true;
        if(selected==null){
            selectedLabel.setText(R.string.pad_editor_none);
            size.setProgress(50);
        }else{
            selectedLabel.setText(getString(R.string.pad_editor_selected,selected));
            PadLayoutConfig.Element e=config.get(selected);
            int percent=Math.round((e!=null?e.scale:1f)*100);
            size.setProgress(Math.max(0,Math.min(200,percent-50)));
            sizeLabel.setText(getString(R.string.pad_editor_size,percent));
        }
        applying=false;
    }
}
