package com.parswow.mobile;

import android.content.Context;
import android.graphics.PointF;
import com.parswow.container.Container;
import com.parswow.mobile.addons.install.AddonInstaller;
import com.parswow.mobile.addons.required.MobileTouchSetup;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Applies the opt-in to all installed products before any launch, including Battle.net's Play. */
public final class MobileTouchPreparation {
    private MobileTouchPreparation() {}
    public static void prepare(Context context, Container container) throws IOException {
        if (ProcessScanner.findWowProcess() != null) throw new IOException("Close World of Warcraft before changing touch mode");
        byte[] script;
        try (InputStream stream = context.getAssets().open("parswow/addons/ParsWowTouch/Touch.lua");
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int length;
            while ((length = stream.read(buffer)) != -1) output.write(buffer, 0, length);
            script = output.toByteArray();
        }
        boolean enabled = ParsWowConfig.isMobileTouchEnabled(context);
        boolean wheel = ParsWowConfig.isMobileTouchWheel(context);
        boolean extraBar = ParsWowConfig.isMobileTouchExtraBar(context);
        float scale = ParsWowConfig.getMobileTouchScale(context);
        PointF wheelPosition = ParsWowConfig.getMobileTouchWheelPosition(context);
        long launch = enabled ? System.currentTimeMillis() : 0;
        synchronized (AddonInstaller.LOCK) {
            for (WowProduct product : WowInstallationScanner.scan(container)) {
                int clientInterface = WowFlavor.interfaceFromVersion(product.getVersion());
                MobileTouchSetup.prepare(product.directory, enabled, scale, wheel, extraBar,
                        wheelPosition == null ? Float.NaN : wheelPosition.x, wheelPosition == null ? Float.NaN : wheelPosition.y, launch,
                        clientInterface > 0 ? clientInterface : product.getFlavor().fallbackInterface, script);
            }
        }
    }
}
