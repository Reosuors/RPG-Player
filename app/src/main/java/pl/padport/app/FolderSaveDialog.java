package pl.padport.app;

import android.app.Activity;
import android.widget.Toast;
import org.json.JSONObject;

/** Non-blocking notification for the automatic local save copy. */
final class FolderSaveDialog {
    private FolderSaveDialog() {}
    static void result(Activity activity,String raw){
        if(activity.isDestroyed()||activity.isFinishing()||raw.length()>256)return;
        try {
            JSONObject result=new JSONObject(raw);
            int added=result.optInt("added",-1), skipped=result.optInt("skipped",-1);
            if(added>=0&&added<=100&&skipped>=0&&skipped<=100&&(added>0||skipped>0))
                Toast.makeText(activity,activity.getString(R.string.folder_saves_result,added,skipped),Toast.LENGTH_LONG).show();
            else if(result.optBoolean("failed"))
                Toast.makeText(activity,R.string.folder_saves_failed,Toast.LENGTH_LONG).show();
        }catch(Exception ignored){ }
    }
}
