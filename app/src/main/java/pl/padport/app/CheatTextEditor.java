package pl.padport.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.function.Consumer;

/** Android owns the IME in a separate window; the paused game window never becomes its editor. */
final class CheatTextEditor {
    private final Activity owner;
    private Integer priorMode;
    private AlertDialog dialog;
    record Request(int id,String kind,String label,String value,int max) {
        static Request parse(String payload){
            if(payload==null||payload.length()>16000)return null;
            try {
                var a=new JSONArray(payload);
                if(a.length()!=5||!(a.get(0) instanceof Integer id)||id<=0||!(a.get(1) instanceof String kind)
                    ||!(a.get(2) instanceof String label)||label.length()>120||!(a.get(3) instanceof String value)
                    ||!(a.get(4) instanceof Integer max)||max<1)return null;
                int limit=switch(kind){case "number"->24;case "search"->160;case "preset"->3000;default->0;};
                return max<=limit&&value.length()<=max?new Request(id,kind,label,value,max):null;
            } catch(Exception e){return null;}
        }
        String reply(String text){return new JSONArray().put(id).put(text==null?JSONObject.NULL:text).toString();}
    }
    CheatTextEditor(Activity owner){this.owner=owner;}
    void gameWindow(boolean overlay){
        Window window=owner.getWindow();
        if(overlay&&priorMode==null){
            priorMode=window.getAttributes().softInputMode;
            window.setSoftInputMode((priorMode&~WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST)|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        }else if(!overlay){
            if(dialog!=null){dialog.dismiss();dialog=null;}
            if(priorMode!=null){window.setSoftInputMode(priorMode);priorMode=null;}
        }
    }
    void open(Request request,Consumer<String> result){
        if(dialog!=null||owner.isFinishing()||owner.isDestroyed()){result.accept(request.reply(null));return;}
        EditText field=new EditText(owner);
        boolean preset="preset".equals(request.kind()),numeric="number".equals(request.kind());
        field.setSingleLine(!preset);
        field.setInputType(numeric?(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_SIGNED):
            (InputType.TYPE_CLASS_TEXT|(preset?(InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS):0)));
        field.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI|EditorInfo.IME_FLAG_NO_FULLSCREEN|
            (preset?EditorInfo.IME_ACTION_NONE:EditorInfo.IME_ACTION_DONE));
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(request.max())});
        field.setText(request.value());field.setContentDescription(request.label());
        if(preset){field.setMinLines(2);field.setMaxLines(3);}else field.setSelectAllOnFocus(true);
        FrameLayout frame=new FrameLayout(owner);int horizontal=Ui.dp(owner,22);
        frame.setPadding(horizontal,Ui.dp(owner,3),horizontal,0);
        frame.addView(field,new FrameLayout.LayoutParams(-1,-2));
        String[] accepted={null};
        AlertDialog view=new AlertDialog.Builder(owner).setTitle(request.label()).setView(frame)
            .setNegativeButton(R.string.cancel,null).setPositiveButton(R.string.ok,(d,n)->accepted[0]=field.getText().toString()).create();
        dialog=view;
        view.setOnDismissListener(d->{if(dialog==view)dialog=null;result.accept(request.reply(accepted[0]));});
        field.setOnEditorActionListener((v,action,event)->{
            if(preset||action!=EditorInfo.IME_ACTION_DONE)return false;
            accepted[0]=field.getText().toString();view.dismiss();return true;
        });
        field.requestFocus();
        view.setOnShowListener(d->field.requestFocus());
        Window window=view.getWindow();
        if(window!=null)window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        try{view.show();}catch(WindowManager.BadTokenException e){dialog=null;result.accept(request.reply(null));}
    }
}
