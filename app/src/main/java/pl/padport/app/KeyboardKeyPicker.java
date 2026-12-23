package pl.padport.app;

import android.app.Activity;
import android.app.AlertDialog;
import java.util.function.IntConsumer;

/** Touch-selectable key list. Physical capture, when offered, is optional. */
final class KeyboardKeyPicker {
    private KeyboardKeyPicker() {}
    static String label(Activity activity,int code){
        return code==0?activity.getString(R.string.key_unassigned):KeyboardMapping.label(code);
    }
    static void show(Activity activity,String button,int current,IntConsumer chosen){
        show(activity,button,current,chosen,null);
    }
    static void show(Activity activity,String button,int current,IntConsumer chosen,Runnable capture){
        String[] options=new String[KeyboardMapping.KEYS.size()+1];
        options[0]=label(activity,0);
        int selected=current==0?0:-1;
        for(int i=0;i<KeyboardMapping.KEYS.size();i++){
            var item=KeyboardMapping.KEYS.get(i);options[i+1]=item.label();
            if(item.code()==current)selected=i+1;
        }
        AlertDialog.Builder builder=new AlertDialog.Builder(activity).setTitle(activity.getString(R.string.keyboard_key_for,button))
            .setSingleChoiceItems(options,selected,(dialog,i)->{
                dialog.dismiss();chosen.accept(i==0?0:KeyboardMapping.KEYS.get(i-1).code());
            }).setNegativeButton(R.string.cancel,null);
        if(capture!=null)builder.setNeutralButton(R.string.keyboard_capture_key,(d,n)->capture.run());
        builder.show();
    }
}
