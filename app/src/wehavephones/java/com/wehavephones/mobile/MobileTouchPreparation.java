package com.wehavephones.mobile;

import android.content.Context;
import android.graphics.PointF;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.DisplayCutout;
import com.wehavephones.container.Container;
import com.wehavephones.mobile.addons.install.AddonInstaller;
import com.wehavephones.mobile.addons.required.MobileTouchSetup;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Applies the opt-in to all installed products before any launch, including Battle.net's Play. */
public final class MobileTouchPreparation {
    private MobileTouchPreparation() {}
    public static void prepare(Context context, Container container) throws IOException {
        if (ProcessScanner.findWowProcess() != null) throw new IOException("Close World of Warcraft before changing touch mode");
        byte[] script;
        try (InputStream stream = context.getAssets().open("wehavephones/addons/WeHavePhonesTouch/Touch.lua");
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int length;
            while ((length = stream.read(buffer)) != -1) output.write(buffer, 0, length);
            script = output.toByteArray();
        }
        boolean enabled = WeHavePhonesConfig.isMobileTouchEnabled(context);
        boolean wheel = WeHavePhonesConfig.isMobileTouchWheel(context);
        boolean extraBar = WeHavePhonesConfig.isMobileTouchExtraBar(context);
        float scale = WeHavePhonesConfig.getMobileTouchScale(context);
        PointF wheelPosition = WeHavePhonesConfig.getMobileTouchWheelPosition(context);
        float[] toolbarBottoms = enabled ? toolbarBottoms(context) : null;
        long launch = enabled ? System.currentTimeMillis() : 0;
        synchronized (AddonInstaller.LOCK) {
            for (WowProduct product : WowInstallationScanner.scan(container)) {
                int clientInterface = WowFlavor.interfaceFromVersion(product.getVersion());
                MobileTouchSetup.prepare(product.directory, enabled, scale, wheel, extraBar,
                        wheelPosition == null ? Float.NaN : wheelPosition.x, wheelPosition == null ? Float.NaN : wheelPosition.y, toolbarBottoms, launch,
                        clientInterface > 0 ? clientInterface : product.getFlavor().fallbackInterface, script);
            }
        }
    }

    /** Where the toolbar ends in the game at each interface size, or null when the player moved it. */
    private static float[] toolbarBottoms(Context context) {
        for (int key : new int[]{MobileTouchLayout.ESCAPE, MobileTouchLayout.MAP, MobileTouchLayout.BAGS, MobileTouchLayout.MORE,
                MobileTouchLayout.PLAY, MobileTouchLayout.KEYBOARD, MobileTouchLayout.INSPECT}) {
            if (WeHavePhonesConfig.prefs(context).contains(MobileTouchControlsView.positionKey(key) + "_x")) return null;
        }
        DisplayManager displays = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        Display display = displays != null ? displays.getDisplay(Display.DEFAULT_DISPLAY) : null;
        if (display == null) return null;
        DisplayMetrics metrics = new DisplayMetrics();
        display.getRealMetrics(metrics);
        // The game is always landscape.
        float width = Math.max(metrics.widthPixels, metrics.heightPixels), height = Math.min(metrics.widthPixels, metrics.heightPixels);
        float left = 0, top = 0, right = 0, bottom = 0;
        if (Build.VERSION.SDK_INT >= 29 && metrics.widthPixels >= metrics.heightPixels) {
            DisplayCutout cutout = display.getCutout();
            if (cutout != null) {
                left = cutout.getSafeInsetLeft();
                top = cutout.getSafeInsetTop();
                right = cutout.getSafeInsetRight();
                bottom = cutout.getSafeInsetBottom();
            }
        }
        String[] game = WeHavePhonesConfig.getGameScreenSize(context).split("x");
        float[] bottoms = new float[MobileTouchSetup.SCALES.length];
        for (int i = 0; i < bottoms.length; i++) {
            bottoms[i] = MobileTouchLayout.toolbarBottom(width, height, metrics.density, left, top, right, bottom,
                    Integer.parseInt(game[0]), Integer.parseInt(game[1]), MobileTouchLayout.controlScale(MobileTouchSetup.SCALES[i]));
        }
        return bottoms;
    }
}
