/* SPDX-License-Identifier: GPL-3.0-or-later */
package org.easyrpg.player.player;

import android.content.pm.ActivityInfo;
import android.content.res.AssetManager;
import pl.padport.app.RgssActivity;

/** JNI-facing Android host for the EasyRPG engine. The package name is part of its native ABI. */
public final class EasyRpgPlayerActivity extends RgssActivity {
    @Override protected boolean classicEngine() { return true; }
    @Override protected String expectedSdlVersion() { return "2.32.6"; }
    @Override protected String[] getLibraries() { return new String[]{"easyrpg_sdl2", "easyrpg_android"}; }

    @Override public void setOrientationBis(int w, int h, boolean resizable, String hint) {
        // The engine considers its window resizable and requests full sensor.
        // Keep the launcher's landscape geometry so the touch layout stays put.
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
    }

    // The launcher mirrors the picked SAF tree to private storage first, so the
    // native engine only gets ordinary local paths. No extra file permissions.
    public String getRtpPath() { return ""; }
    public static SafFile getHandleForPath(String path) { return null; }
    public static AssetManager getAssetManager() { return getContext().getAssets(); }
}
