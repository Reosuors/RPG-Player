package pl.padport.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

final class DialogueWorkUi {
    static void prepareLibrary(Activity activity){
        if(DialogueWorkService.running()){showProgress(activity);return;}
        var plan=DialogueLibraryPlan.from(Library.all(activity));
        AlertDialog.Builder dialog=new AlertDialog.Builder(activity).setTitle(R.string.dialogue_work_library)
            .setNegativeButton(R.string.cancel,null);
        if(plan.games().isEmpty()){
            dialog.setMessage(R.string.dialogue_work_none).setPositiveButton(R.string.ok,null).show();return;
        }
        String message=activity.getString(R.string.dialogue_work_confirm,plan.games().size(),plan.unsupported());
        if(!new DialogueModelPack(activity).ready())message+="\n\n"+activity.getString(R.string.dialogue_not_downloaded);
        dialog.setMessage(message).setPositiveButton(R.string.dialogue_work_start,(d,n)->DialogueWorkService.launch(activity,true,null)).show();
    }
    static void showProgress(Activity activity){
        if(activity.isFinishing()||activity.isDestroyed())return;
        LinearLayout box=Ui.column(activity);
        TextView text=Ui.text(activity,R.string.dialogue_work_starting,14,Ui.TEXT);box.addView(text);
        ProgressBar bar=new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);box.addView(bar);
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle(R.string.dialogue_title).setView(Ui.dialogContent(activity,box))
            .setNegativeButton(R.string.close,null).setNeutralButton(R.string.dialogue_work_stop,(d,n)->DialogueWorkService.cancel(activity)).create();
        dialog.show();
        Handler timer=new Handler(Looper.getMainLooper());
        Runnable refresh=new Runnable(){public void run(){
            if(!dialog.isShowing()||activity.isFinishing()||activity.isDestroyed())return;
            var state=DialogueWorkService.status(activity);boolean running=DialogueWorkService.running();
            text.setText(state.message());bar.setVisibility(running?android.view.View.VISIBLE:android.view.View.GONE);
            bar.setIndeterminate(running&&state.total()==0);
            if(running&&state.total()>0){bar.setMax(state.total());bar.setProgress(state.progress());}
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(running);
            timer.postDelayed(this,375);
        }};
        dialog.setOnDismissListener(d->timer.removeCallbacks(refresh));refresh.run();
    }
}
