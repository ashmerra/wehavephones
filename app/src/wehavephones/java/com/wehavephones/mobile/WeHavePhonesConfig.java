package com.wehavephones.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.PointF;
import android.hardware.display.DisplayManager;
import android.util.DisplayMetrics;
import android.view.Display;

import androidx.preference.PreferenceManager;

import com.wehavephones.mobile.addons.required.MobileTouchSetup;

public final class WeHavePhonesConfig {
    public static final String BNET_SETUP_SCREEN_SIZE = "1280x800";
    private static final String KEY_GAME_REGION = "wehavephones_game_region_";
    private static final String KEY_GAME_REGION_OVERRIDE = "wehavephones_game_region_override_";
    private static final String KEY_INITIAL_SETUP_COMPLETE = "wehavephones_initial_setup_complete";
    public static final String KEY_RUNTIME_PROFILE = "wehavephones_runtime_profile";
    /** The single game resolution older versions saved, used for screens without their own. */
    public static final String KEY_GAME_SCREEN_SIZE = "wehavephones_game_screen_size";
    /** Followed by a screen's native size: the game resolution chosen on that screen. */
    public static final String KEY_GAME_SCREEN_SIZE_FOR = "wehavephones_game_screen_size_";
    public static final String KEY_MEMORY_SNAPSHOT = "wehavephones_memory_snapshot";
    public static final String KEY_CONTAINER_ID = "wehavephones_container_id";
    public static final String KEY_PRODUCT_DIR = "wehavephones_product_dir";
    /** Followed by Battle.net's game key ("retail", "wowf", ...). */
    public static final String KEY_GAME_ACCOUNT_PREFIX = "wehavephones_game_account_";
    public static final String KEY_LAST_STAGE_STATUS = "wehavephones_last_stage_status";
    public static final String KEY_PERFORMANCE_OVERLAY = "wehavephones_performance_overlay";
    public static final String KEY_SAVE_MEMORY = "wehavephones_save_memory";
    public static final String KEY_DISABLE_WOW_VOICE_CHAT = "wehavephones_disable_wow_voice_chat";
    public static final String KEY_DISABLE_VIRTUAL_GAMEPAD = "wehavephones_disable_virtual_gamepad";
    public static final String KEY_MOBILE_TOUCH = "wehavephones_mobile_touch";
    private static final String KEY_MOBILE_TOUCH_SCALE = "wehavephones_mobile_touch_scale";
    private static final String KEY_MOBILE_TOUCH_CAMERA_SENSITIVITY = "wehavephones_mobile_touch_camera_sensitivity";
    static final int MIN_CAMERA_SENSITIVITY = 50, DEFAULT_CAMERA_SENSITIVITY = 100, MAX_CAMERA_SENSITIVITY = 200;
    private static final String KEY_MOBILE_TOUCH_STICK_TOLERANCE = "wehavephones_mobile_touch_stick_tolerance";
    static final int MIN_STICK_TOLERANCE = MobileTouchInput.MIN_CARDINAL_TOLERANCE,
            DEFAULT_STICK_TOLERANCE = MobileTouchInput.DEFAULT_CARDINAL_TOLERANCE,
            MAX_STICK_TOLERANCE = MobileTouchInput.MAX_CARDINAL_TOLERANCE;
    private static final String KEY_MOBILE_TOUCH_FLOATING_STICK_AREA = "wehavephones_mobile_touch_floating_stick_area";
    static final int MIN_FLOATING_STICK_AREA = MobileTouchLayout.MIN_FLOATING_STICK_AREA,
            DEFAULT_FLOATING_STICK_AREA = MobileTouchLayout.DEFAULT_FLOATING_STICK_AREA,
            MAX_FLOATING_STICK_AREA = MobileTouchLayout.MAX_FLOATING_STICK_AREA;
    private static final String KEY_MOBILE_TOUCH_WHEEL = "wehavephones_mobile_touch_wheel";
    private static final String KEY_MOBILE_TOUCH_FLOATING_STICK = "wehavephones_mobile_touch_floating_stick";
    private static final String KEY_MOBILE_TOUCH_HAPTICS = "wehavephones_mobile_touch_haptics";
    private static final String KEY_MOBILE_TOUCH_EXTRA_BAR = "wehavephones_mobile_touch_extra_bar";
    private static final String KEY_MOBILE_TOUCH_WHEEL_POSITION = "wehavephones_mobile_touch_position_wheel";
    private static final String KEY_MOBILE_TOUCH_GUIDE = "wehavephones_mobile_touch_guide_";
    public static final String KEY_KEEP_RUNNING_IN_BACKGROUND = "wehavephones_keep_running_in_background";
    public static final String KEY_PICTURE_IN_PICTURE = "wehavephones_picture_in_picture";
    public static final String KEY_START_INPUT_BRIDGE = "wehavephones_start_input_bridge";

    private WeHavePhonesConfig() {}

    public static String getGameRegion(Context context) {
        String region = prefs(context).getString(KEY_GAME_REGION + getContainerId(context), "us");
        return WowFirstBoot.validRegion(region) ? region : "us";
    }

    public static void setGameRegion(Context context, String region) {
        if (WowFirstBoot.validRegion(region)) prefs(context).edit()
                .putString(KEY_GAME_REGION + getContainerId(context), region).apply();
    }

    /** Explicit Settings changes override the portal already saved by WoW. */
    public static void setGameRegionOverride(Context context, String region) {
        if (!WowFirstBoot.validRegion(region)) return;
        prefs(context).edit().putString(KEY_GAME_REGION + getContainerId(context), region)
                .putBoolean(KEY_GAME_REGION_OVERRIDE + getContainerId(context), true).apply();
    }

    public static boolean isGameRegionOverride(Context context) {
        return prefs(context).getBoolean(KEY_GAME_REGION_OVERRIDE + getContainerId(context), false);
    }

    /** Games > Account: this game's own region ("" when it follows Settings). */
    public static String getGameRegionFor(Context context, String productDir) {
        String region = prefs(context).getString(KEY_GAME_REGION + getContainerId(context) + "_" + productDir, "");
        return WowFirstBoot.validRegion(region) ? region : "";
    }

    /** The region Play writes for a game: its own choice first, then Settings. */
    public static String effectiveGameRegion(Context context, String productDir) {
        String own = getGameRegionFor(context, productDir);
        return own.isEmpty() ? getGameRegion(context) : own;
    }

    /** A game with its own region always replaces the portal WoW saved. */
    public static boolean effectiveGameRegionOverride(Context context, String productDir) {
        return !getGameRegionFor(context, productDir).isEmpty() || isGameRegionOverride(context);
    }

    public static boolean isInitialSetupComplete(Context context) {
        return prefs(context).getBoolean(KEY_INITIAL_SETUP_COMPLETE, false);
    }

    public static void setInitialSetupComplete(Context context) {
        prefs(context).edit().putBoolean(KEY_INITIAL_SETUP_COMPLETE, true).apply();
    }

    public static SharedPreferences prefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }

    public static String getRuntimeProfile(Context context) {
        return prefs(context).getString(KEY_RUNTIME_PROFILE, null);
    }

    public static void setRuntimeProfile(Context context, String profile) {
        prefs(context).edit().putString(KEY_RUNTIME_PROFILE, profile).apply();
    }

    /**
     * Game resolution (container screen size) for the screen in use, low by
     * default to save memory. Each screen of a foldable keeps its own choice.
     */
    public static String getGameScreenSize(Context context) {
        SharedPreferences prefs = prefs(context);
        String nativeSize = currentNativeScreenSize(context);
        return MemoryTransforms.savedScreenSize(
                nativeSize != null ? prefs.getString(KEY_GAME_SCREEN_SIZE_FOR + nativeSize, null) : null,
                prefs.getString(KEY_GAME_SCREEN_SIZE, null));
    }

    /** Saves {@code screenSize} for the screen in use only. */
    public static void setGameScreenSize(Context context, String screenSize) {
        String nativeSize = currentNativeScreenSize(context);
        prefs(context).edit().putString(nativeSize != null ? KEY_GAME_SCREEN_SIZE_FOR + nativeSize : KEY_GAME_SCREEN_SIZE,
                MemoryTransforms.screenSizeOrDefault(screenSize)).apply();
    }

    /**
     * The native size of the screen in use, as {@link MemoryTransforms#nativeScreenSize}
     * gives it, or null when unknown. A foldable reports the inner or cover
     * screen depending on how it is held.
     */
    public static String currentNativeScreenSize(Context context) {
        DisplayManager displays = (DisplayManager)context.getSystemService(Context.DISPLAY_SERVICE);
        Display display = displays != null ? displays.getDisplay(Display.DEFAULT_DISPLAY) : null;
        if (display == null) return null;
        DisplayMetrics metrics = new DisplayMetrics();
        display.getRealMetrics(metrics);
        return MemoryTransforms.nativeScreenSize(metrics.widthPixels, metrics.heightPixels);
    }

    public static String getMemorySnapshot(Context context) {
        return prefs(context).getString(KEY_MEMORY_SNAPSHOT, "");
    }

    public static void setMemorySnapshot(Context context, String snapshotName) {
        prefs(context).edit().putString(KEY_MEMORY_SNAPSHOT, snapshotName != null ? snapshotName : "").apply();
    }

    public static int getContainerId(Context context) {
        return prefs(context).getInt(KEY_CONTAINER_ID, 0);
    }

    public static void setContainerId(Context context, int containerId) {
        prefs(context).edit().putInt(KEY_CONTAINER_ID, containerId).apply();
    }

    public static String getProductDir(Context context) {
        return prefs(context).getString(KEY_PRODUCT_DIR, null);
    }

    public static void setProductDir(Context context, String productDir) {
        prefs(context).edit().putString(KEY_PRODUCT_DIR, productDir).apply();
    }

    /** The WoW license chosen on Play for this game ({@link BattleNetGameAccounts.Account#id}), or null for Battle.net's choice. */
    public static String getGameAccount(Context context, String uid) {
        return prefs(context).getString(KEY_GAME_ACCOUNT_PREFIX + BattleNetGameAccounts.key(uid), null);
    }

    public static void setGameAccount(Context context, String uid, String accountId) {
        prefs(context).edit().putString(KEY_GAME_ACCOUNT_PREFIX + BattleNetGameAccounts.key(uid), accountId).apply();
    }

    public static String getLastStageStatus(Context context) {
        return prefs(context).getString(KEY_LAST_STAGE_STATUS, "");
    }

    public static void setLastStageStatus(Context context, String status) {
        prefs(context).edit().putString(KEY_LAST_STAGE_STATUS, status).apply();
    }

    /** Menu Exit terminates the process immediately; flush the cleared status before that. */
    public static void clearLastStageStatusForSessionExit(Context context) {
        prefs(context).edit().remove(KEY_LAST_STAGE_STATUS).commit();
    }

    /** Show FPS, frame time and memory over the game while it runs (default off). */
    public static boolean isPerformanceOverlay(Context context) {
        return prefs(context).getBoolean(KEY_PERFORMANCE_OVERLAY, false);
    }

    public static void setPerformanceOverlay(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_PERFORMANCE_OVERLAY, enabled).apply();
    }

    /**
     * Turn off shadows and multithreaded rendering in every WoW game to free
     * graphics memory (default off). See {@link MemoryTransforms#saveMemoryCvars()}.
     */
    public static boolean isSaveMemory(Context context) {
        return prefs(context).getBoolean(KEY_SAVE_MEMORY, false);
    }

    public static void setSaveMemory(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_SAVE_MEMORY, enabled).apply();
    }

    /**
     * Keep WoW's voice chat process from starting (default on). It polls about
     * 1,600 times a second under Wine even when no one uses voice chat.
     * See {@link com.wehavephones.core.WowVoiceChat}.
     */
    public static boolean isWowVoiceChatDisabled(Context context) {
        return prefs(context).getBoolean(KEY_DISABLE_WOW_VOICE_CHAT, true);
    }

    public static void setWowVoiceChatDisabled(Context context, boolean disabled) {
        prefs(context).edit().putBoolean(KEY_DISABLE_WOW_VOICE_CHAT, disabled).apply();
    }

    public static boolean isVirtualGamepadDisabled(Context context) {
        return prefs(context).getBoolean(KEY_DISABLE_VIRTUAL_GAMEPAD, false);
    }

    public static void setVirtualGamepadDisabled(Context context, boolean disabled) {
        prefs(context).edit().putBoolean(KEY_DISABLE_VIRTUAL_GAMEPAD, disabled).apply();
    }

    /** Opt-in direct touch controls. Applied to addons before the next game launch. */
    public static boolean isMobileTouchEnabled(Context context) {
        return prefs(context).getBoolean(KEY_MOBILE_TOUCH, false);
    }

    public static void setMobileTouchEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_MOBILE_TOUCH, enabled).apply();
    }

    /** Touch interface size for every character, one of {@link MobileTouchSetup#SCALES}. Written to the addon before each launch. */
    public static float getMobileTouchScale(Context context) {
        return MobileTouchSetup.normalizeScale(prefs(context).getFloat(KEY_MOBILE_TOUCH_SCALE, MobileTouchSetup.DEFAULT_SCALE));
    }

    public static void setMobileTouchScale(Context context, float scale) {
        prefs(context).edit().putFloat(KEY_MOBILE_TOUCH_SCALE, scale).apply();
    }

    static int getMobileTouchCameraSensitivity(Context context) {
        int percent = prefs(context).getInt(KEY_MOBILE_TOUCH_CAMERA_SENSITIVITY, DEFAULT_CAMERA_SENSITIVITY);
        return Math.max(MIN_CAMERA_SENSITIVITY, Math.min(MAX_CAMERA_SENSITIVITY, percent));
    }

    static void setMobileTouchCameraSensitivity(Context context, int percent) {
        prefs(context).edit().putInt(KEY_MOBILE_TOUCH_CAMERA_SENSITIVITY, percent).apply();
    }

    static int getMobileTouchStickTolerance(Context context) {
        int degrees = prefs(context).getInt(KEY_MOBILE_TOUCH_STICK_TOLERANCE, DEFAULT_STICK_TOLERANCE);
        return Math.max(MIN_STICK_TOLERANCE, Math.min(MAX_STICK_TOLERANCE, degrees));
    }

    static void setMobileTouchStickTolerance(Context context, int degrees) {
        int clamped = Math.max(MIN_STICK_TOLERANCE, Math.min(MAX_STICK_TOLERANCE, degrees));
        prefs(context).edit().putInt(KEY_MOBILE_TOUCH_STICK_TOLERANCE, clamped).apply();
    }

    static int getMobileTouchFloatingStickArea(Context context) {
        int percent = prefs(context).getInt(KEY_MOBILE_TOUCH_FLOATING_STICK_AREA, DEFAULT_FLOATING_STICK_AREA);
        return Math.max(MIN_FLOATING_STICK_AREA, Math.min(MAX_FLOATING_STICK_AREA, percent));
    }

    static void setMobileTouchFloatingStickArea(Context context, int percent) {
        int clamped = Math.max(MIN_FLOATING_STICK_AREA, Math.min(MAX_FLOATING_STICK_AREA, percent));
        prefs(context).edit().putInt(KEY_MOBILE_TOUCH_FLOATING_STICK_AREA, clamped).apply();
    }

    /** Whether the game shows the action wheel instead of the stock action grid. Its rings use Action Bars 6 to 8, and its stance pages Action Bars 3 to 5. */
    public static boolean isMobileTouchWheel(Context context) {
        return prefs(context).getBoolean(KEY_MOBILE_TOUCH_WHEEL, true);
    }

    public static void setMobileTouchWheel(Context context, boolean wheel) {
        prefs(context).edit().putBoolean(KEY_MOBILE_TOUCH_WHEEL, wheel).apply();
    }

    /** Opt-in extra action bar with the wheel: Action Bar 2 at the bottom middle of the game. */
    public static boolean isMobileTouchExtraBar(Context context) {
        return prefs(context).getBoolean(KEY_MOBILE_TOUCH_EXTRA_BAR, false);
    }

    public static void setMobileTouchExtraBar(Context context, boolean extraBar) {
        prefs(context).edit().putBoolean(KEY_MOBILE_TOUCH_EXTRA_BAR, extraBar).apply();
    }

    /** Opt-in floating stick: its center jumps to where the thumb lands near it. */
    public static boolean isMobileTouchFloatingStick(Context context) {
        return prefs(context).getBoolean(KEY_MOBILE_TOUCH_FLOATING_STICK, false);
    }

    public static void setMobileTouchFloatingStick(Context context, boolean floating) {
        prefs(context).edit().putBoolean(KEY_MOBILE_TOUCH_FLOATING_STICK, floating).apply();
    }

    /** Short vibrations from the touch controls. Android's own touch vibration setting still applies. */
    public static boolean isMobileTouchHaptics(Context context) {
        return prefs(context).getBoolean(KEY_MOBILE_TOUCH_HAPTICS, true);
    }

    public static void setMobileTouchHaptics(Context context, boolean haptics) {
        prefs(context).edit().putBoolean(KEY_MOBILE_TOUCH_HAPTICS, haptics).apply();
    }

    /** Wheel hub as fractions of the game's viewport, measured from the top left. */
    public static PointF getMobileTouchWheelPosition(Context context) {
        SharedPreferences prefs = prefs(context);
        float x = prefs.getFloat(KEY_MOBILE_TOUCH_WHEEL_POSITION + "_x", Float.NaN);
        float y = prefs.getFloat(KEY_MOBILE_TOUCH_WHEEL_POSITION + "_y", Float.NaN);
        return x >= 0 && x <= 1 && y >= 0 && y <= 1 ? new PointF(x, y) : null;
    }

    public static void setMobileTouchWheelPosition(Context context, PointF position) {
        SharedPreferences.Editor edit = prefs(context).edit();
        String x = KEY_MOBILE_TOUCH_WHEEL_POSITION + "_x", y = KEY_MOBILE_TOUCH_WHEEL_POSITION + "_y";
        if (position == null) edit.remove(x).remove(y);
        else edit.putFloat(x, position.x).putFloat(y, position.y);
        edit.apply();
    }

    /** Whether the touch guide for Play or Menus has been shown once. */
    public static boolean isMobileTouchGuideSeen(Context context, String mode) {
        return prefs(context).getBoolean(KEY_MOBILE_TOUCH_GUIDE + mode, false);
    }

    public static void setMobileTouchGuideSeen(Context context, String mode) {
        prefs(context).edit().putBoolean(KEY_MOBILE_TOUCH_GUIDE + mode, true).apply();
    }

    /**
     * Keep the game running and connected while another app is in front or the
     * screen is off (default on): a foreground service with a notification.
     */
    public static boolean isKeepRunningInBackground(Context context) {
        return prefs(context).getBoolean(KEY_KEEP_RUNNING_IN_BACKGROUND, true);
    }

    public static void setKeepRunningInBackground(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_KEEP_RUNNING_IN_BACKGROUND, enabled).apply();
    }

    /**
     * Keep the game playing in a small picture-in-picture window when the user
     * switches apps (default on). The small window runs at 20 FPS.
     */
    public static boolean isPictureInPicture(Context context) {
        return prefs(context).getBoolean(KEY_PICTURE_IN_PICTURE, true);
    }

    public static void setPictureInPicture(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_PICTURE_IN_PICTURE, enabled).apply();
    }

    /** Start the user's own Input Bridge helper (InputBridgeCompanion) with each session (default off). */
    public static boolean isStartInputBridge(Context context) {
        return prefs(context).getBoolean(KEY_START_INPUT_BRIDGE, false);
    }

    public static void setStartInputBridge(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_START_INPUT_BRIDGE, enabled).apply();
    }
}
