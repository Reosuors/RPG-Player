package pl.padport.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;
import org.json.JSONObject;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

final class FolderSaveDialog {
    private FolderSaveDialog() { }
    static void preview(Activity activity,Executor worker,GameSource source,Consumer<String> commit){
        worker.execute(()->{
            FolderSaves.Candidate found=FolderSaves.scan(source);
            activity.runOnUiThread(()->{
                if(activity.isDestroyed()||activity.isFinishing())return;
                int compatible=found.slots().length();
                if(compatible==0){
                    show(activity,found.found()==0?R.string.folder_saves_none:R.string.folder_saves_missing_index);
                    return;
                }
                new AlertDialog.Builder(activity).setTitle(R.string.folder_saves_import)
                    .setMessage(activity.getString(R.string.folder_saves_preview,compatible,found.rejected()))
                    .setNegativeButton(R.string.cancel,null)
                    .setPositiveButton(R.string.restore,(d,n)->{
                        try{commit.accept(found.toJson().toString());}
                        catch(Exception ignored){show(activity,R.string.folder_saves_failed);}
                    }).show();
            });
        });
    }
    static boolean result(Activity activity,String raw){
        if(activity.isDestroyed()||activity.isFinishing())return false;
        if(raw.length()<=256)try{
            JSONObject result=new JSONObject(raw);
            int added=result.optInt("added",-1), skipped=result.optInt("skipped",-1);
            if(added>=0&&added<=100&&skipped>=0&&skipped<=100){
                Toast.makeText(activity,activity.getString(R.string.folder_saves_result,added,skipped),Toast.LENGTH_LONG).show();
                return added>0;
            }
        }catch(Exception ignored){ }
        show(activity,R.string.folder_saves_failed);
        return false;
    }
    static void show(Activity activity,int message){
        new AlertDialog.Builder(activity).setTitle(R.string.folder_saves_import).setMessage(message)
            .setPositiveButton(R.string.ok,null).show();
    }
}
