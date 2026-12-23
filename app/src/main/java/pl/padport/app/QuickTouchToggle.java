package pl.padport.app;

import android.app.Activity;
import android.view.View;
import android.widget.ImageButton;

/** Session-only switch. This button is outside the gamepad layer it hides. */
final class QuickTouchToggle {
    final ImageButton button;
    private final Activity activity;
    private boolean hidden;
    QuickTouchToggle(Activity context,Runnable refresh){
        activity=context;
        button=Ui.iconButton(context,R.drawable.ic_gamepad,context.getString(R.string.hide_touch_controls),()->{hidden=!hidden;refresh.run();});
        button.setFocusable(false);button.setAlpha(.76f);
    }
    boolean show(boolean available,boolean preference,boolean focus){
        button.setVisibility(available&&(preference||hidden)?View.VISIBLE:View.GONE);
        button.setEnabled(focus);
        button.setImageResource(hidden?R.drawable.ic_gamepad_hidden:R.drawable.ic_gamepad);
        button.setContentDescription(activity.getString(hidden?R.string.show_touch_controls:R.string.hide_touch_controls));
        return available&&preference&&!hidden;
    }
}
