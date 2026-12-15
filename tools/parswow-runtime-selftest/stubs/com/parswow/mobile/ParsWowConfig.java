package com.parswow.mobile;

import android.content.Context;

/**
 * Host self-test stub for the preference-backed profile selection.
 */
public final class ParsWowConfig {
    public static volatile String selectedProfile;

    private ParsWowConfig() {}

    public static String getRuntimeProfile(Context context) {
        return selectedProfile;
    }
}
