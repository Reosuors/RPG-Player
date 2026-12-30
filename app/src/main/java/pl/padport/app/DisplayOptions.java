package pl.padport.app;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.Display;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

/**
 * Display preferences from the settings screen: refresh-rate cap, brightness, fullscreen and
 * keep-awake. Everything is a hint to the system window, stored in shared preferences, and
 * applied to every activity so a change shows up in the launcher and in games alike.
 */
final class DisplayOptions {
    static final int AUTO=-1;
    private DisplayOptions(){}

    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("display",0);}
    static int refresh(Context c){return prefs(c).getInt("refresh",0);}          // 0 = system default
    static int brightness(Context c){return prefs(c).getInt("brightness",AUTO);} // -1 = follow system
    static boolean fullscreen(Context c){return prefs(c).getBoolean("fullscreen",false);}
    static boolean keepAwake(Context c){return prefs(c).getBoolean("keepAwake",false);}

    static void setRefresh(Context c,int hz){prefs(c).edit().putInt("refresh",hz).apply();}
    static void setBrightness(Context c,int value){prefs(c).edit().putInt("brightness",value).apply();}
    static void setFullscreen(Context c,boolean on){prefs(c).edit().putBoolean("fullscreen",on).apply();}
    static void setKeepAwake(Context c,boolean on){prefs(c).edit().putBoolean("keepAwake",on).apply();}

    /** Applies the stored display preferences to one activity's window. */
    static void apply(Activity a){
        Window window=a.getWindow();
        if(window==null)return;
        if(fullscreen(a)){
            window.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                |View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                |View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }else{
            window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        }
        if(keepAwake(a))window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowManager.LayoutParams params=window.getAttributes();
        params.screenBrightness=brightness(a)==AUTO?WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE:brightness(a)/255f;
        int modeId=modeFor(window.getWindowManager().getDefaultDisplay(),refresh(a));
        params.preferredDisplayModeId=modeId;
        window.setAttributes(params);
    }

    /** Mode id of a mode at the requested rate and the current resolution, or 0 for the default. */
    static int modeFor(Display display,int hz){
        if(display==null||hz<=0)return 0;
        Display.Mode current=display.getMode();
        for(Display.Mode mode:display.getSupportedModes())
            if(mode.getPhysicalWidth()==current.getPhysicalWidth()&&mode.getPhysicalHeight()==current.getPhysicalHeight()
                &&Math.abs(mode.getRefreshRate()-hz)<=1f)return mode.getModeId();
        return 0;
    }
}
