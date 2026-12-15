package com.parswow.mobile.security;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import android.os.Debug;

import com.parswow.BuildConfig;

import java.io.BufferedReader;
import java.io.FileReader;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * Cheap checks that the app itself was not repackaged or attached to a debugger. They cannot stop a
 * determined attacker who patches the APK, but they stop casual re-signing and debugging.
 */
public final class AppIntegrity {
    /**
     * SHA-256 of YOUR release signing certificate (hex, colons optional). When set, a build signed with any other key
     * refuses to run. Get it with: {@code apksigner verify --print-certs app-release.apk}. Leave empty while testing.
     */
    public static final String EXPECTED_SIGNER_SHA256 = "";

    private AppIntegrity() {}

    /** Null when everything is fine, otherwise a short reason (not shown to the player). */
    public static String problem(Context context) {
        if (!BuildConfig.DEBUG) {
            if ((context.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) return "debuggable";
            if (Debug.isDebuggerConnected() || tracerPid() != 0) return "debugger";
        }
        String expected = EXPECTED_SIGNER_SHA256.replace(":", "").trim().toLowerCase(Locale.ROOT);
        if (!expected.isEmpty() && !signedBy(context, expected)) return "signature";
        return null;
    }

    @SuppressWarnings("deprecation")
    private static boolean signedBy(Context context, String expectedHex) {
        try {
            PackageManager pm = context.getPackageManager();
            Signature[] signatures;
            if (Build.VERSION.SDK_INT >= 28) {
                PackageInfo info = pm.getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
                if (info.signingInfo == null || info.signingInfo.hasMultipleSigners()) return false;
                signatures = info.signingInfo.getApkContentsSigners();
            }
            else {
                signatures = pm.getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNATURES).signatures;
            }
            if (signatures == null || signatures.length != 1) return false;
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(signatures[0].toByteArray());
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) hex.append(String.format(Locale.ROOT, "%02x", b));
            return hex.toString().equals(expectedHex);
        }
        catch (Exception e) {
            return false;
        }
    }

    private static int tracerPid() {
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/self/status"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("TracerPid:")) return Integer.parseInt(line.substring(10).trim());
            }
        }
        catch (Exception ignored) { /* unreadable: treat as not traced */ }
        return 0;
    }
}
