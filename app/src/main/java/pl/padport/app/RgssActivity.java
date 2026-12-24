package pl.padport.app;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.system.Os;
import android.util.Log;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;
import org.libsdl.app.SDLActivity;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Native player for RPG Maker XP/VX/VX Ace (mkxp-z). Runs in its own process
 * (":rgss"): the embedded Ruby VM cannot be initialised twice, so the process
 * exits together with the game, while the library process keeps running.
 */
public class RgssActivity extends SDLActivity {
    private static final String TAG = "PadPort-RGSS";
    private static final int EXPORT = 301, IMPORT = 302;
    private static final long MENU_IDLE_MS = 5000;

    /** Read through JNI by libmkxp-z: working directory with the generated mkxp.json. */
    @SuppressWarnings({"unused", "FieldMayBeFinal"})
    private static String GAME_PATH = "/";

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<Integer> held = new TreeSet<>();
    private ControllerHub controllers;
    private RgssRuntime runtime;
    private CheatCatalog cheats;
    private DualScreenSession dualScreen;
    private RgssCompanionBridge companionBridge;
    private static boolean webDataPrepared;
    private String gameId, title = "PadPort";
    private TextView status;
    private Button menuButton;
    private VirtualControllerView virtualControls;
    private QuickTouchToggle quickTouch;
    private AlertDialog menu;
    private boolean prepared, started, guideDown, touching, nativeRunning, restoringBackup;
    private boolean inputSuspended=true;
    private final Runnable hideMenuButton = () -> { if (menuButton != null && menu == null && !touching) menuButton.setVisibility(View.INVISIBLE); };

    protected boolean classicEngine() { return false; }

    // The pinned mkxp-z 1.0.2 release ships SDL 2.32.10 (verified in its ELF).
    @Override protected String expectedSdlVersion() { return "2.32.10"; }

    @Override protected void attachBaseContext(Context base) {
        android.content.res.Configuration config = new android.content.res.Configuration(base.getResources().getConfiguration());
        Locale arabic = Locale.forLanguageTag("ar");
        config.setLocale(arabic);
        config.setLayoutDirection(arabic);
        super.attachBaseContext(base.createConfigurationContext(config));
    }

    @Override protected void onCreate(Bundle state) {
        if(!classicEngine()&&Build.VERSION.SDK_INT>=28&&!webDataPrepared){
            // The library/Look Outside WebView may still be alive in the main process.
            android.webkit.WebView.setDataDirectorySuffix("rgss-companion");webDataPrepared=true;
        }
        try {
            // Controllers go through PadPort's ControllerHub (profiles, learned keys).
            // SDL must not open them again through HIDAPI/USB, or input would be doubled.
            Os.setenv("SDL_JOYSTICK_HIDAPI", "0", true);
        } catch (Exception e) { Log.w(TAG, "Unable to set SDL hints", e); }
        super.onCreate(state);
        if (mBrokenLibraries) return;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        gameId = getIntent().getStringExtra("game");
        controllers = new ControllerHub(this);
        if(gameId!=null&&gameId.matches("[0-9a-f]{24}"))controllers.game(gameId);
        controllers.onChange = this::padChanged;
        controllers.start();

        status = Ui.text(this, R.string.rgss_preparing, 18, Ui.TEXT);
        status.setGravity(Gravity.CENTER);
        status.setBackgroundColor(Ui.BG);
        status.setPadding(Ui.dp(this, 32), 0, Ui.dp(this, 32), 0);
        mLayout.addView(status, new RelativeLayout.LayoutParams(-1, -1));

        virtualControls = new VirtualControllerView(this, controllers);
        virtualControls.setGameId(gameId);
        mLayout.addView(virtualControls, new RelativeLayout.LayoutParams(-1, -1));

        menuButton = Ui.button(this, "⋮", this::openMenu);
        menuButton.setTextSize(24);
        menuButton.setAlpha(.4f);
        menuButton.setFocusable(false);
        menuButton.setContentDescription(getString(R.string.app_menu));
        RelativeLayout.LayoutParams bp = new RelativeLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 48));
        bp.addRule(RelativeLayout.ALIGN_PARENT_TOP);
        bp.addRule(RelativeLayout.ALIGN_PARENT_END);
        bp.setMargins(0, Ui.dp(this, 8), Ui.dp(this, 10), 0);
        mLayout.addView(menuButton, bp);
        quickTouch=new QuickTouchToggle(this,this::refreshVirtualController);
        RelativeLayout.LayoutParams tp=new RelativeLayout.LayoutParams(Ui.dp(this,48),Ui.dp(this,48));
        tp.addRule(RelativeLayout.ALIGN_PARENT_TOP);tp.addRule(RelativeLayout.ALIGN_PARENT_END);
        tp.setMarginEnd(Ui.dp(this,68));tp.topMargin=Ui.dp(this,8);
        mLayout.addView(quickTouch.button,tp);quickTouch.button.setVisibility(View.GONE);
        menuButton.setVisibility(View.INVISIBLE);

        worker.execute(this::prepare);
    }

    private void prepare() {
        try {
            JSONObject metadata = gameId == null ? null : Library.get(this, gameId);
            if (metadata == null) throw new IOException(getString(R.string.game_not_in_library));
            GameSource source = GameSource.restore(this, metadata);
            if (classicEngine() ? !source.isClassic() : !source.isRgss())
                throw new IOException(getString(classicEngine()?R.string.classic_wrong_engine:R.string.rgss_wrong_engine));
            title = source.title;
            runtime = new RgssRuntime(this, gameId, classicEngine());
            long[] last = {0};
            runtime.sync(this, source, (done, total) -> {
                long now = System.currentTimeMillis();
                if (now - last[0] < 250 && done < total) return;
                last[0] = now;
                int percent = total <= 0 ? 100 : (int)(done * 100 / total);
                String text = getString(R.string.rgss_copying, percent, (int)(done >> 20), (int)(total >> 20));
                runOnUiThread(() -> { if (status != null) status.setText(text); });
            });
            try {
                NativeFolderSaves.ImportResult imported=NativeFolderSaves.run(source,runtime.game,runtime.saves);
                if(imported.added()>0)runOnUiThread(()->FolderSaveDialog.result(this,
                    "{\"added\":"+imported.added()+",\"skipped\":"+imported.skipped()+"}"));
            } catch(IOException|SecurityException e) {Log.w(TAG,"Source save folder could not be checked",e);}
            File config = classicEngine()?null:runtime.configure(this, source);
            boolean companion=!classicEngine()&&DualScreenProfile.TO_THE_MOON.equals(DualScreenProfile.identify(source.title,source.engine));
            if(companion)Os.setenv("PADPORT_TTM_COMPANION",new File(runtime.base,"companion").getAbsolutePath(),true);
            if(config!=null){
                Os.setenv("PADPORT_SAVE_DIR", runtime.saves.getAbsolutePath(), true);
                Os.setenv("PADPORT_CHEAT_DIR",runtime.base.getAbsolutePath(),true);
                GAME_PATH = config.getAbsolutePath();
            }
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                mLayout.removeView(status);
                status = null;
                saveSource=source;
                prepared = true;
                if(companion){
                    dualScreen=new DualScreenSession(this,gameId);
                    try{companionBridge=new RgssCompanionBridge(new File(runtime.base,"companion"),dualScreen.channel,dualScreen::snapshot);}
                    catch(IOException e){Log.w(TAG,"Cannot start To the Moon companion",e);dualScreen.close();dualScreen=null;}
                }
                startIfReady();
                showMenuButton();
            });
        } catch (Exception e) {
            Log.e(TAG, "Unable to prepare RGSS game", e);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                new AlertDialog.Builder(this).setTitle(R.string.launch_error)
                    .setMessage(getString(R.string.launch_error_details, e.getMessage() == null ? e.toString() : e.getMessage()))
                    .setPositiveButton(R.string.back, (d, n) -> finish()).setOnCancelListener(d -> finish()).show();
            });
        }
    }

    @Override protected void resumeNativeThread() {
        // SDL can call this from onResume before the private project copy is ready.
        if (!restoringBackup && (!classicEngine() || (prepared && menu == null))) super.resumeNativeThread();
    }

    private void startIfReady() {
        if (prepared && started && menu == null && !restoringBackup) {
            resumeNativeThread();
            nativeRunning = true;
            inputSuspended=!hasWindowFocus();
            controllers.clear(false);
            hideSystemBars();
            refreshVirtualController();
            if(dualScreen!=null)dualScreen.resume();
        }
    }

    /** Status/navigation bars stay hidden whatever window style SDL requests. */
    private final Runnable immersive = () -> {
        Window window = getWindow();
        window.clearFlags(WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN);
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        WindowManager.LayoutParams attributes = window.getAttributes();
        if (Build.VERSION.SDK_INT >= 28 && attributes.layoutInDisplayCutoutMode != WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES) {
            attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(attributes);
        }
        window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    };

    private void hideSystemBars() {
        handler.removeCallbacks(immersive);
        handler.post(immersive);
        // SDL applies its own window style asynchronously; enforce again afterwards.
        handler.postDelayed(immersive, 500);
    }

    @Override public void onSystemUiVisibilityChange(int visibility) {
        super.onSystemUiVisibilityChange(visibility);
        if ((visibility & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0 && menu == null) {
            handler.removeCallbacks(immersive);
            handler.postDelayed(immersive, 1500);
        }
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        hideSystemBars();
        if (controllers != null) controllers.refresh();
        startIfReady();
    }

    @Override protected void onStop() {
        if(dualScreen!=null)dualScreen.pause();
        started = false;
        nativeRunning = false;
        inputSuspended=true;
        if (virtualControls != null) virtualControls.suspend();
        releaseKeys();
        if (controllers != null) controllers.clear(true);
        super.onStop();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String requested = intent.getStringExtra("game");
        if (requested != null && !requested.equals(gameId)) Toast.makeText(this, R.string.rgss_another_game, Toast.LENGTH_LONG).show();
    }

    @Override protected void onDestroy() {
        if(companionBridge!=null)companionBridge.close();
        if(dualScreen!=null)dualScreen.close();
        handler.removeCallbacksAndMessages(null);
        if (virtualControls != null) virtualControls.suspend();
        if (controllers != null) controllers.close();
        worker.shutdownNow();
        super.onDestroy();
        // The Ruby VM inside libmkxp-z cannot be restarted in the same process.
        if (!mBrokenLibraries) System.exit(0);
    }

    // ---- input ------------------------------------------------------------------

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        recoverInput(true);
        if (controllers != null && controllers.key(event)) return true;
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP) openMenu();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        recoverInput(true);
        if (controllers != null && controllers.motion(event)) return true;
        return super.dispatchGenericMotionEvent(event);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN)recoverInput(true);
        boolean handled = super.dispatchTouchEvent(event);
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) { touching = true; showMenuButton(); }
        else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) { touching = false; showMenuButton(); }
        return handled;
    }

    private void recoverInput(boolean deliveredToGame){
        if(inputSuspended&&started&&nativeRunning&&menu==null&&!restoringBackup&&!isFinishing()&&(deliveredToGame||hasWindowFocus())){
            inputSuspended=false;controllers.clear(false);refreshVirtualController();
        }
    }
    private void refreshVirtualController() {
        if (virtualControls != null) {
            virtualControls.reloadLayout();
            boolean focus=nativeRunning&&menu==null&&!inputSuspended;
            boolean show=quickTouch!=null&&quickTouch.show(prepared,VirtualControllerSettings.enabled(this),focus);
            virtualControls.configure(show,focus);
        }
    }

    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) hideSystemBars();
        if (!focus) {
            inputSuspended=true;
            if (virtualControls != null) virtualControls.suspend();
            if (controllers != null) controllers.clear(true);
        } else recoverInput(false);
    }

    private void showMenuButton() {
        handler.removeCallbacks(hideMenuButton);
        if (menuButton == null || !prepared || menu != null || isFinishing()) return;
        menuButton.setVisibility(View.VISIBLE);
        if (!touching) handler.postDelayed(hideMenuButton, MENU_IDLE_MS);
    }

    private void padChanged() {
        boolean guide = (!controllers.keyboardMode() || controllers.keyboardBinding(RgssKeys.GUIDE)==0)
            && controllers.button(RgssKeys.GUIDE) > .5f;
        if (guide && !guideDown) handler.post(this::openMenu);
        guideDown = guide;
        Set<Integer> wanted = !nativeRunning ? Collections.emptySet() : controllers.keyboardMode() ? controllers.keyboardKeys() : RgssKeys.pressed(new RgssKeys.State() {
            public float button(int index) { return controllers.button(index); }
            public float axis(int index) { return controllers.axis(index); }
        });
        for (int key : KeyboardMapping.ordered(held,false)) if (!wanted.contains(key)) { SDLActivity.onNativeKeyUp(key); held.remove(key); }
        for (int key : KeyboardMapping.ordered(wanted,true)) if (held.add(key)) SDLActivity.onNativeKeyDown(key);
    }

    private void releaseKeys() {
        for (int key : KeyboardMapping.ordered(held,false)) if (prepared) SDLActivity.onNativeKeyUp(key);
        held.clear();
    }

    // ---- PadPort menu ---------------------------------------------------------

    private void openSavePicker(){
        GameSource game=saveSource;
        NativeFolderSaves.Engine e=game==null?null:NativeFolderSaves.engine(game);
        SaveSourcePicker.show(this,IMPORT,e==null?null:"."+e.ext);
    }
    private void importSlots(Intent selected,boolean folder){
        GameSource game=saveSource;
        if(game==null)return;
        NativeFolderSaves.Engine e=NativeFolderSaves.engine(game);
        if(e==null)return;
        worker.execute(()->{
            try{
                NativeFolderSaves.Manual batch=NativeFolderSaves.manual(game,SaveSourcePicker.entries(getContentResolver(),selected,folder));
                runOnUiThread(()->SaveSourcePicker.confirmNative(this,batch.slots().size(),batch.rejected(),()->{
                    if(restoringBackup||isFinishing()||isDestroyed())return;
                    restoringBackup=true;
                    if(nativeRunning){pauseNativeThread();nativeRunning=false;}
                    worker.execute(()->{
                        try{
                            NativeFolderSaves.ImportResult merged=NativeFolderSaves.commit(e,batch,runtime.game,runtime.saves);
                            runOnUiThread(()->{if(!isDestroyed())Toast.makeText(this,getString(R.string.folder_saves_result,merged.added(),merged.skipped()),Toast.LENGTH_LONG).show();});
                        }catch(Exception error){error(error);}
                        finally{runOnUiThread(()->{restoringBackup=false;if(!isFinishing()&&!isDestroyed())startIfReady();});}
                    });
                }));
            }catch(Exception error){error(error);}
        });
    }

    private void openMenu() {
        if (menu != null || isFinishing() || !prepared) return;
        inputSuspended=true;
        if(dualScreen!=null)dualScreen.pause();
        releaseKeys();
        controllers.clear(true);
        if (virtualControls != null) virtualControls.suspend();
        if (nativeRunning) { pauseNativeThread(); nativeRunning = false; }
        handler.removeCallbacks(hideMenuButton);
        menuButton.setVisibility(View.INVISIBLE);
        String[] items = {getString(R.string.back_to_game), getString(R.string.export_saves), getString(R.string.import_saves),
            getString(R.string.diagnostics_copy_log), getString(R.string.rgss_exit_game), getString(R.string.customize_touch_controls)};
        LinearLayout settings=Ui.column(this);
        settings.addView(VirtualControllerSettings.checkbox(this,enabled->refreshVirtualController()));
        settings.addView(Ui.button(this,R.string.cheats_title,()->{
            menu.dismiss();
            if(classicEngine())new AlertDialog.Builder(this).setTitle(R.string.cheats_title).setMessage(R.string.cheats_classic_unavailable).setPositiveButton(R.string.ok,null).show();
            else {if(cheats==null)cheats=new CheatCatalog(this,title,this::nativeCheat,false);cheats.open();}
        }));
        settings.addView(DualScreenOptions.controls(this,Library.get(this,gameId),()->{}));
        menu = Ui.menuDialog(this,title,items,settings, (d, n) -> {
            if (n == 1) {
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip").addCategory(Intent.CATEGORY_OPENABLE);
                i.putExtra(Intent.EXTRA_TITLE, "PadPort-" + title.replaceAll("[^\\p{L}\\p{N} ._-]", "_") + "-saves.zip");
                startActivityForResult(i, EXPORT);
            } else if (n == 2) {
                openSavePicker();
            } else if (n == 3) showLog();
            else if (n == 4) finish();
            else if (n == 5) startActivity(new Intent(this,PadLayoutEditorActivity.class).putExtra("game",gameId));
        });
        menu.setOnDismissListener(d -> {
            menu = null;
            if (!isFinishing()) { startIfReady(); showMenuButton(); }
        });
        menu.show();
    }

    private GameSource saveSource;
    private boolean cheatPending;
    private void nativeCheat(String payload){
        if(runtime==null||classicEngine()||payload==null||payload.length()>200||cheatPending)return;
        cheatPending=true;
        worker.execute(()->{
            File request=new File(runtime.base,"cheat-request.txt"),reply=new File(runtime.base,"cheat-reply.txt");
            String data="";
            try {
                reply.delete();
                RgssRuntime.writeAtomic(request,payload.getBytes(StandardCharsets.UTF_8));
                long until=android.os.SystemClock.elapsedRealtime()+2000;
                while(android.os.SystemClock.elapsedRealtime()<until&&!Thread.currentThread().isInterrupted()){
                    if(reply.isFile()){
                        try(InputStream in=new FileInputStream(reply)){
                            data=new String(RgssGame.readAll(in,150000),StandardCharsets.UTF_8);break;
                        }
                    }
                    Thread.sleep(65);
                }
            }catch(Exception ignored){}finally{request.delete();reply.delete();}
            String result=data;
            runOnUiThread(()->{cheatPending=false;if(cheats!=null&&!result.isEmpty())cheats.reply(result);});
        });
    }

    private void showLog() {
        String content;
        try {
            java.lang.Process logcat = new ProcessBuilder("logcat", "-d", "-v", "brief", "--pid=" + Process.myPid()).redirectErrorStream(true).start();
            List<String> lines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(logcat.getInputStream(), StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null; ) {
                    if (line.contains("EGL_emulation") || line.contains("app_time_stats")) continue;
                    lines.add(line);
                    if (lines.size() > 400) lines.remove(0);
                }
            }
            content = String.join("\n", lines);
        } catch (IOException e) { content = e.toString(); }
        String log = content;
        TextView text = Ui.text(this, log, 11, Ui.TEXT);
        text.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(text);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        new AlertDialog.Builder(this).setTitle(R.string.game_diagnostics).setView(scroll).setPositiveButton(R.string.close, null)
            .setNeutralButton(R.string.copy, (d, n) -> ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("PadPort RGSS log", log)))
            .show();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if(request==SaveSourcePicker.FILES||request==SaveSourcePicker.FOLDER){
            if(result==RESULT_OK&&data!=null&&runtime!=null)importSlots(data,request==SaveSourcePicker.FOLDER);
            return;
        }
        if (result != RESULT_OK || data == null || data.getData() == null || runtime == null) return;
        Uri uri = data.getData();
        if (request == EXPORT) worker.execute(() -> {
            try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                if (out == null) throw new IOException(getString(R.string.file_access_error));
                int count = runtime.exportSaves(out);
                runOnUiThread(() -> Toast.makeText(this, getString(R.string.rgss_saves_exported, count), Toast.LENGTH_LONG).show());
            } catch (Exception e) { error(e); }
        });
        else if (request == IMPORT) new AlertDialog.Builder(this).setTitle(R.string.restore_question).setMessage(R.string.rgss_import_details)
            .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.restore, (d, n) -> {
                if (restoringBackup) return;
                restoringBackup = true;
                if (nativeRunning) { pauseNativeThread(); nativeRunning = false; }
                worker.execute(() -> {
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new IOException(getString(R.string.backup_access_error));
                        int count = runtime.importSaves(in);
                        runOnUiThread(() -> Toast.makeText(this, getString(R.string.rgss_saves_imported, count), Toast.LENGTH_LONG).show());
                    } catch (Exception e) { error(e); }
                    finally { runOnUiThread(() -> { restoringBackup = false; if (!isFinishing()) startIfReady(); }); }
                });
            }).show();
    }

    private void error(Exception e) {
        Log.e(TAG, "Save backup failed", e);
        runOnUiThread(() -> {
            if (!isDestroyed()) new AlertDialog.Builder(this).setTitle(R.string.app_name).setMessage(e instanceof NativeSaveRestore.Conflict ? getString(R.string.rgss_import_conflict) : e.toString()).setPositiveButton(R.string.ok, null).show();
        });
    }

    // ---- called from libmkxp-z through JNI -----------------------------------

    @SuppressWarnings("unused") private static String getSystemLanguage() { return Locale.getDefault().toString(); }

    @SuppressWarnings("unused") private static boolean hasVibrator() {
        Vibrator vibrator = (Vibrator)getContext().getSystemService(Context.VIBRATOR_SERVICE);
        return vibrator != null && vibrator.hasVibrator();
    }

    @SuppressWarnings("unused") private static void vibrate(int duration) {
        Vibrator vibrator = (Vibrator)getContext().getSystemService(Context.VIBRATOR_SERVICE);
        if (vibrator != null) vibrator.vibrate(VibrationEffect.createOneShot(Math.max(1, duration), VibrationEffect.DEFAULT_AMPLITUDE));
    }

    @SuppressWarnings("unused") private static void vibrateStop() {
        Vibrator vibrator = (Vibrator)getContext().getSystemService(Context.VIBRATOR_SERVICE);
        if (vibrator != null) vibrator.cancel();
    }

    @SuppressWarnings("unused") private static boolean inMultiWindow(android.app.Activity activity) {
        return activity.isInMultiWindowMode();
    }

    @Override protected String[] getArguments() {
        if(!classicEngine()||runtime==null)return new String[0];
        List<String> args=new ArrayList<>(Arrays.asList("--project-path",runtime.game.getAbsolutePath(),
            "--save-path",runtime.saves.getAbsolutePath(),"--config-path",runtime.base.getAbsolutePath(),
            "--log-file",new File(runtime.base,"easyrpg.log").getAbsolutePath()));
        // The unaccelerated x86 test emulator cannot keep the audio queue fed.
        // This does not change the production APK's audio or performance defaults.
        if(BuildConfig.CLASSIC_X86_TEST) Collections.addAll(args,"--no-audio","--no-vsync","--fps-limit","30");
        return args.toArray(new String[0]);
    }
}
