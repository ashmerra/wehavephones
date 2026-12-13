package com.wehavephones.core;

/** Compatibility of the bundled system32 DLLs with native ARM64 WoW. */
public final class WowDxvk {
    public static final String USE_DEFAULT_ONCE = "use_default_dxvk_once";

    private WowDxvk() {}

    public static boolean incompatible(String version) {
        return "2.4.1".equals(version);
    }

    public static String forSession(String configured, boolean useDefaultOnce) {
        return useDefaultOnce && incompatible(configured) ? DefaultVersion.DXVK : configured;
    }
}
