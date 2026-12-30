package com.wehavephones;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InputMethodSubtype;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.Spinner;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.preference.PreferenceManager;

import com.google.android.material.navigation.NavigationView;
import com.wehavephones.alsaserver.ALSAClient;
import com.wehavephones.container.Container;
import com.wehavephones.container.ContainerManager;
import com.wehavephones.container.Shortcut;
import com.wehavephones.contentdialog.ContentDialog;
import com.wehavephones.contentdialog.DXVKConfigDialog;
import com.wehavephones.contentdialog.DebugDialog;
import com.wehavephones.contents.AdrenotoolsManager;
import com.wehavephones.core.WowDxvk;
import com.wehavephones.core.AppUtils;
import com.wehavephones.core.VulkanCompatLayer;
import com.wehavephones.core.DefaultVersion;
import com.wehavephones.core.EnvVars;
import com.wehavephones.core.FileUtils;
import com.wehavephones.core.GeneralComponents;
import com.wehavephones.core.GPUInformation;
import com.wehavephones.core.GraphicsPlan;
import com.wehavephones.core.KeyValueSet;
import com.wehavephones.core.OnExtractFileListener;
import com.wehavephones.core.PreloaderDialog;
import com.wehavephones.core.ProcessHelper;
import com.wehavephones.core.SessionLogs;
import com.wehavephones.core.SessionLogWriter;
import com.wehavephones.core.TarCompressorUtils;
import com.wehavephones.core.WineInfo;
import com.wehavephones.core.WineRegistryEditor;
import com.wehavephones.core.WineStartMenuCreator;
import com.wehavephones.core.WineThemeManager;
import com.wehavephones.core.WineUtils;
import com.wehavephones.core.WineAcmCodecs;
import com.wehavephones.core.WineFontPaths;
import com.wehavephones.core.WineRequestHandler;
import com.wehavephones.inputcontrols.ControlsProfile;
import com.wehavephones.inputcontrols.ExternalController;
import com.wehavephones.inputcontrols.FakeGamepadWriter;
import com.wehavephones.inputcontrols.InputControlsManager;
import com.wehavephones.inputcontrols.GamepadState;
import com.wehavephones.math.Mathf;
import com.wehavephones.renderer.GLRenderer;
import com.wehavephones.renderer.GPUImage;
import com.wehavephones.widget.ExternalMouseCapture;
import com.wehavephones.widget.FrameRating;
import com.wehavephones.widget.GuestInputQueue;
import com.wehavephones.widget.ImeBridgeEditText;
import com.wehavephones.widget.InputControlsView;
import com.wehavephones.widget.MagnifierView;
import com.wehavephones.widget.TouchpadView;
import com.wehavephones.widget.XServerView;
import com.wehavephones.winhandler.TaskManagerDialog;
import com.wehavephones.winhandler.WinHandler;
import com.wehavephones.xconnector.UnixSocketConfig;
import com.wehavephones.xenvironment.ImageFs;
import com.wehavephones.xenvironment.XEnvironment;
import com.wehavephones.xenvironment.components.ALSAServerComponent;
import com.wehavephones.xenvironment.components.GuestProgramLauncherComponent;
import com.wehavephones.xenvironment.components.NetworkInfoUpdateComponent;
import com.wehavephones.xenvironment.components.PulseAudioComponent;
import com.wehavephones.xenvironment.components.SysVSharedMemoryComponent;
import com.wehavephones.xenvironment.components.VirGLRendererComponent;
import com.wehavephones.xenvironment.components.XServerComponent;
import com.wehavephones.xserver.Keyboard;
import com.wehavephones.xserver.ScreenInfo;
import com.wehavephones.xserver.Window;
import com.wehavephones.xserver.WindowManager;
import com.wehavephones.xserver.XKeycode;
import com.wehavephones.xserver.XServer;
import com.wehavephones.xserver.extensions.PresentExtension;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;

    public class XServerDisplayActivity extends AppCompatActivity implements NavigationView.OnNavigationItemSelectedListener {
        private static final String TAG_GUEST_DEBUG = "GuestDebug";
    private static final WeakReference<XServerDisplayActivity> NO_ACTIVE_INSTANCE = new WeakReference<>(null);
    private static WeakReference<XServerDisplayActivity> activeInstance = NO_ACTIVE_INSTANCE;

    /**
     * Optional listener for the trimmed guest/session caches. It is null by
     * default, so the runtime flavor and any session without the WeHavePhones UI
     * behave exactly as before; WeHavePhones registers it to trim GL textures and
     * render targets on UI-hidden/background.
     */
    public interface MemoryTrimListener {
        void onMemoryTrim(int level, XServerDisplayActivity session);
    }

    private static volatile MemoryTrimListener memoryTrimListener;

    public static void setMemoryTrimListener(MemoryTrimListener listener) {
        memoryTrimListener = listener;
    }

    public static MemoryTrimListener getMemoryTrimListener() {
        return memoryTrimListener;
    }
    private static final int ROOTFS_UTILS_PATCH_VERSION = 4;
    /** Frame interval of the 30 FPS cap held until WoW starts (see setBootFrameCap). */
    private static final long BOOT_FRAME_INTERVAL_MS = 1000 / 30;
    private static final String WINHANDLER_LITE_ASSET = "winhandler/winhandler-lite.exe";
    private static final String WINHANDLER_LITE_GUEST_PATH = "C:\\windows\\winhandler-lite.exe";
    private static final String OPEN_URL_ASSET = "winhandler/openurl.exe";
    /** Shell "open" command for http/https links in the container. */
    private static final String OPEN_URL_COMMAND = "\"C:\\windows\\openurl.exe\" \"%1\"";
    private String lastGuestUrl;
    private long lastGuestUrlAt;
    private GuestBrowserDialog guestBrowser;
    // Bump when changing assets extracted by applyGeneralPatches() (e.g. imagefs_patches.tzst contents)
    // so existing containers re-apply patches without requiring appVersion/imgVersion changes.
    private static final int GENERAL_PATCH_VERSION = 6;
    private XServerView xServerView;
    private volatile boolean bootFrameCap;
    private volatile boolean smallWindowFrameCap;
    private SessionPictureInPicture pictureInPicture;
    /** The session is paused or at hidden frame pacing (onPause, or onStop in picture-in-picture). */
    private boolean sessionHidden;
    private InputControlsView inputControlsView;
    private TouchpadView touchpadView;
    private ExternalMouseCapture externalMouseCapture;
    private XEnvironment environment;
    private DrawerLayout drawerLayout;
    private ContainerManager containerManager;
    private Container container;
    private XServer xServer;
    private InputControlsManager inputControlsManager;
    private ImageFs imageFs;
    private volatile FrameRating frameRating;
    private Runnable editInputControlsCallback;
    private Shortcut shortcut;
    private String graphicsDriver = Container.DEFAULT_GRAPHICS_DRIVER;
    private String graphicsDriverConfig = Container.DEFAULT_GRAPHICS_DRIVER_CONFIG;
    private String audioDriver = Container.DEFAULT_AUDIO_DRIVER;
    private String dxwrapper = Container.DEFAULT_DXWRAPPER;
    private KeyValueSet dxwrapperConfig;
    private KeyValueSet audioDriverConfig;
    private WineInfo wineInfo;
    private final EnvVars envVars = new EnvVars();
    private boolean firstTimeBoot = false;
    private SharedPreferences preferences;
    private OnExtractFileListener onExtractFileListener;
    private final WinHandler winHandler = new WinHandler(this);
    private float globalCursorSpeed = 1.0f;
    private MagnifierView magnifierView;
    private DebugDialog debugDialog;
    private short taskAffinityMask = 0;
    private short taskAffinityMaskWoW64 = 0;
    private SessionLogWriter sessionLogWriter;
    private volatile boolean shutdownCompleted = false;
    private volatile boolean externalShutdownRequested = false;
    private boolean restartRequested = false;
    private ImeBridgeEditText imeBridgeView;
    private FrameLayout imeBridgeHost;
    private boolean wowImeFocused = false;
    private static final long TEXT_FIELD_SETTLE_MS = 150L;
    /** Shorter with a hardware keyboard: letters typed before the editor opens skip the input method. */
    private static final long TEXT_FIELD_HARDWARE_SETTLE_MS = 30L;
    private boolean gameTextFieldFocused = false;
    /** The open editor belongs to a WoW text field, so it only takes keys while that field has focus. */
    private boolean editorFollowsGameField = false;
    /** False when chat opened the editor only to give a hardware keyboard its input method. */
    private boolean onScreenKeyboardWanted = true;
    /** Android key codes that are down in the guest, so their release always reaches it. */
    private final Set<Integer> guestKeysDown = new HashSet<>();
    private final GuestInputQueue guestInput = new GuestInputQueue(
            new Handler(Looper.getMainLooper())::postDelayed, text -> sendImeTextToBridge(text, false));
    private KeyCharacterMap virtualKeyCharacterMap;
    private final Runnable applyGameTextFieldFocus = this::applyGameTextFieldFocus;
    private boolean battleNetSignInShown = false;
    private boolean signInKeyboardPending = false;
    private boolean suppressImeUntilFocusReset = false;
    private long suppressImeAutoShowUntilMs = 0L;
    private WineRequestHandler wineRequestHandler;
    private boolean winHandlerLiteLaunchQueued = false;
    private boolean keepRunningInBackground = false;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!SessionLaunchExtras.canStartSession(this)) {
            shutdownCompleted = true;
            finish();
            return;
        }
        activeInstance = new WeakReference<>(this);
        AppUtils.hideSystemUI(this);
        AppUtils.keepScreenOn(this);
        // Touch controls are in constant use. A touch boost would hold the panel at
        // its peak rate and override the game surface's frame rate vote (XServerView).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            getWindow().setFrameRateBoostOnTouchEnabled(false);
        }
        setContentView(R.layout.xserver_display_activity);

        final PreloaderDialog preloaderDialog = new PreloaderDialog(this);
        preferences = PreferenceManager.getDefaultSharedPreferences(this);

        drawerLayout = findViewById(R.id.DrawerLayout);
        drawerLayout.setOnApplyWindowInsetsListener((view, windowInsets) -> windowInsets.replaceSystemWindowInsets(0, 0, 0, 0));
        drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);

        NavigationView navigationView = findViewById(R.id.NavigationView);
        ProcessHelper.removeAllDebugCallbacks();
        boolean enableLogs = preferences.getBoolean("enable_wine_debug", false);
        if (enableLogs) {
            ProcessHelper.addDebugCallback(debugDialog = new DebugDialog(this));
            ProcessHelper.addDebugCallback((line) -> Log.d(TAG_GUEST_DEBUG, line));
        }
        Menu menu = navigationView.getMenu();
        menu.findItem(R.id.main_menu_logs).setVisible(enableLogs);
        if (XrActivity.isSupported()) menu.findItem(R.id.main_menu_magnifier).setVisible(false);
        SessionMenuExtras.onCreateMenu(this, menu);
        SessionInputExtras.onSessionCreated(this);
        navigationView.setNavigationItemSelectedListener(this);

        imageFs = ImageFs.find(this);

        String screenSize = Container.DEFAULT_SCREEN_SIZE;
        if (!isGenerateWineprefix()) {
            containerManager = new ContainerManager(this);
            container = containerManager.getContainerById(getIntent().getIntExtra("container_id", 0));
            containerManager.activateContainer(container);

            boolean wineprefixNeedsUpdate = container.getExtra("wineprefixNeedsUpdate").equals("t");
            if (wineprefixNeedsUpdate) {
                preloaderDialog.show(R.string.updating_system_files);
                WineUtils.updateWineprefix(this, (status) -> {
                    if (status == 0) {
                        container.putExtra("wineprefixNeedsUpdate", null);
                        container.putExtra("wincomponents", null);
                        container.saveData();
                        AppUtils.restartActivity(this);
                    }
                    else finish();
                });
                return;
            }

            taskAffinityMask = (short)ProcessHelper.getAffinityMask(container.getCPUList(true));
            taskAffinityMaskWoW64 = (short)ProcessHelper.getAffinityMask(container.getCPUListWoW64(true));
            firstTimeBoot = container.getExtra("appVersion").isEmpty();

            String wineVersion = container.getWineVersion();
            wineInfo = WineInfo.fromIdentifier(this, wineVersion);
            if (!wineInfo.isArm64EC()) {
                WineInfo arm64ec = WineUtils.getFirstArm64ECWineInfo(this);
                if (arm64ec != null) {
                    wineInfo = arm64ec;
                    container.setWineVersion(arm64ec.identifier());
                    container.saveData();
                }
            }

            if (wineInfo != WineInfo.MAIN_WINE_VERSION) imageFs.setWinePath(wineInfo.path);

            String shortcutPath = getIntent().getStringExtra("shortcut_path");
            if (shortcutPath != null && !shortcutPath.isEmpty()) shortcut = new Shortcut(container, new File(shortcutPath));

            graphicsDriver = container.getGraphicsDriver();
            graphicsDriverConfig = container.getGraphicsDriverConfig();
            audioDriver = container.getAudioDriver();
            dxwrapper = container.getDXWrapper();
            String dxwrapperConfig = container.getDXWrapperConfig();
            String audioDriverConfig = container.getExtra("audioDriverConfig");
            screenSize = container.getScreenSize();

            if (shortcut != null) {
                graphicsDriver = shortcut.getExtra("graphicsDriver", container.getGraphicsDriver());
                audioDriver = shortcut.getExtra("audioDriver", container.getAudioDriver());
                dxwrapper = shortcut.getExtra("dxwrapper", container.getDXWrapper());
                dxwrapperConfig = shortcut.getExtra("dxwrapperConfig", container.getDXWrapperConfig());
                audioDriverConfig = shortcut.getExtra("audioDriverConfig", container.getExtra("audioDriverConfig"));
                screenSize = shortcut.getExtra("screenSize", container.getScreenSize());

                String dinputMapperType = shortcut.getExtra("dinputMapperType");
                if (!dinputMapperType.isEmpty()) winHandler.setDInputMapperType(Byte.parseByte(dinputMapperType));
            }

            if (dxwrapper != null && dxwrapper.startsWith("dxvk")) this.dxwrapperConfig = DXVKConfigDialog.parseConfig(dxwrapperConfig);
            this.audioDriverConfig = new KeyValueSet(audioDriverConfig);

            if (!wineInfo.isWin64()) {
                onExtractFileListener = (file, size) -> {
                    String path = file.getPath();
                    if (path.contains("system32/")) return null;
                    return new File(path.replace("syswow64/", "system32/"));
                };
            }
        }

        if (SessionLaunchExtras.showStartupPreloader(this)) preloaderDialog.show(R.string.starting_up);

        inputControlsManager = new InputControlsManager(this);
        xServer = new XServer(new ScreenInfo(screenSize));
        xServer.setWinHandler(winHandler);
        boolean[] winStarted = {false};
        xServer.windowManager.addOnWindowModificationListener(new WindowManager.OnWindowModificationListener() {
            private boolean shouldDismissStartingUp(Window window) {
                if (window == null) return false;
                if (!window.attributes.isMapped()) return false;
                // Root window has no parent; don't use it as a "session is ready" signal.
                if (window.getParent() == null) return false;
                if (!window.isInputOutput()) return false;
                return window.getWidth() > 1 && window.getHeight() > 1;
            }

            @Override
            public void onUpdateWindowContent(Window window) {
                if (!winStarted[0] && window.isApplicationWindow()) {
                    xServerView.getRenderer().setCursorVisible(true);
                    preloaderDialog.closeOnUiThread();
                    winStarted[0] = true;
                    SessionLaunchExtras.onFirstWindowShown(XServerDisplayActivity.this);
                }
            }

            @Override
            public void onMapWindow(Window window) {
                // Some apps (incl. wfm/winhandler flow) may map a visible window before it starts
                // producing content updates or before WM_HINTS/WM_NAME are fully set. If we only
                // dismiss the "Starting up..." dialog on onUpdateWindowContent + isApplicationWindow(),
                // we can get stuck forever. Use a simpler heuristic on map as a fallback.
                if (!winStarted[0] && shouldDismissStartingUp(window)) {
                    Log.i(TAG_GUEST_DEBUG, "Starting up dismissed by mapped window: id=" + window.id
                            + " class=" + window.getClassName()
                            + " name=" + window.getName()
                            + " pid=" + window.getProcessId()
                            + " w=" + window.getWidth()
                            + " h=" + window.getHeight());
                    xServerView.getRenderer().setCursorVisible(true);
                    preloaderDialog.closeOnUiThread();
                    winStarted[0] = true;
                    SessionLaunchExtras.onFirstWindowShown(XServerDisplayActivity.this);
                }
                assignTaskAffinity(window);
            }

            @Override
            public void onUnmapWindow(Window window) {
                if (frameRating != null) frameRating.onWindowUnmapped(window);
            }
        });

        setupUI();
        applyBootFrameCap();

        keepRunningInBackground = SessionLaunchExtras.keepRunningInBackground(this);
        if (keepRunningInBackground) SessionKeepAliveService.start(this);

        Executors.newSingleThreadExecutor().execute(() -> {
            if (!isGenerateWineprefix()) {
                setupWineSystemFiles();
                extractGraphicsDriverFiles();
                changeWineAudioDriver();
            }
            setupXEnvironment();
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        // The controls editor saves each edit, including when Android Back cancels the activity.
        if (requestCode == MainActivity.EDIT_INPUT_CONTROLS_REQUEST_CODE) {
            if (editInputControlsCallback != null) {
                editInputControlsCallback.run();
                editInputControlsCallback = null;
            }
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        SessionInputExtras.onSessionResumed(this);
        updatePictureInPictureParams();
        showSession();
    }

    @Override
    public void onPause() {
        super.onPause();
        // In picture-in-picture the activity is paused but the game stays on screen.
        // Android 12+ may only report the mode after onPause, so onStop hides the session then.
        if (!isInPictureInPictureMode() && !canUsePictureInPicture()) hideSession();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (isInPictureInPictureMode()) showSession();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Also reached when the picture-in-picture window is closed or the screen turns off.
        hideSession();
    }

    private void showSession() {
        if (environment == null || !sessionHidden) return;
        sessionHidden = false;
        xServerView.onResume();
        if (keepRunningInBackground) setHiddenFramePacing(false);
        else environment.onResume();
    }

    private void hideSession() {
        if (environment == null || sessionHidden) return;
        sessionHidden = true;
        // With keep-alive the game keeps running (and stays online) while hidden, at 5 FPS.
        if (keepRunningInBackground) setHiddenFramePacing(true);
        else environment.onPause();
        xServerView.onPause();
    }

    /**
     * Settings > Picture-in-picture (off in the runtime flavor): the game
     * keeps playing in a small window while another app is in front.
     */
    private boolean canUsePictureInPicture() {
        return pictureInPicture != null && !shutdownCompleted && !restartRequested && !isFinishing()
                && SessionPictureInPicture.isSupported(this)
                && SessionLaunchExtras.pictureInPicture(this);
    }

    /** Before Android 12 the session enters picture-in-picture itself as the user leaves it. */
    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && !isInPictureInPictureMode() && canUsePictureInPicture()) {
            SessionPictureInPicture.enter(this, pictureInPictureParams(false));
        }
    }

    private android.app.PictureInPictureParams pictureInPictureParams(boolean autoEnter) {
        return SessionPictureInPicture.params(xServer.screenInfo.width, xServer.screenInfo.height, autoEnter);
    }

    /** Any thread. Android 12+ enters picture-in-picture by itself while auto enter is on. */
    private void updatePictureInPictureParams() {
        if (pictureInPicture == null || !SessionPictureInPicture.isSupported(this)) return;
        SessionPictureInPicture.apply(this, pictureInPictureParams(canUsePictureInPicture()));
    }

    @Override
    public void onPictureInPictureModeChanged(boolean inPictureInPicture, @NonNull Configuration newConfig) {
        super.onPictureInPictureModeChanged(inPictureInPicture, newConfig);
        if (pictureInPicture != null) pictureInPicture.setActive(inPictureInPicture);
        smallWindowFrameCap = inPictureInPicture;
        applyBootFrameCap();
        if (inPictureInPicture) {
            if (drawerLayout.isDrawerOpen(GravityCompat.START)) drawerLayout.closeDrawer(GravityCompat.START, false);
            hideSoftKeyboard();
        }
    }

    private void setHiddenFramePacing(boolean hidden) {
        PresentExtension presentExtension = xServer.getExtension(PresentExtension.MAJOR_OPCODE);
        if (presentExtension != null) presentExtension.setHidden(hidden);
    }

    /**
     * Caps the session at 30 FPS on screen (host frames and presenting
     * clients) or lifts the cap. The picture-in-picture window has its
     * own 20 FPS cap. Any thread. A request made before the
     * X server and its view exist is applied once they do.
     */
    public void setBootFrameCap(boolean capped) {
        bootFrameCap = capped;
        applyBootFrameCap();
    }

    private synchronized void applyBootFrameCap() {
        XServer server = xServer;
        XServerView view = xServerView;
        if (server == null || view == null) return;
        boolean capped = bootFrameCap;
        boolean small = smallWindowFrameCap;
        PresentExtension presentExtension = server.getExtension(PresentExtension.MAJOR_OPCODE);
        if (presentExtension != null) {
            presentExtension.setBootFrameCap(capped);
            presentExtension.setSmallWindowFrameCap(small);
        }
        view.getRenderer().setMinFrameIntervalMs(small ? SessionPictureInPicture.FRAME_INTERVAL_MS
                : capped ? BOOT_FRAME_INTERVAL_MS : 0);
    }

    @Override
    protected void onDestroy() {
        if (guestBrowser != null) {
            guestBrowser.destroy();
            guestBrowser = null;
        }
        SessionInputExtras.onSessionDestroyed(this);
        if (activeInstance.get() == this) activeInstance = NO_ACTIVE_INSTANCE;
        shutdownRuntimeOnce();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (environment != null) {
            if (!drawerLayout.isDrawerOpen(GravityCompat.START)) {
                drawerLayout.openDrawer(GravityCompat.START);
            }
            else drawerLayout.closeDrawers();
        }
    }

    @Override
    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
        final GLRenderer renderer = xServerView.getRenderer();
        switch (item.getItemId()) {
            case R.id.main_menu_keyboard:
                suppressImeUntilFocusReset = false;
                showSoftKeyboard("menu_keyboard");
                drawerLayout.closeDrawers();
                break;
            case R.id.main_menu_input_controls:
                showInputControlsDialog();
                drawerLayout.closeDrawers();
                break;
            case R.id.main_menu_toggle_fullscreen:
                renderer.toggleFullscreen();
                drawerLayout.closeDrawers();
                break;
            case R.id.main_menu_task_manager:
                (new TaskManagerDialog(this)).show();
                drawerLayout.closeDrawers();
                break;
            case R.id.main_menu_magnifier:
                if (magnifierView == null) {
                    final FrameLayout container = findViewById(R.id.FLXServerDisplay);
                    magnifierView = new MagnifierView(this);
                    magnifierView.setZoomButtonCallback((value) -> {
                        renderer.setMagnifierZoom(Mathf.clamp(renderer.getMagnifierZoom() + value, 1.0f, 3.0f));
                        magnifierView.setZoomValue(renderer.getMagnifierZoom());
                    });
                    magnifierView.setZoomValue(renderer.getMagnifierZoom());
                    magnifierView.setHideButtonCallback(() -> {
                        container.removeView(magnifierView);
                        magnifierView = null;
                    });
                    container.addView(magnifierView);
                }
                drawerLayout.closeDrawers();
                break;
            case R.id.main_menu_logs:
                debugDialog.show();
                drawerLayout.closeDrawers();
                break;
            case R.id.main_menu_touchpad_help:
                showTouchpadHelpDialog();
                break;
            case R.id.main_menu_exit:
                exit();
                break;
            default:
                if (SessionMenuExtras.onItemSelected(this, item)) drawerLayout.closeDrawers();
                break;
        }
        return true;
    }

    private void exit() {
        synchronized (this) {
            if (restartRequested) return;
            restartRequested = true;
        }
        shutdownRuntimeOnce();
        if (!externalShutdownRequested) AppUtils.restartApplication(this);
    }

    private void shutdownRuntimeOnce() {
        synchronized (this) {
            if (shutdownCompleted) return;
            shutdownCompleted = true;
        }
        // Stop Android 12+ from moving the closing session into a small window.
        updatePictureInPictureParams();
        SessionLaunchExtras.onSessionEnded(this);
        stopSessionLogging();
        stopGuestProgramFirst();
        winHandler.stop();
        if (wineRequestHandler != null) wineRequestHandler.stop();
        if (environment != null) environment.stopEnvironmentComponents();
        SessionKeepAliveService.stop(this);
    }

    private void stopGuestProgramFirst() {
        if (environment == null) return;
        GuestProgramLauncherComponent guestProgramLauncherComponent =
                environment.getComponent(GuestProgramLauncherComponent.class);
        if (guestProgramLauncherComponent != null) {
            guestProgramLauncherComponent.stop();
        }
    }

    private void stopSessionLogging() {
        if (sessionLogWriter != null) {
            ProcessHelper.removeDebugCallback(sessionLogWriter);
            sessionLogWriter.close();
            sessionLogWriter = null;
        }
    }

    private void setupSessionLogging() {
        if (sessionLogWriter != null) return;

        File logDir = SessionLogs.prepareLogDir(imageFs);
        sessionLogWriter = new SessionLogWriter(new File(logDir, "guest.log"));
        ProcessHelper.addDebugCallback(sessionLogWriter);
    }

    private void setupWineSystemFiles() {
        String appVersion = String.valueOf(AppUtils.getVersionCode(this));
        String imgVersion = String.valueOf(imageFs.getVersion());
        String generalPatchVersion = String.valueOf(GENERAL_PATCH_VERSION);
        boolean containerDataChanged = false;

        boolean needGeneralPatches =
                !container.getExtra("appVersion").equals(appVersion) ||
                !container.getExtra("imgVersion").equals(imgVersion) ||
                !container.getExtra("generalPatchVersion").equals(generalPatchVersion);
        if (needGeneralPatches) {
            applyGeneralPatches(container);
            container.putExtra("appVersion", appVersion);
            container.putExtra("imgVersion", imgVersion);
            container.putExtra("generalPatchVersion", generalPatchVersion);
            containerDataChanged = true;
        }

        String rootfsPatchVersion = String.valueOf(ROOTFS_UTILS_PATCH_VERSION);
        if (!rootfsPatchVersion.equals(container.getExtra("rootfsUtilsPatchVersion"))) {
            applyRootfsUtilsPatches();
            container.putExtra("rootfsUtilsPatchVersion", rootfsPatchVersion);
            containerDataChanged = true;
        }

        String dxwrapperCacheId = getDXWrapperCacheId();
        if (!dxwrapperCacheId.equals(container.getExtra("dxwrapper"))) {
            extractDXWrapperFiles();
            container.putExtra("dxwrapper", dxwrapperCacheId);
            containerDataChanged = true;
        }

        String wincomponents = shortcut != null ? shortcut.getExtra("wincomponents", container.getWinComponents()) : container.getWinComponents();
        if (!wincomponents.equals(container.getExtra("wincomponents"))) {
            extractWinComponentFiles();
            container.putExtra("wincomponents", wincomponents);
            containerDataChanged = true;
        }

        String desktopTheme = container.getDesktopTheme();
        String appliedDesktopTheme = desktopTheme+","+xServer.screenInfo+","+getString(R.string.wine_wallpaper_revision);
        if (!appliedDesktopTheme.equals(container.getExtra("desktopTheme"))) {
            WineThemeManager.apply(this, new WineThemeManager.ThemeInfo(desktopTheme), xServer.screenInfo);
            container.putExtra("desktopTheme", appliedDesktopTheme);
            containerDataChanged = true;
        }

        WineStartMenuCreator.create(this, container);
        WineUtils.createDosdevicesSymlinks(container);

        // CEF recursively retries Tahoma when the inherited registry names a missing
        // C:\windows\Fonts file. Resolve it to the selected Wine layer before Wine starts.
        try {
            int repaired = WineFontPaths.repair(imageFs.getRootDir(), new File(imageFs.getWinePath()),
                    new File(container.getRootDir(), ".wine"));
            if (repaired > 0) Log.i(TAG_GUEST_DEBUG, "Repaired Wine font paths: " + repaired);
        }
        catch (java.io.IOException e) {
            Log.e(TAG_GUEST_DEBUG, "Could not repair Wine font paths", e);
        }

        // Battle.net's format queries open every system.ini audio codec many times
        // over, about 7 s of its start. Dev builds keep them for comparisons with
        // the shortcut variable WHP_ACM_CODECS=keep.
        try {
            boolean keep = BuildConfig.DEBUG && shortcut != null
                    && "keep".equals(new EnvVars(shortcut.getExtra("envVars")).get("WHP_ACM_CODECS"));
            int changed = WineAcmCodecs.apply(new File(container.getRootDir(), ".wine"), keep);
            if (changed > 0) Log.i(TAG_GUEST_DEBUG, (keep ? "Restored" : "Turned off") + " Wine audio codecs: " + changed);
        }
        catch (java.io.IOException e) {
            Log.e(TAG_GUEST_DEBUG, "Could not update Wine audio codecs", e);
        }
        SessionLaunchExtras.prepareWinePrefix(this, new File(container.getRootDir(), ".wine"));

        String startupSelection = String.valueOf(container.getStartupSelection());
        if (!startupSelection.equals(container.getExtra("startupSelection"))) {
            WineUtils.changeServicesStatus(container, container.getStartupSelection() != Container.STARTUP_SELECTION_NORMAL);
            container.putExtra("startupSelection", startupSelection);
            containerDataChanged = true;
        }

        ensureWinHandlerLiteInstalled(imageFs.getRootDir());
        ensureUrlOpenerInstalled(imageFs.getRootDir());
        if (containerDataChanged) container.saveData();
    }

    private void ensureWineBuiltinsInPrefix() {
        if (container == null || wineInfo == null || wineInfo.path == null || wineInfo.path.isEmpty()) return;

        File containerDir = container.getRootDir();
        if (containerDir == null || !containerDir.isDirectory()) return;

        File windowsDir = new File(containerDir, ".wine/drive_c/windows");
        File system32Dir = new File(windowsDir, "system32");
        File syswow64Dir = new File(windowsDir, "syswow64");
        File system32DriversDir = new File(system32Dir, "drivers");

        // Fast-path: if both key DLLs exist and core drivers match, assume the prefix is populated.
        boolean haveSystem32Kernel32 = new File(system32Dir, "kernel32.dll").isFile();
        boolean haveSyswow64Kernel32 = new File(syswow64Dir, "kernel32.dll").isFile();
        boolean haveMountMgrDriver = isPrefixDriverUpToDate(wineInfo, "mountmgr.sys", system32DriversDir);
        if (haveSystem32Kernel32 && haveSyswow64Kernel32 && haveMountMgrDriver) return;

        int copied = 0;
        if (wineInfo.isArm64EC()) {
            copied += copyWineBuiltinsIfMissing(wineInfo, "aarch64-windows", system32Dir);
            copied += syncWineDrivers(wineInfo, "aarch64-windows", system32DriversDir);
        }
        else {
            copied += copyWineBuiltinsIfMissing(wineInfo, "x86_64-windows", system32Dir);
            copied += syncWineDrivers(wineInfo, "x86_64-windows", system32DriversDir);
        }
        copied += copyWineBuiltinsIfMissing(wineInfo, "i386-windows", syswow64Dir);

        Log.i(TAG_GUEST_DEBUG, "Prefix builtins repair: copied=" + copied +
                " wine=" + wineInfo.identifier() +
                " system32_kernel32=" + new File(system32Dir, "kernel32.dll").isFile() +
                " syswow64_kernel32=" + new File(syswow64Dir, "kernel32.dll").isFile() +
                " mountmgr_ok=" + isPrefixDriverUpToDate(wineInfo, "mountmgr.sys", system32DriversDir));
    }

    private int copyWineBuiltinsIfMissing(WineInfo wineInfo, String srcName, File dstDir) {
        File srcDir = new File(wineInfo.path + "/lib/wine/" + srcName);
        File[] srcFiles = srcDir.listFiles(file -> file != null && file.isFile());
        if (srcFiles == null || srcFiles.length == 0) {
            Log.w(TAG_GUEST_DEBUG, "Prefix builtins repair: missing src dir: " + srcDir.getAbsolutePath());
            return 0;
        }

        if (!dstDir.isDirectory() && !dstDir.mkdirs()) {
            Log.w(TAG_GUEST_DEBUG, "Prefix builtins repair: failed to create dst dir: " + dstDir.getAbsolutePath());
            return 0;
        }

        int copied = 0;
        for (File file : srcFiles) {
            String name = file.getName();
            File srcFile = file;

            // Ludashi/bionic special-case: use the i386 iexplore.exe on arm64ec.
            if ("iexplore.exe".equals(name) && wineInfo.isArm64EC() && "aarch64-windows".equals(srcName)) {
                File fallback = new File(wineInfo.path + "/lib/wine/i386-windows/iexplore.exe");
                if (fallback.isFile()) srcFile = fallback;
            }

            // Ludashi/bionic skips these in common extraction.
            if ("tabtip.exe".equals(name) || "icu.dll".equals(name)) continue;

            File dstFile = new File(dstDir, name);
            if (dstFile.exists()) continue;

            if (FileUtils.copy(srcFile, dstFile)) copied++;
        }

        return copied;
    }

    private boolean isPrefixDriverUpToDate(WineInfo wineInfo, String driverName, File dstDriversDir) {
        if (wineInfo == null || wineInfo.path == null || wineInfo.path.isEmpty()) return false;
        if (driverName == null || driverName.isEmpty()) return false;

        String srcName = wineInfo.isArm64EC() ? "aarch64-windows" : "x86_64-windows";
        File srcFile = new File(wineInfo.path + "/lib/wine/" + srcName + "/" + driverName);
        File dstFile = new File(dstDriversDir, driverName);
        if (!srcFile.isFile() || !dstFile.isFile()) return false;
        return srcFile.length() == dstFile.length();
    }

    private int syncWineDrivers(WineInfo wineInfo, String srcName, File dstDriversDir) {
        File srcDir = new File(wineInfo.path + "/lib/wine/" + srcName);
        File[] srcFiles = srcDir.listFiles(file -> file != null && file.isFile() && file.getName().endsWith(".sys"));
        if (srcFiles == null || srcFiles.length == 0) return 0;

        if (!dstDriversDir.isDirectory() && !dstDriversDir.mkdirs()) return 0;

        int copied = 0;
        for (File srcFile : srcFiles) {
            String name = srcFile.getName();
            File dstFile = new File(dstDriversDir, name);
            // If a driver exists but doesn't match the selected Wine build, overwrite it.
            if (dstFile.isFile() && dstFile.length() == srcFile.length()) continue;
            if (FileUtils.copy(srcFile, dstFile)) copied++;
        }
        return copied;
    }

    private void setupXEnvironment() {
        envVars.put("LC_ALL", "en_US.UTF-8");
        envVars.put("WINEPREFIX", imageFs.getRootDir().getPath() + ImageFs.WINEPREFIX);

        boolean enableWineDebug = preferences.getBoolean("enable_wine_debug", false);
        String wineDebugChannels = preferences.getString("wine_debug_channels", SettingsFragment.DEFAULT_WINE_DEBUG_CHANNELS);
        // Build WINEDEBUG string now, but apply it after merging per-container env vars so
        // Settings always wins (the request was "enable via Settings page", not per-container).
        String wineDebug = "-all";
        if (enableWineDebug) {
            StringBuilder sb = new StringBuilder();
            if (wineDebugChannels != null && !wineDebugChannels.isEmpty()) {
                String[] parts = wineDebugChannels.split(",");
                for (String raw : parts) {
                    if (raw == null) continue;
                    String token = raw.trim();
                    if (token.isEmpty()) continue;

                    // Avoid trace storms: even if the user selects seh/unwind, keep them at WARN.
                    if ("seh".equals(token)) {
                        appendWineDebugToken(sb, "warn+seh");
                        continue;
                    }
                    if ("unwind".equals(token)) {
                        appendWineDebugToken(sb, "warn+unwind");
                        continue;
                    }
                    if ("vulkan".equals(token)) {
                        appendWineDebugToken(sb, "warn+vulkan");
                        continue;
                    }

                    // Preserve legacy semantics: the UI's default is "warn,err,fixme".
                    // Those are not channels, but Wine accepts "+warn/+err/+fixme" as class toggles.
                    if ("warn".equals(token) || "err".equals(token) || "fixme".equals(token) || "trace".equals(token)) {
                        appendWineDebugToken(sb, "+" + token);
                        continue;
                    }

                    // Default: enable trace for the selected channel.
                    appendWineDebugToken(sb, "+" + token);
                }
            }

            // Always include these at WARN level to keep failures visible without full trace spam.
            if (!sb.toString().contains("seh")) appendWineDebugToken(sb, "warn+seh");
            if (!sb.toString().contains("unwind")) appendWineDebugToken(sb, "warn+unwind");
            if (!sb.toString().contains("vulkan")) appendWineDebugToken(sb, "warn+vulkan");

            wineDebug = sb.length() > 0 ? sb.toString() : "warn+seh,warn+unwind,warn+vulkan";
        }

        String rootPath = imageFs.getRootDir().getPath();
        FileUtils.clear(imageFs.getTmpDir());

        GuestProgramLauncherComponent guestProgramLauncherComponent = new GuestProgramLauncherComponent();
        guestProgramLauncherComponent.setArm64ecWine(wineInfo != null && wineInfo.isArm64EC());

        if (container != null) {
            if (container.getStartupSelection() == Container.STARTUP_SELECTION_AGGRESSIVE) winHandler.killProcess("services.exe");

            boolean wow64Mode = container.isWoW64Mode();
            // On arm64ec Wine builds, "wine explorer" behaves like a wrapper that starts the system32 explorer
            // and drops extra arguments. We need the Winlator-provided explorer shim at C:\windows\explorer.exe
            // so it can forward "winhandler.exe wfm.exe" and keep the container alive.
            String explorerExe = (wineInfo != null && wineInfo.isArm64EC()) ? " C:\\windows\\explorer.exe" : " explorer";
            String guestExecutable = wineInfo.getExecutable(this, wow64Mode)+ explorerExe +" /desktop=shell,"+xServer.screenInfo+" "+getWineStartCommand();
            guestProgramLauncherComponent.setWoW64Mode(wow64Mode);
            guestProgramLauncherComponent.setGuestExecutable(guestExecutable);

            envVars.putAll(container.getEnvVars());
            if (shortcut != null) envVars.putAll(shortcut.getExtra("envVars"));
            if (!envVars.has("WINEESYNC")) envVars.put("WINEESYNC", "1");

            // Apply Settings-controlled WINEDEBUG after merging env vars, but allow per-container/per-shortcut
            // overrides (Battle.net/WoW can be sensitive to debug output volume).
            if (!envVars.has("WINEDEBUG")) envVars.put("WINEDEBUG", wineDebug);

            boolean enableLogs = enableWineDebug;
            if (enableLogs) setupSessionLogging();

            ArrayList<String> bindingPaths = new ArrayList<>();
            for (String[] drive : container.drivesIterator()) bindingPaths.add(drive[1]);
            guestProgramLauncherComponent.setBindingPaths(bindingPaths.toArray(new String[0]));
            guestProgramLauncherComponent.setFEXCoreVersion(shortcut != null ? shortcut.getExtra("fexcoreVersion", container.getFEXCoreVersion()) : container.getFEXCoreVersion());
            guestProgramLauncherComponent.setFEXCorePreset(shortcut != null ? shortcut.getExtra("fexcorePreset", container.getFEXCorePreset()) : container.getFEXCorePreset());
        }

        environment = new XEnvironment(this, imageFs);
        environment.addComponent(new SysVSharedMemoryComponent(xServer, UnixSocketConfig.createSocket(rootPath, UnixSocketConfig.SYSVSHM_SERVER_PATH)));
        ensureLegacyTmpLink(rootPath, UnixSocketConfig.SYSVSHM_SERVER_PATH);

        environment.addComponent(new XServerComponent(xServer, UnixSocketConfig.createSocket(rootPath, UnixSocketConfig.XSERVER_PATH)));
        ensureLegacyTmpLink(rootPath, UnixSocketConfig.XSERVER_PATH);
        environment.addComponent(new NetworkInfoUpdateComponent());

        if (audioDriver.equals("alsa")) {
            // Use guest-visible socket path for ALSA client.
            String rootPathForGuest = (wineInfo != null && wineInfo.isArm64EC()) ? rootPath : "";
            envVars.put("ANDROID_ALSA_SERVER", rootPathForGuest + UnixSocketConfig.ALSA_SERVER_PATH);
            envVars.put("ANDROID_ASERVER_USE_SHM", "true");
            environment.addComponent(new ALSAServerComponent(
                UnixSocketConfig.createSocket(rootPath, UnixSocketConfig.ALSA_SERVER_PATH)
            ));
            ensureLegacyTmpLink(rootPath, UnixSocketConfig.ALSA_SERVER_PATH);
        }
        else if (audioDriver.equals("pulseaudio")) {
            PulseAudioComponent pulseAudioComponent = new PulseAudioComponent(UnixSocketConfig.createSocket(rootPath, UnixSocketConfig.PULSE_SERVER_PATH));
            envVars.put("PULSE_SERVER", rootPath + UnixSocketConfig.PULSE_SERVER_PATH);
            if (!audioDriverConfig.isEmpty()) {
                envVars.put("PULSE_LATENCY_MSEC", audioDriverConfig.getInt("latencyMillis", 16));
                pulseAudioComponent.setVolume(audioDriverConfig.getFloat("volume", 1.0f));
                pulseAudioComponent.setPerformanceMode(audioDriverConfig.getInt("performanceMode", 1));
            }
            else envVars.put("PULSE_LATENCY_MSEC", (byte)16);
            environment.addComponent(pulseAudioComponent);
        }

        if (graphicsDriver.equals("virgl")) {
            environment.addComponent(new VirGLRendererComponent(xServer, UnixSocketConfig.createSocket(rootPath, UnixSocketConfig.VIRGL_SERVER_PATH)));
        }

        guestProgramLauncherComponent.setEnvVars(envVars);
        guestProgramLauncherComponent.setTerminationCallback((status) -> exit());
        environment.addComponent(guestProgramLauncherComponent);

        if (isGenerateWineprefix()) generateWineprefix();

        // Start the host-side WinHandler server before Wine launches winhandler.exe.
        // Otherwise winhandler.exe may exit early if it can't complete its init handshake.
        winHandler.setOnImeFocusListener((focused, boxName) -> runOnUiThread(() -> {
            if (focused) {
                long now = SystemClock.uptimeMillis();
                if (suppressImeUntilFocusReset) {
                    if (now >= suppressImeAutoShowUntilMs) {
                        suppressImeUntilFocusReset = false;
                    }
                    else {
                    return;
                    }
                }
                if (now < suppressImeAutoShowUntilMs) {
                    return;
                }
                SessionInputExtras.onTextFocus(this, boxName);
                if (wowImeFocused && imeBridgeView != null) {
                    return;
                }
                wowImeFocused = true;
                showSoftKeyboard("ime_focus_true:" + boxName);
            } else {
                suppressImeUntilFocusReset = false;
                wowImeFocused = false;
                suppressImeAutoShowUntilMs = SystemClock.uptimeMillis() + 120L;
                hideSoftKeyboard();
            }
        }));
        winHandler.setOnTextFieldFocusListener((focused, program) ->
                runOnUiThread(() -> onGameTextFieldFocus(focused, program)));
        if (new File(imageFs.getLibDir(), "libfakeinput.so").isFile()) {
            winHandler.setFakeGamepad(FakeGamepadWriter.create(new File(imageFs.getRootDir(), "dev/input")));
        }
        winHandler.start();
        String companionProgram = SessionLaunchExtras.companionProgram(this);
        if (companionProgram != null) winHandler.exec(companionProgram);
        if (wineRequestHandler == null) wineRequestHandler = new WineRequestHandler(this);
        wineRequestHandler.start();
        queueWinHandlerLiteStart();
        environment.startEnvironmentComponents();
        envVars.clear();
        dxwrapperConfig = null;
        audioDriverConfig = null;
    }

    private void ensureLegacyTmpLink(String rootPath, String socketPath) {
        String legacyPath = socketPath.replaceFirst("^/usr/tmp/", "/tmp/");
        if (legacyPath.equals(socketPath)) return;

        File target = new File(rootPath, socketPath);
        File link = new File(rootPath, legacyPath);
        File linkParent = new File(link.getParent());
        if (!linkParent.isDirectory()) linkParent.mkdirs();

        try {
            if (link.exists()) link.delete();
            FileUtils.symlink(target.getPath(), link.getPath());
        }
        catch (Exception ignored) {}
    }

    private void setupUI() {
        FrameLayout rootView = findViewById(R.id.FLXServerDisplay);
        imeBridgeHost = rootView;
        xServerView = new XServerView(this, xServer);
        final GLRenderer renderer = xServerView.getRenderer();
        renderer.setCursorVisible(false);

        if (shortcut != null) {
            if (shortcut.getExtra("forceFullscreen", "0").equals("1")) renderer.setForceFullscreenWMClass(shortcut.wmClass);
            renderer.setUnviewableWMClasses("explorer.exe");
        }

        xServer.setRenderer(renderer);
        rootView.addView(xServerView);
        pictureInPicture = new SessionPictureInPicture(rootView, xServerView);

        globalCursorSpeed = preferences.getFloat("cursor_speed", 1.0f);
        touchpadView = new TouchpadView(this, xServer);
        touchpadView.setSensitivity(globalCursorSpeed);
        boolean icpTapDragMouseGestureEnabled = container != null &&
                "1".equals(container.getExtra(Container.EXTRA_ICP_TAP_DRAG_MOUSE_GESTURE, "0"));
        touchpadView.setTapDragMouseModeEnabled(icpTapDragMouseGestureEnabled);
        if (!(this instanceof XrActivity)) {
            externalMouseCapture = new ExternalMouseCapture(getWindow(), drawerLayout, xServerView, touchpadView,
                    preferences.getBoolean("capture_external_mouse", true));
        }
        touchpadView.setFourFingersTapCallback(() -> {
            if (!drawerLayout.isDrawerOpen(GravityCompat.START)) drawerLayout.openDrawer(GravityCompat.START);
        });
        rootView.addView(touchpadView);

        inputControlsView = new InputControlsView(this);
        inputControlsView.setOverlayOpacity(preferences.getFloat("overlay_opacity", InputControlsView.DEFAULT_OVERLAY_OPACITY));
        inputControlsView.setTouchpadView(touchpadView);
        inputControlsView.setXServer(xServer);
        inputControlsView.setVisibility(View.GONE);
        rootView.addView(inputControlsView);

        boolean performanceOverlay = SessionLaunchExtras.isPerformanceOverlayEnabled(this);
        if ((container != null && container.isShowFPS()) || performanceOverlay) {
            frameRating = new FrameRating(this);
            frameRating.setShowDetails(performanceOverlay);
            rootView.addView(frameRating, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            renderer.setOnFrameRendered(frameRating::onHostFrame);
            PresentExtension presentExtension = xServer.getExtension(PresentExtension.MAJOR_OPCODE);
            if (presentExtension != null) presentExtension.setOnFramePresented(frameRating::onWindowFrame);
        }
        SessionLaunchExtras.onSessionViewsCreated(this, rootView);

        if (shortcut != null) {
            String controlsProfile = shortcut.getExtra("controlsProfile");
            if (!controlsProfile.isEmpty()) {
                ControlsProfile profile = inputControlsManager.getProfile(Integer.parseInt(controlsProfile));
                if (profile != null) {
                    showInputControls(profile);
                    SessionInputExtras.onControlsChosen(this, null, true);
                }
            }
        }

        boolean imeOverlayKeyboard = preferences.getBoolean("ime_overlay_keyboard", false);
        AppUtils.observeSoftKeyboardVisibility(drawerLayout, visible -> {
            if (imeOverlayKeyboard) {
                renderer.setScreenOffsetYRelativeToCursor(false);
            }
            else {
                renderer.setScreenOffsetYRelativeToCursor(visible);
            }

            // A hardware IME can compose text with no on-screen keyboard at all.
            if (!visible && getResources().getConfiguration().keyboard != Configuration.KEYBOARD_QWERTY) {
                destroyImeBridgeView("keyboard_hidden", true);
            }
        });
        // The renderer pans only as far as the keyboard actually reaches.
        drawerLayout.getViewTreeObserver().addOnGlobalLayoutListener(() ->
                renderer.setKeyboardTop(AppUtils.softKeyboardTop(xServerView)));
        setupImeBridge();
    }

    private void setupImeBridge() {
        if (this instanceof XrActivity || imeBridgeHost == null) return;
        ImeBridgeEditText existing = findViewById(R.id.XRTextInput);
        if (existing != null) {
            imeBridgeView = existing;
            configureImeBridgeView(existing);
        }
    }

    private void configureImeBridgeView(ImeBridgeEditText view) {
        if (view == null) return;
        view.setVisibility(View.VISIBLE);
        view.setAlpha(0.0f);
        view.setFocusable(false);
        view.setFocusableInTouchMode(false);
        view.setClickable(false);
        view.setLongClickable(false);
        view.setEnabled(true);
        view.setListener(new ImeBridgeEditText.Listener() {
            @Override
            public void onCommitText(CharSequence text) {
                if (text == null || text.length() == 0 || xServer == null) return;
                if (view.isPrivateInput()) typeSignInText(text);
                else forwardImeCommitToWoW(text);
            }

            @Override
            public void onDeleteSurroundingText(int beforeLength, int afterLength) {
                if (xServer != null) pressKey(XKeycode.KEY_BKSP, Math.min(beforeLength, 64));
            }

            @Override
            public void onSendKeyEvent(KeyEvent event) {
                if (event == null) return;
                // Only non-text navigation is sent here. Text and composition stay in the editor.
                sendKeyToGuest(event);
            }

            @Override
            public boolean onKeyBeforeIme(KeyEvent event) {
                return handleKeyBeforeIme(event);
            }

            @Override
            public boolean isGuestKey(KeyEvent event) {
                return isGuestOnlyKey(event);
            }

            @Override
            public void onEditorAction(int actionCode) {
                submitImeText();
                // WoW focus loss (ime_focus=false) closes the keyboard after submission.
            }

            @Override
            public boolean forwardsComposingText(CharSequence composing) {
                return !view.isPrivateInput() && typesGameText(composing) && !composesBeforeCommit();
            }
        });
    }

    private boolean ensureImeBridgeView() {
        if (this instanceof XrActivity || imeBridgeHost == null) return false;
        if (imeBridgeView != null) return true;

        ImeBridgeEditText view = new ImeBridgeEditText(this);
        view.setId(R.id.XRTextInput);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(1, 1);
        lp.gravity = Gravity.TOP | Gravity.START;
        view.setLayoutParams(lp);
        imeBridgeHost.addView(view);
        imeBridgeView = view;
        configureImeBridgeView(view);
        return true;
    }

    private void forwardImeCommitToWoW(CharSequence text) {
        if (text == null || text.length() == 0 || xServer == null) return;
        final String value = text.toString();

        // Keyboards such as Gboard commit a newline for their Enter key, even
        // when chat was opened manually and no WoW IME focus event arrived.
        if (value.equals("\n") || value.equals("\r") || value.equals("\r\n")) {
            submitImeText();
            return;
        }

        // A focused WoW text field takes key presses, which stay in order with Backspace and
        // Enter. Pasting waits on the clipboard, so Enter could send chat before its last words.
        if (!wowImeFocused && typesGameText(value)) {
            if (!guestInput.appendToWaitingPaste(value)) typeKeys(value);
            return;
        }

        // Keep legacy behavior for non-WoW paths (notepad etc): send text as-is.
        if (!wowImeFocused) {
            guestInput.paste(value);
            return;
        }

        final int len = value.length();
        int segmentStart = 0;

        for (int i = 0; i < len; i++) {
            char ch = value.charAt(i);
            if (ch != '\n' && ch != '\r') continue;

            if (i > segmentStart) {
                sendImeTextToBridge(value.substring(segmentStart, i), false);
            }
            sendImeTextToBridge("", true);
            segmentStart = i + 1;

            if (ch == '\r' && segmentStart < len && value.charAt(segmentStart) == '\n') {
                segmentStart++;
                i++;
            }
        }

        if (segmentStart < len) {
            sendImeTextToBridge(value.substring(segmentStart), false);
        }
    }

    private void submitImeText() {
        if (xServer == null) return;
        if (wowImeFocused) sendImeTextToBridge("", true);
        else pressKey(XKeycode.KEY_ENTER, 1);
    }

    /**
     * Battle.net sign-in text goes in as ordinary key presses, like a hardware keyboard,
     * so passwords typed with keyboard characters skip the Wine and Android clipboard.
     */
    private void typeSignInText(CharSequence text) {
        if (!typeKeys(text)) {
            // Characters without a key on the virtual keyboard keep the paste path.
            guestInput.paste(text.toString());
        }
    }

    /** Types text as key presses. Returns false, typing nothing, when a character has no key. */
    private boolean typeKeys(CharSequence text) {
        KeyEvent[] events = keyEventsFor(text);
        if (events == null) return false;
        guestInput.press(() -> {
            // The guest's own Caps Lock flips the case of every letter key.
            boolean capsLock = xServer.keyboard.getModifiersMask().isSet(
                    Keyboard.getModifierFlag(XKeycode.KEY_CAPS_LOCK.id));
            KeyEvent[] keys = capsLock ? keyEventsFor(swapCase(text)) : events;
            for (KeyEvent event : keys != null ? keys : events) xServer.keyboard.onKeyEvent(event);
        });
        return true;
    }

    private static String swapCase(CharSequence text) {
        StringBuilder swapped = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            swapped.append(Character.isUpperCase(ch) ? Character.toLowerCase(ch) : Character.toUpperCase(ch));
        }
        return swapped.toString();
    }

    /** Sends a key press or release as it is. Returns false for a key the guest does not have. */
    private boolean sendKeyToGuest(KeyEvent event) {
        if (xServer == null || ExternalController.isGameController(event.getDevice())
                || !xServer.keyboard.hasKey(event.getKeyCode())) return false;
        // A repeat never presses a key again. One that began in the text field, such as the Enter
        // that sent a message, must not reach the game after the field closes.
        if (event.getRepeatCount() > 0) return true;
        if (event.getAction() == KeyEvent.ACTION_DOWN) guestKeysDown.add(event.getKeyCode());
        else guestKeysDown.remove(event.getKeyCode());
        guestInput.press(() -> xServer.keyboard.onKeyEvent(event));
        return true;
    }

    /**
     * Keys around the moment a WoW text field opens or closes. A key pressed in the game is
     * released there even if chat opened in between, and once the field has closed the game
     * gets its keys back without waiting for the editor to go away.
     */
    private boolean handleKeyBeforeIme(KeyEvent event) {
        if (ExternalController.isGameController(event.getDevice())) return false;
        boolean heldInGuest = guestKeysDown.contains(event.getKeyCode());
        if (editorFollowsGameField && !gameTextFieldFocused) return sendKeyToGuest(event);
        // The input method still sees the release, since a modifier can switch its language.
        if (heldInGuest && event.getAction() == KeyEvent.ACTION_UP) sendKeyToGuest(event);
        return heldInGuest && event.getRepeatCount() > 0;
    }

    /** Shortcuts, modifiers and function keys that type nothing keep working in a WoW text field. */
    private boolean isGuestOnlyKey(KeyEvent event) {
        if (!editorFollowsGameField || xServer == null || !xServer.keyboard.hasKey(event.getKeyCode())) return false;
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_SHIFT_LEFT:
            case KeyEvent.KEYCODE_SHIFT_RIGHT:
                // Typed text brings its own Shift.
                return false;
            case KeyEvent.KEYCODE_DEL:
                return event.isCtrlPressed() || event.isAltPressed();
            default:
                return event.getUnicodeChar() == 0;
        }
    }

    private KeyEvent[] keyEventsFor(CharSequence text) {
        if (text == null || text.length() == 0 || xServer == null) return null;
        if (virtualKeyCharacterMap == null) virtualKeyCharacterMap = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD);
        KeyEvent[] events = virtualKeyCharacterMap.getEvents(text.toString().toCharArray());
        if (events == null) return null;
        for (KeyEvent event : events) {
            if (!xServer.keyboard.hasKey(event.getKeyCode())) return null;
        }
        return events;
    }

    /** Whether a WoW text field, such as the chat box, has focus right now. */
    public boolean isGameTextFieldFocused() {
        return gameTextFieldFocused;
    }

    /** WoW text typed live as key presses: only inside a focused WoW field, and only typeable text. */
    private boolean typesGameText(CharSequence text) {
        return gameTextFieldFocused && keyEventsFor(text) != null;
    }

    /** Chinese and Japanese keyboards spell a word in Latin letters before turning it into characters. */
    private boolean composesBeforeCommit() {
        InputMethodManager imm = (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        InputMethodSubtype subtype = imm == null ? null : imm.getCurrentInputMethodSubtype();
        if (subtype == null) return false;
        String language = subtype.getLanguageTag();
        if (language == null || language.isEmpty()) language = subtype.getLocale();
        language = language == null ? "" : language.toLowerCase(Locale.ROOT);
        return language.startsWith("zh") || language.startsWith("ja");
    }

    private void pressKey(XKeycode keycode, int count) {
        guestInput.press(() -> {
            for (int i = 0; i < count; i++) {
                xServer.injectKeyPress(keycode);
                xServer.injectKeyRelease(keycode);
            }
        });
    }

    /** A controller asked for the keyboard (Battle.net's controller bridge). */
    public void showKeyboardForController() {
        runOnUiThread(() -> showSoftKeyboard("controller"));
    }

    /** Battle.net's email or password form appeared or went away; called from any thread. */
    public void setBattleNetSignInFormShown(boolean shown) {
        runOnUiThread(() -> {
            battleNetSignInShown = shown;
            signInKeyboardPending = false;
            if (wowImeFocused) return;
            if (shown) {
                // The launcher may still be bringing the session to the front.
                if (hasWindowFocus()) showSoftKeyboard("battle_net_sign_in");
                else signInKeyboardPending = true;
            }
            else if (imeBridgeView != null && imeBridgeView.isPrivateInput()) hideSoftKeyboard();
        });
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && signInKeyboardPending) {
            signInKeyboardPending = false;
            if (battleNetSignInShown && !wowImeFocused) showSoftKeyboard("battle_net_sign_in");
        }
        if (hasFocus && imeBridgeView != null && imeBridgeView.hasFocus()) requestImeKeyboard(imeBridgeView);
        if (externalMouseCapture != null) externalMouseCapture.onWindowFocusChanged(hasFocus);
    }

    @Override
    public void onPointerCaptureChanged(boolean hasCapture) {
        super.onPointerCaptureChanged(hasCapture);
        if (externalMouseCapture != null) externalMouseCapture.onPointerCaptureChanged(hasCapture);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (imeBridgeView != null && imeBridgeView.hasFocus()) requestImeKeyboard(imeBridgeView);
    }

    private void sendImeTextToBridge(String text, boolean submit) {
        String safeText = text == null ? "" : text;
        if (safeText.isEmpty() && !submit) return;
        if (winHandler != null && winHandler.imeCommitText(safeText, submit)) {
            return;
        }
    }

    private void queueWinHandlerLiteStart() {
        if (winHandler == null || winHandlerLiteLaunchQueued) return;
        winHandler.exec(WINHANDLER_LITE_GUEST_PATH);
        winHandlerLiteLaunchQueued = true;
    }

    private void showSoftKeyboard(String reason) {
        if (this instanceof XrActivity) {
            AppUtils.showKeyboard(this);
            return;
        }

        if (!ensureImeBridgeView()) {
            AppUtils.showKeyboard(this);
            return;
        }

        editorFollowsGameField = gameTextFieldFocused;
        onScreenKeyboardWanted = !reason.equals("text_field") || !hasHardwareKeyboard();
        imeBridgeView.resetText();
        boolean privateInput = battleNetSignInShown && !wowImeFocused;
        boolean modeChanged = imeBridgeView.isPrivateInput() != privateInput;
        if (modeChanged) imeBridgeView.setPrivateInput(privateInput);
        imeBridgeView.setFocusable(true);
        imeBridgeView.setFocusableInTouchMode(true);
        imeBridgeView.requestFocus();
        InputMethodManager imm = (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && modeChanged) imm.restartInput(imeBridgeView);
        requestImeKeyboard(imeBridgeView);
    }

    private void requestImeKeyboard(ImeBridgeEditText view) {
        if (!onScreenKeyboardWanted) return;
        // Wait for the focused editor to be served, including after DeX changes window focus.
        view.post(() -> {
            if (view != imeBridgeView || !view.hasFocus() || !hasWindowFocus()) return;
            InputMethodManager imm = (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(view, 0);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController controller = view.getWindowInsetsController();
                if (controller != null) controller.show(WindowInsets.Type.ime());
            }
        });
    }

    /**
     * WoW gives its window an input context while one of its text fields, such as the chat
     * box, has focus. The patched win32u.so reports that, so the keyboard opens with the
     * field and closes when typing ends, without detecting chat ourselves.
     */
    private void onGameTextFieldFocus(boolean focused, String program) {
        if (program == null || !program.toLowerCase(Locale.ROOT).startsWith("wow")) return;
        Log.i(TAG_GUEST_DEBUG, "Text field " + (focused ? "focused" : "left") + " in " + program);
        // WoW switches the context on and off many times while it loads, and a field can hand
        // focus straight to another one. Act on the state once it has settled.
        gameTextFieldFocused = focused;
        if (!focused) guestInput.dropWaitingPastes();
        View root = getWindow().getDecorView();
        root.removeCallbacks(applyGameTextFieldFocus);
        root.postDelayed(applyGameTextFieldFocus, focused && hasHardwareKeyboard()
                ? TEXT_FIELD_HARDWARE_SETTLE_MS : TEXT_FIELD_SETTLE_MS);
    }

    private boolean hasHardwareKeyboard() {
        return getResources().getConfiguration().hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO;
    }

    private void applyGameTextFieldFocus() {
        if (wowImeFocused) return;
        if (!gameTextFieldFocused) {
            if (imeBridgeView != null && !imeBridgeView.isPrivateInput()) hideSoftKeyboard();
            return;
        }
        // Hardware keys reach Android's input method only through a focused editor. Without one
        // the language key does nothing and Korean, Chinese or Japanese cannot be composed.
        // The on-screen keyboard stays away then. The menu's Keyboard still opens it.
        if (!hasHardwareKeyboard()) SessionInputExtras.onGameTextField(this);
        if (imeBridgeView != null && imeBridgeView.hasFocus()) {
            editorFollowsGameField = true;
            return;
        }
        suppressImeUntilFocusReset = false;
        showSoftKeyboard("text_field");
    }

    private void hideSoftKeyboard() {
        forceCloseImeSession("hide_soft_keyboard_pre", false);
        destroyImeBridgeView("hide_soft_keyboard", false);
    }

    private void destroyImeBridgeView(String reason, boolean blockUntilFocusReset) {
        ImeBridgeEditText view = imeBridgeView;
        if (blockUntilFocusReset) {
            suppressImeUntilFocusReset = true;
            long now = SystemClock.uptimeMillis();
            // Fallback: if WoW/Lua doesn't send ime_focus=false, don't block auto-show forever.
            suppressImeAutoShowUntilMs = Math.max(suppressImeAutoShowUntilMs, now + 1200L);
        }

        forceCloseImeSession("destroy:" + reason, true);

        if (view == null) {
            return;
        }

        view.setListener(null);
        view.clearFocus();
        view.setEnabled(false);
        view.setFocusable(false);
        view.setFocusableInTouchMode(false);
        view.setVisibility(View.GONE);

        ViewGroup parent = (ViewGroup)view.getParent();
        if (parent != null) parent.removeView(view);

        imeBridgeView = null;
        editorFollowsGameField = false;
        wowImeFocused = false;
    }

    private void forceCloseImeSession(String reason, boolean scheduleSecondPass) {
        InputMethodManager imm = (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        View bridge = imeBridgeView;
        if (imm != null) {
            if (bridge != null && bridge.getWindowToken() != null) {
                imm.hideSoftInputFromWindow(bridge.getWindowToken(), 0);
            }
            if (drawerLayout != null && drawerLayout.getWindowToken() != null) {
                imm.hideSoftInputFromWindow(drawerLayout.getWindowToken(), 0);
                imm.restartInput(drawerLayout);
            }
        }

        if (drawerLayout != null) {
            drawerLayout.setFocusableInTouchMode(true);
            drawerLayout.requestFocus();
        }
        if (xServerView != null) {
            xServerView.setFocusableInTouchMode(true);
            xServerView.requestFocus();
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) controller.hide(WindowInsets.Type.ime());
        }

        if (scheduleSecondPass && drawerLayout != null) {
            drawerLayout.postDelayed(() -> forceCloseImeSession(reason + ":second_pass", false), 100L);
        }
    }

    private void showInputControlsDialog() {
        final ContentDialog dialog = new ContentDialog(this, R.layout.input_controls_dialog);
        dialog.setTitle(R.string.input_controls);
        dialog.setIcon(R.drawable.icon_input_controls);

        final Spinner sProfile = dialog.findViewById(R.id.SProfile);
        Runnable loadProfileSpinner = () -> {
            ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles(true);
            ArrayList<String> profileItems = new ArrayList<>();
            int selectedPosition = 0;
            profileItems.add("-- "+getString(R.string.disabled)+" --");
            for (int i = 0; i < profiles.size(); i++) {
                ControlsProfile profile = profiles.get(i);
                ControlsProfile activeProfile = inputControlsView.getProfile();
                if (activeProfile != null && profile.id == activeProfile.id) selectedPosition = i + 1;
                profileItems.add(profile.getName());
            }

            sProfile.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, profileItems));
            sProfile.setSelection(selectedPosition);
        };
        loadProfileSpinner.run();

        final CheckBox cbRelativeMouseMovement = dialog.findViewById(R.id.CBRelativeMouseMovement);
        cbRelativeMouseMovement.setChecked(xServer.isRelativeMouseMovement());

        final CheckBox cbShowTouchscreenControls = dialog.findViewById(R.id.CBShowTouchscreenControls);
        cbShowTouchscreenControls.setChecked(inputControlsView.isShowTouchscreenControls());

        final CheckBox cbIcpTapDragMouseGestureRuntime = dialog.findViewById(R.id.CBIcpTapDragMouseGestureRuntime);
        cbIcpTapDragMouseGestureRuntime.setChecked(touchpadView.isTapDragMouseModeEnabled());

        dialog.findViewById(R.id.BTSettings).setOnClickListener((v) -> {
            int position = sProfile.getSelectedItemPosition();
            ControlsProfile activeProfile = inputControlsView.getProfile();
            final int activeProfileId = activeProfile != null ? activeProfile.id : 0;
            final boolean showTouchscreenControls = inputControlsView.isShowTouchscreenControls();
            Intent intent = new Intent(this, MainActivity.class);
            intent.putExtra("edit_input_controls", true);
            intent.putExtra("selected_profile_id", position > 0 ? inputControlsManager.getProfiles().get(position - 1).id : 0);
            editInputControlsCallback = () -> {
                // Release the old state before replacing its elements and bindings.
                if (activeProfile != null && activeProfile.isVirtualGamepad()) {
                    activeProfile.getGamepadState().copy(new GamepadState());
                    winHandler.onVirtualGamepadInput(activeProfile.getGamepadState());
                }
                hideInputControls();
                inputControlsManager.loadProfiles(true);
                ControlsProfile updatedProfile = inputControlsManager.getProfile(activeProfileId);
                if (updatedProfile != null) {
                    inputControlsView.setShowTouchscreenControls(showTouchscreenControls);
                    showInputControls(updatedProfile);
                }
                inputControlsView.setOverlayOpacity(preferences.getFloat("overlay_opacity", InputControlsView.DEFAULT_OVERLAY_OPACITY));
                SessionInputExtras.onSessionResumed(this);
                loadProfileSpinner.run();
            };
            startActivityForResult(intent, MainActivity.EDIT_INPUT_CONTROLS_REQUEST_CODE);
        });

        dialog.setOnConfirmCallback(() -> {
            ControlsProfile previousProfile = inputControlsView.getProfile();
            boolean previousShown = inputControlsView.isShowTouchscreenControls();
            xServer.setRelativeMouseMovement(cbRelativeMouseMovement.isChecked());
            inputControlsView.setShowTouchscreenControls(cbShowTouchscreenControls.isChecked());
            boolean tapDragGestureEnabled = cbIcpTapDragMouseGestureRuntime.isChecked();
            touchpadView.setTapDragMouseModeEnabled(tapDragGestureEnabled);
            if (container != null) {
                container.putExtra(Container.EXTRA_ICP_TAP_DRAG_MOUSE_GESTURE, tapDragGestureEnabled ? "1" : "0");
                container.saveData();
            }
            int position = sProfile.getSelectedItemPosition();
            if (position > 0) {
                showInputControls(inputControlsManager.getProfiles().get(position - 1));
            }
            else hideInputControls();
            SessionInputExtras.onControlsChosen(this, previousProfile, previousShown);
        });

        dialog.show();
    }

    public void showInputControls(ControlsProfile profile) {
        inputControlsView.setVisibility(View.VISIBLE);
        inputControlsView.requestFocus();
        inputControlsView.setProfile(profile);

        touchpadView.setSensitivity(profile.getCursorSpeed() * globalCursorSpeed);
        touchpadView.setPointerButtonRightEnabled(false);

        inputControlsView.invalidate();
    }

    public void hideInputControls() {
        inputControlsView.setShowTouchscreenControls(true);
        inputControlsView.setVisibility(View.GONE);
        inputControlsView.setProfile(null);

        touchpadView.setSensitivity(globalCursorSpeed);
        touchpadView.setPointerButtonLeftEnabled(true);
        touchpadView.setPointerButtonRightEnabled(true);

        inputControlsView.invalidate();
    }

    private void extractGraphicsDriverFiles() {
        String cacheId = graphicsDriver;
        if (graphicsDriver.equals("wrapper")) {
            cacheId += "-" + graphicsDriverConfig;
        }
        else if (graphicsDriver.equals("virgl")) {
            cacheId += "-"+DefaultVersion.VIRGL;
        }

        boolean changed = !cacheId.equals(container.getExtra("graphicsDriver"));
        File rootDir = imageFs.getRootDir();
        File libDir = imageFs.getLibDir();

        if (changed) {
            FileUtils.delete(new File(libDir, "libvulkan_freedreno.so"));
            FileUtils.delete(new File(libDir, "libvulkan_vortek.so"));
            FileUtils.delete(new File(libDir, "libGL.so.1.7.0"));
            File icdDir = new File(rootDir, "/usr/share/vulkan/icd.d");
            FileUtils.delete(icdDir);
            icdDir.mkdirs();
            container.putExtra("graphicsDriver", cacheId);
            container.saveData();
        }

        if (graphicsDriver.equals("wrapper")) {
            // Vanilla-aligned: Vulkan wrapper ICD + Adrenotools Turnip bundle.
            ensureVulkanWrapperInstalled(rootDir);
            envVars.put("VK_ICD_FILENAMES", rootDir.getPath() + "/usr/share/vulkan/icd.d/wrapper_icd.aarch64.json");

            if (dxwrapper != null && dxwrapper.startsWith("dxvk")) {
                DXVKConfigDialog.setEnvVars(this, dxwrapperConfig, envVars);
                boolean enableDxvkLog = preferences.getBoolean("enable_dxvk_log", false);
                if (enableDxvkLog) {
                    if (!envVars.has("DXVK_LOG_PATH")) envVars.put("DXVK_LOG_PATH", "W:\\\\");
                    if (!envVars.has("DXVK_LOG_LEVEL")) envVars.put("DXVK_LOG_LEVEL", "info");
                }
            }
            if ("vkd3d".equals(dxwrapper) || "dxvk+vkd3d".equals(dxwrapper)) {
                envVars.put("VKD3D_FEATURE_LEVEL", "12_1");
            }

            ParsedConfig cfg = ParsedConfig.parseSemicolonList(graphicsDriverConfig);

            // Adrenotools driver bundle version (e.g. "turnip26.0.0"). Turnip only drives Adreno;
            // elsewhere the wrapper falls back to the system libvulkan.so.
            // The wehavephones flavor picks the driver per device (device rules); this thread is the
            // background setup executor, so the plan may block on driver extraction and the probe.
            GraphicsPlan plan = SessionLaunchExtras.graphicsPlan(this);
            if (plan != null) {
                Log.i(TAG_GUEST_DEBUG, "Graphics plan: rule=" + plan.ruleId + " profile=" + plan.profileName +
                    " (" + plan.profileStatus + ") driver=" + plan.driverId + " adrenotools=" + plan.useAdrenotools +
                    " compatLayer=" + plan.vulkanCompatLayer + " rules=" + plan.rulesSource + " v" + plan.rulesVersion);
                if (!envVars.has("ADRENOTOOLS_DRIVER_PATH") && !envVars.has("ADRENOTOOLS_DRIVER_NAME") && plan.useAdrenotools) {
                    new AdrenotoolsManager(this).setDriverById(envVars, imageFs, plan.driverId);
                }
                for (Map.Entry<String, String> entry : plan.env.entrySet()) {
                    if (!envVars.has(entry.getKey())) envVars.put(entry.getKey(), entry.getValue());
                }
            }
            else if (!envVars.has("ADRENOTOOLS_DRIVER_PATH") && !envVars.has("ADRENOTOOLS_DRIVER_NAME") &&
                GPUInformation.mayBeAdreno(this)) {
                String driverId = cfg.get("version", "turnip" + DefaultVersion.ADRENOTOOLS_TURNIP);
                new AdrenotoolsManager(this).setDriverById(envVars, imageFs, driverId);
            }

            // PowerVR (Pixel 11) workarounds. Only a PowerVR plan, or WEHAVEPHONES_POWERVR=1
            // for testing, turns these on, so every other GPU keeps its usual session.
            if ((plan != null && plan.powervr) || "1".equals(envVars.get("WEHAVEPHONES_POWERVR"))) {
                applyPowerVrWorkarounds(envVars, rootDir);
            }

            // Vulkan version exposed by wrapper (vanilla uses 1.3.x).
            if (!envVars.has("WRAPPER_VK_VERSION")) {
                envVars.put("WRAPPER_VK_VERSION", computeWrapperVkVersion(cfg.get("vulkanVersion", "1.3")));
            }

            envVars.put("GALLIUM_DRIVER", "zink");
            if (!envVars.has("MESA_VK_WSI_PRESENT_MODE")) {
                envVars.put("MESA_VK_WSI_PRESENT_MODE", cfg.get("presentMode", "mailbox"));
            }

            if (!envVars.has("WRAPPER_EXTENSION_BLACKLIST")) {
                envVars.put("WRAPPER_EXTENSION_BLACKLIST", cfg.get("blacklistedExtensions", ""));
            }
            if (!envVars.has("WRAPPER_RESOURCE_TYPE")) {
                envVars.put("WRAPPER_RESOURCE_TYPE", cfg.get("resourceType", "auto"));
            }
            if (!envVars.has("WRAPPER_DISABLE_PRESENT_WAIT")) {
                envVars.put("WRAPPER_DISABLE_PRESENT_WAIT", cfg.get("disablePresentWait", "0"));
            }

            // BCN emulation (vanilla defaults).
            if (!envVars.has("ENABLE_BCN_COMPUTE")) envVars.put("ENABLE_BCN_COMPUTE", "1");
            if (!envVars.has("BCN_COMPUTE_AUTO")) envVars.put("BCN_COMPUTE_AUTO", "1");
            if (!envVars.has("WRAPPER_EMULATE_BCN")) envVars.put("WRAPPER_EMULATE_BCN", "3");
            if (!envVars.has("WRAPPER_USE_BCN_CACHE")) envVars.put("WRAPPER_USE_BCN_CACHE", cfg.get("bcnEmulationCache", "0"));

            if (!envVars.has("WRAPPER_MAX_IMAGE_COUNT")) envVars.put("WRAPPER_MAX_IMAGE_COUNT", "0");

            // Pixel 8a (Mali-G715): without this layer DXVK sees no BCn support and
            // its uploads skip the emulation, so WoW cannot draw its textures.
            if (plan != null ? plan.vulkanCompatLayer : !GPUInformation.mayBeAdreno(this)) VulkanCompatLayer.install(this, rootDir, envVars);

            boolean enableWrapperLog = preferences.getBoolean("enable_wrapper_log", false);
            if (enableWrapperLog) {
                if (!envVars.has("WRAPPER_LOG_FILE")) envVars.put("WRAPPER_LOG_FILE", new File(SessionLogs.prepareLogDir(imageFs), "wrapper.log").getAbsolutePath());
                if (!envVars.has("WRAPPER_LOG_LEVEL")) envVars.put("WRAPPER_LOG_LEVEL", preferences.getString("wrapper_log_level", "debug"));
            }

            // Turnip stability: prefer system memory path (Ludashi default is noconform,sysmem).
            String tuDebug = envVars.get("TU_DEBUG");
            if (tuDebug == null) tuDebug = "";
            if (tuDebug.isEmpty()) tuDebug = "noconform";
            if (!tuDebug.contains("sysmem")) tuDebug = tuDebug + ",sysmem";
            envVars.put("TU_DEBUG", tuDebug);

            boolean useDRI3 = preferences.getBoolean("use_dri3", true);
            if (!useDRI3) {
                envVars.put("MESA_VK_WSI_PRESENT_MODE", "immediate");
                if (!envVars.has("MESA_VK_WSI_DEBUG")) envVars.put("MESA_VK_WSI_DEBUG", "sw");
            }

            if (changed) {
                ensureVulkanWrapperInstalled(rootDir);
            }

            // Ludashi: on first boot, extract arm64ec Zink DLL overrides into the prefix (non-Mali).
            if (firstTimeBoot && wineInfo != null && wineInfo.isArm64EC() &&
                !GPUInformation.getRenderer(this).contains("Mali")) {
                TarCompressorUtils.extract(
                    TarCompressorUtils.Type.ZSTD,
                    this,
                    "graphics_driver/zink_dlls.tzst",
                    new File(rootDir, ImageFs.WINEPREFIX + "/drive_c/windows")
                );
            }
        }
        else if (graphicsDriver.equals("virgl")) {
            envVars.put("GALLIUM_DRIVER", "virpipe");
            envVars.put("VIRGL_NO_READBACK", "true");
            envVars.put("VIRGL_SERVER_PATH", UnixSocketConfig.VIRGL_SERVER_PATH);
            envVars.put("MESA_EXTENSION_OVERRIDE", "-GL_EXT_vertex_array_bgra");
            envVars.put("MESA_GL_VERSION_OVERRIDE", "3.1");
            if (changed) TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "graphics_driver/virgl-"+DefaultVersion.VIRGL+".tzst", rootDir);
        }
    }

    private static void appendWineDebugToken(StringBuilder sb, String token) {
        if (token == null) return;
        String t = token.trim();
        if (t.isEmpty()) return;
        if (sb.length() > 0) sb.append(',');
        sb.append(t);
    }

    /**
     * Session setup for PowerVR GPUs (Pixel 11 with the C-Series GPU).
     * <ul>
     * <li>Its system driver leaves NULL device slots when libvulkan_wrapper.so asks for 16
     * physical devices, which crashed Wine at startup. The wrapper loads the system driver
     * through a small proxy that asks for the real count first.</li>
     * <li>Battle.net starts WoW without -d3d11, and on a first run WoW picks D3D12 when
     * d3d12.dll loads. vkd3d-proton hangs the PowerVR queue, so D3D12 is turned off.</li>
     * <li>Its buffers are not CPU coherent. DRI3 frames are read under a fresh lock for each
     * copy, and windows keep the plain uploaded texture instead of a shared hardware buffer
     * that stayed locked for good, which showed stale lines and stripes.</li>
     * </ul>
     */
    private void applyPowerVrWorkarounds(EnvVars envVars, File rootDir) {
        envVars.put("WEHAVEPHONES_POWERVR", "1");
        String nativeLibDir = getApplicationInfo().nativeLibraryDir;
        File sysvkHook = new File(nativeLibDir, "libwehavephones_sysvk_hook.so");
        File sysvkProxy = new File(nativeLibDir, "libwehavephones_sysvk_proxy.so");
        if (!envVars.has("ADRENOTOOLS_DRIVER_PATH") && !envVars.has("ADRENOTOOLS_DRIVER_NAME")
                && !envVars.has("WEHAVEPHONES_SYSVK_PROXY") && sysvkHook.isFile() && sysvkProxy.isFile()) {
            File tmpDir = new File(rootDir, "usr/tmp");
            tmpDir.mkdirs();
            envVars.put("ADRENOTOOLS_DRIVER_PATH", tmpDir.getAbsolutePath());
            envVars.put("ADRENOTOOLS_HOOKS_PATH", imageFs.getLibDir().getAbsolutePath());
            envVars.put("WEHAVEPHONES_SYSVK_PROXY", sysvkProxy.getAbsolutePath());
        }

        String overrides = envVars.get("WINEDLLOVERRIDES");
        if (overrides.isEmpty()) envVars.put("WINEDLLOVERRIDES", "d3d12,d3d12core=d");
        else if (!overrides.contains("d3d12")) envVars.put("WINEDLLOVERRIDES", overrides + ";d3d12,d3d12core=d");

        GPUImage.setLockPerCopy(true);
        PresentExtension present = xServer.getExtension(PresentExtension.MAJOR_OPCODE);
        if (present != null) present.setUploadWindowTexture(true);
        Log.i(TAG_GUEST_DEBUG, "PowerVR workarounds: sysvkProxy=" + envVars.has("WEHAVEPHONES_SYSVK_PROXY")
                + " WINEDLLOVERRIDES=" + envVars.get("WINEDLLOVERRIDES"));
    }

    private static String computeWrapperVkVersion(String vulkanVersion) {
        if (vulkanVersion == null) return "1.3.335";
        String v = vulkanVersion.trim();
        // Vanilla's config stores "1.3" and runtime ends up using "1.3.335".
        if (v.equals("1.3")) return "1.3.335";
        if (v.equals("1.4")) return "1.4.335";
        // If an exact version is already provided, keep it.
        if (v.matches("^\\d+\\.\\d+\\.\\d+$")) return v;
        return "1.3.335";
    }

    private static final class ParsedConfig {
        private final java.util.HashMap<String, String> map = new java.util.HashMap<>();

        static ParsedConfig parseSemicolonList(String data) {
            ParsedConfig cfg = new ParsedConfig();
            if (data == null) return cfg;
            String s = data.trim();
            if (s.isEmpty()) return cfg;
            String[] parts = s.split(";");
            for (String part : parts) {
                if (part == null) continue;
                String p = part.trim();
                if (p.isEmpty()) continue;
                int idx = p.indexOf('=');
                if (idx <= 0) continue;
                String k = p.substring(0, idx).trim();
                String v = p.substring(idx + 1).trim();
                if (!k.isEmpty()) cfg.map.put(k, v);
            }
            return cfg;
        }

        String get(String key, String fallback) {
            String v = map.get(key);
            return v != null ? v : fallback;
        }
    }

    private void ensureTurnipIcdJson(File rootDir) {
        if (rootDir == null) return;
        File icdFile = new File(rootDir, "usr/share/vulkan/icd.d/freedreno_icd.aarch64.json");
        if (!icdFile.isFile()) return;

        File libFile = new File(rootDir, "usr/lib/libvulkan_freedreno.so");
        String expectedLibPath = libFile.getAbsolutePath();

        try {
            JSONObject json = new JSONObject(FileUtils.readString(icdFile));
            JSONObject icd = json.optJSONObject("ICD");
            if (icd == null) return;
            String current = icd.optString("library_path", "");
            if (expectedLibPath.equals(current)) return;
            icd.put("library_path", expectedLibPath);
            // Keep it pretty for on-device inspection.
            FileUtils.writeString(icdFile, json.toString(4));
        }
        catch (JSONException ignored) {}
    }

    private void ensureVulkanWrapperInstalled(File rootDir) {
        if (rootDir == null) return;

        File wrapperLib = new File(rootDir, "usr/lib/libvulkan_wrapper.so");
        File wrapperIcd = new File(rootDir, "usr/share/vulkan/icd.d/wrapper_icd.aarch64.json");
        File freedrenoLib = new File(rootDir, "usr/lib/libvulkan_freedreno.so");
        File glapiLib = new File(rootDir, "usr/lib/libglapi.so.0.0.0");
        File glLib = new File(rootDir, "usr/lib/libGL.so.1.5.0");

        // If wrapper is missing (or a partial extract happened), re-extract the bundle.
        if (!wrapperLib.isFile() || !wrapperIcd.isFile()) {
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "graphics_driver/wrapper.tzst", rootDir);
        }
        // Ensure the Mesa driver + GL helper libs exist (used by wrapper + zink).
        if (!freedrenoLib.isFile() || !glapiLib.isFile() || !glLib.isFile()) {
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "graphics_driver/extra_libs.tzst", rootDir);
        }
        // Vulkan layers used by the wrapper stack, extracted after extra_libs.tzst
        // so its patched BCn layer replaces the leaking one that archive carries.
        TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "layers.tzst", rootDir);

        // Keep freedreno ICD JSON consistent in case something still references it.
        ensureTurnipIcdJson(rootDir);
    }

    private void showTouchpadHelpDialog() {
        ContentDialog dialog = new ContentDialog(this, R.layout.touchpad_help_dialog);
        dialog.setTitle(R.string.touchpad_help);
        dialog.setIcon(R.drawable.icon_help);
        dialog.findViewById(R.id.BTCancel).setVisibility(View.GONE);
        dialog.show();
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (externalMouseCapture != null) externalMouseCapture.onPointerEvent(event);
        boolean handledByWinHandler = winHandler.onGenericMotionEvent(event);
        if (handledByWinHandler) SessionInputExtras.onControllerInput(this);
        return WinHandler.dispatchGenericMotion(handledByWinHandler,
                () -> !touchpadView.onExternalMouseEvent(event) && super.dispatchGenericMotionEvent(event));
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (imeBridgeView != null && imeBridgeView.hasFocus()
                && !ExternalController.isGameController(event.getDevice())) {
            // Android's editor owns text keys while composing. Injecting them into X11 as well
            // leaks Latin keys and can submit chat before the last Korean syllable is committed.
            return super.dispatchKeyEvent(event);
        }
        boolean handledByInputControls = inputControlsView.onKeyEvent(event);
        boolean handledByWinHandler = !handledByInputControls && winHandler.onKeyEvent(event);
        if (handledByWinHandler) SessionInputExtras.onControllerInput(this);
        boolean handledByKeyboard = !handledByInputControls && !handledByWinHandler && sendKeyToGuest(event);
        boolean handledByControllers = handledByInputControls || handledByWinHandler || handledByKeyboard;
        boolean handledBySystem = !ExternalController.isGameController(event.getDevice()) && super.dispatchKeyEvent(event);
        return handledByControllers || handledBySystem;
    }

    public InputControlsView getInputControlsView() {
        return inputControlsView;
    }

    public InputControlsManager getInputControlsManager() {
        return inputControlsManager;
    }

    private void generateWineprefix() {
        Intent intent = getIntent();

        final File rootDir = imageFs.getRootDir();
        final File installedWineDir = imageFs.getInstalledWineDir();
        wineInfo = intent.getParcelableExtra("wine_info");
        envVars.put("WINEARCH", wineInfo.isWin64() ? "win64" : "win32");
        imageFs.setWinePath(wineInfo.path);

        final File containerPatternDir = new File(installedWineDir, "/preinstall/container-pattern");
        if (containerPatternDir.isDirectory()) FileUtils.delete(containerPatternDir);
        containerPatternDir.mkdirs();

        File linkFile = new File(rootDir, ImageFs.HOME_PATH);
        linkFile.delete();
        FileUtils.symlink(".."+FileUtils.toRelativePath(rootDir.getPath(), containerPatternDir.getPath()), linkFile.getPath());

        GuestProgramLauncherComponent guestProgramLauncherComponent = environment.getComponent(GuestProgramLauncherComponent.class);
        String explorerExe = (wineInfo != null && wineInfo.isArm64EC()) ? " C:\\windows\\explorer.exe" : " explorer";
        guestProgramLauncherComponent.setGuestExecutable(wineInfo.getExecutable(this, false)+ explorerExe +" /desktop=shell,"+Container.DEFAULT_SCREEN_SIZE+" winecfg");

        final PreloaderDialog preloaderDialog = new PreloaderDialog(this);
        guestProgramLauncherComponent.setTerminationCallback((status) -> Executors.newSingleThreadExecutor().execute(() -> {
            if (status > 0) {
                AppUtils.showToast(this, R.string.unable_to_install_wine);
                FileUtils.delete(new File(installedWineDir, "/preinstall"));
                AppUtils.restartApplication(this);
                return;
            }

            preloaderDialog.showOnUiThread(R.string.finishing_installation);
            FileUtils.writeString(new File(rootDir, ImageFs.WINEPREFIX+"/.update-timestamp"), "disable\n");

            File userDir = new File(rootDir, ImageFs.WINEPREFIX+"/drive_c/users/xuser");
            File[] userFiles = userDir.listFiles();
            if (userFiles != null) {
                for (File userFile : userFiles) {
                    if (FileUtils.isSymlink(userFile)) {
                        String path = userFile.getPath();
                        userFile.delete();
                        (new File(path)).mkdirs();
                    }
                }
            }

            String suffix = wineInfo.fullVersion()+"-"+wineInfo.getArch();
            File containerPatternFile = new File(installedWineDir, "/preinstall/container-pattern-"+suffix+".tzst");
            TarCompressorUtils.compress(TarCompressorUtils.Type.ZSTD, new File(rootDir, ImageFs.WINEPREFIX), containerPatternFile, MainActivity.CONTAINER_PATTERN_COMPRESSION_LEVEL);

            if (!containerPatternFile.renameTo(new File(installedWineDir, containerPatternFile.getName())) ||
                !(new File(wineInfo.path)).renameTo(new File(installedWineDir, wineInfo.identifier()))) {
                containerPatternFile.delete();
            }

            FileUtils.delete(new File(installedWineDir, "/preinstall"));

            preloaderDialog.closeOnUiThread();
            AppUtils.restartApplication(this, R.id.main_menu_settings);
        }));
    }

    public String activeDxvkVersion() {
        return dxwrapperConfig == null ? "" : resolveDxvkVersion();
    }

    private String resolveDxvkVersion() {
        String configured = dxwrapperConfig != null ? dxwrapperConfig.get("version") : "";
        java.util.List<String> available = DXVKConfigDialog.getBundledVersions(this);
        if (configured != null && !configured.isEmpty() && available.contains(configured)) {
            return WowDxvk.forSession(configured, getIntent().getBooleanExtra(WowDxvk.USE_DEFAULT_ONCE, false));
        }
        // The default comes first when bundled, otherwise the newest bundled build.
        String fallback = available.isEmpty() ? DefaultVersion.DXVK : available.get(0);
        if (configured != null && !configured.isEmpty()) {
            Log.w("XServerDisplayActivity", "Configured DXVK '" + configured + "' is not bundled; using '" + fallback + "'");
        }
        return fallback;
    }

    /**
     * Clean rebuild of the default DXVK's aarch64 (system32) DLLs, whose bundled
     * copies log SWAPTRACE lines on every frame. Made by
     * scripts/build-arm-graphics-dlls-docker.sh --package-dxvk.
     */
    private static String getDxvkAarch64Overlay(String ver) {
        return "2.3.1-arm64ec-gplasync".equals(ver) ? DefaultVersion.DXVK_ARM64_OVERLAY : null;
    }

    private String getDXWrapperCacheId() {
        if (dxwrapper == null || dxwrapper.isEmpty()) return "wined3d";
        if (dxwrapper.startsWith("dxvk")) {
            String ver = resolveDxvkVersion();
            // A new cache id makes existing containers extract the overlay.
            if (getDxvkAarch64Overlay(ver) != null) ver += "+aarch64-evict3";
            if (dxwrapper.equals("dxvk+vkd3d")) {
                // Vanilla default: dxvk enabled, vkd3d not installed (vkd3dVersion=None).
                return "dxvk-" + ver + ";vkd3d-None";
            }
            return "dxvk-" + ver;
        }
        if (dxwrapper.equals("vkd3d")) return "vkd3d-" + DefaultVersion.VKD3D;
        return dxwrapper;
    }

    private void extractDXWrapperFiles() {
        final String[] dlls = {"d3d10.dll", "d3d10_1.dll", "d3d10core.dll", "d3d11.dll", "d3d12.dll", "d3d12core.dll", "d3d8.dll", "d3d9.dll", "dxgi.dll", "ddraw.dll"};
        if (firstTimeBoot && dxwrapper != null && !dxwrapper.equals("vkd3d")) cloneOriginalDllFiles(dlls);

        File rootDir = imageFs.getRootDir();
        File windowsDir = new File(rootDir, ImageFs.WINEPREFIX + "/drive_c/windows");

        String mode = dxwrapper != null ? dxwrapper : "wined3d";
        boolean useDxvk = mode.equals("dxvk") || mode.equals("dxvk+vkd3d");
        boolean useVkd3d = mode.equals("vkd3d");

        if (mode.equals("wined3d")) {
            restoreOriginalDllFiles(dlls);
            return;
        }

        if (useDxvk) {
            String ver = resolveDxvkVersion();
            // Keep Wine's original d3d12 path unless VKD3D is enabled.
            restoreOriginalDllFiles("d3d12.dll", "d3d12core.dll", "ddraw.dll");
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "dxwrapper/dxvk-" + ver + ".tzst", windowsDir, onExtractFileListener);
            String overlay = getDxvkAarch64Overlay(ver);
            if (overlay != null) TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, overlay, windowsDir, onExtractFileListener);
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "dxwrapper/d8vk-" + DefaultVersion.D8VK + ".tzst", windowsDir, onExtractFileListener);
        }

        if (useVkd3d) {
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "dxwrapper/vkd3d-" + DefaultVersion.VKD3D + ".tzst", windowsDir, onExtractFileListener);
        }
    }

    private void extractWinComponentFiles() {
        File rootDir = imageFs.getRootDir();
        File windowsDir = new File(rootDir, ImageFs.WINEPREFIX+"/drive_c/windows");
        File systemRegFile = new File(rootDir, ImageFs.WINEPREFIX+"/system.reg");

        try {
            JSONObject wincomponentsJSONObject = new JSONObject(FileUtils.readString(this, "wincomponents/wincomponents.json"));
            ArrayList<String> dlls = new ArrayList<>();
            String wincomponents = shortcut != null ? shortcut.getExtra("wincomponents", container.getWinComponents()) : container.getWinComponents();

            if (firstTimeBoot) {
                for (String[] wincomponent : new KeyValueSet(wincomponents)) {
                    JSONArray dlnames = wincomponentsJSONObject.getJSONArray(wincomponent[0]);
                    for (int i = 0; i < dlnames.length(); i++) {
                        String dlname = dlnames.getString(i);
                        dlls.add(!dlname.endsWith(".exe") ? dlname+".dll" : dlname);
                    }
                }

                cloneOriginalDllFiles(dlls.toArray(new String[0]));
                dlls.clear();
            }

            Iterator<String[]> oldWinComponentsIter = new KeyValueSet(container.getExtra("wincomponents", Container.FALLBACK_WINCOMPONENTS)).iterator();

            for (String[] wincomponent : new KeyValueSet(wincomponents)) {
                if (wincomponent[1].equals(oldWinComponentsIter.next()[1])) continue;
                String identifier = wincomponent[0];
                boolean useNative = wincomponent[1].equals("1");

                if (useNative) {
                    TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "wincomponents/"+identifier+".tzst", windowsDir, onExtractFileListener);
                }
                else {
                    JSONArray dlnames = wincomponentsJSONObject.getJSONArray(identifier);
                    for (int i = 0; i < dlnames.length(); i++) {
                        String dlname = dlnames.getString(i);
                        dlls.add(!dlname.endsWith(".exe") ? dlname+".dll" : dlname);
                    }
                }

                WineUtils.setWinComponentRegistryKeys(systemRegFile, identifier, useNative);
            }

            if (!dlls.isEmpty()) restoreOriginalDllFiles(dlls.toArray(new String[0]));
            WineUtils.overrideWinComponentDlls(this, container, wincomponents);
        }
        catch (JSONException e) {}
    }

    private void restoreOriginalDllFiles(final String... dlls) {
        File rootDir = imageFs.getRootDir();
        File cacheDir = new File(rootDir, ImageFs.CACHE_PATH+"/original_dlls");
        if (cacheDir.isDirectory()) {
            File windowsDir = new File(rootDir, ImageFs.WINEPREFIX+"/drive_c/windows");
            String[] dirnames = cacheDir.list();
            int filesCopied = 0;

            for (String dll : dlls) {
                boolean success = false;
                for (String dirname : dirnames) {
                    File srcFile = new File(cacheDir, dirname+"/"+dll);
                    File dstFile = new File(windowsDir, dirname+"/"+dll);
                    if (FileUtils.copy(srcFile, dstFile)) success = true;
                }
                if (success) filesCopied++;
            }

            if (filesCopied == dlls.length) return;
        }

        containerManager.extractContainerPatternFile(container.getWineVersion(), container.getRootDir(), (file, size) -> {
            String path = file.getPath();
            if (path.contains("system32/") || path.contains("syswow64/")) {
                for (String dll : dlls) {
                    if (path.endsWith("system32/"+dll) || path.endsWith("syswow64/"+dll)) return file;
                }
            }
            return null;
        });

        cloneOriginalDllFiles(dlls);
    }

    private void cloneOriginalDllFiles(final String... dlls) {
        File rootDir = imageFs.getRootDir();
        File cacheDir = new File(rootDir, ImageFs.CACHE_PATH+"/original_dlls");
        if (!cacheDir.isDirectory()) cacheDir.mkdirs();
        File windowsDir = new File(rootDir, ImageFs.WINEPREFIX+"/drive_c/windows");
        String[] dirnames = {"system32", "syswow64"};

        for (String dll : dlls) {
            for (String dirname : dirnames) {
                File dllFile = new File(windowsDir, dirname+"/"+dll);
                if (dllFile.isFile()) FileUtils.copy(dllFile, new File(cacheDir, dirname+"/"+dll));
            }
        }
    }

    private boolean isGenerateWineprefix() {
        return getIntent().getBooleanExtra("generate_wineprefix", false);
    }

    private String getWineStartCommand() {
        File tempDir = new File(container.getRootDir(), ".wine/drive_c/windows/temp");
        FileUtils.clear(tempDir);

        // Installed for every session: flavors also run batch files in a live session.
        String batchLauncher = SessionLaunchExtras.installHiddenBatchLauncher(this, imageFs.getRootDir());

        String args = "";
        if (shortcut != null) {
            String execArgs = shortcut.getExtra("execArgs");
            execArgs = !execArgs.isEmpty() ? " "+execArgs : "";

            if (shortcut.path.endsWith(".lnk")) {
                args += "\""+shortcut.path+"\""+execArgs;
            }
            else {
                String exeDir = FileUtils.getDirname(shortcut.path);
                String filename = FileUtils.getName(shortcut.path);
                int dotIndex, spaceIndex;
                if ((dotIndex = filename.lastIndexOf(".")) != -1 && (spaceIndex = filename.indexOf(" ", dotIndex)) != -1) {
                    execArgs = filename.substring(spaceIndex+1)+execArgs;
                    filename = filename.substring(0, spaceIndex);
                }
                String lowerName = filename.toLowerCase(Locale.ROOT);
                if (batchLauncher != null && (lowerName.endsWith(".bat") || lowerName.endsWith(".cmd"))) {
                    try {
                        String startup = WineFontPaths.startupBatch(new File(container.getRootDir(), ".wine"), filename, execArgs);
                        if (!startup.equals(filename)) {
                            filename = startup;
                            execArgs = "";
                        }
                    }
                    catch (java.io.IOException e) {
                        Log.e(TAG_GUEST_DEBUG, "Could not prepare Wine font startup", e);
                    }
                    args += "/dir "+exeDir.replace(" ", "\\ ")+" \""+batchLauncher+"\" \""+filename+"\""+execArgs;
                }
                else args += "/dir "+exeDir.replace(" ", "\\ ")+" \""+filename+"\""+execArgs;
            }
        }
        else args += "\"wfm.exe\"";

        return "winhandler.exe "+args;
    }

    public static XServerDisplayActivity getActiveInstance() {
        return activeInstance.get();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        MemoryTrimListener listener = memoryTrimListener;
        if (listener != null) listener.onMemoryTrim(level, this);
    }

    /**
     * Release host-side renderer caches (effect-composer render targets and GL
     * textures of unmapped windows). Safe to call at any time; textures are
     * re-created lazily on the next draw.
     */
    public void trimMemoryCaches() {
        XServerView view = xServerView;
        if (view != null && view.getRenderer() != null) view.getRenderer().trimMemory();
    }

    public boolean isSessionActive() {
        return !shutdownCompleted && environment != null;
    }

    /** The app was swiped away from Recents while SessionKeepAliveService kept the process. */
    public void endSessionForRemovedTask() {
        externalShutdownRequested = true;
        shutdownRuntimeOnce();
    }

    /** Stops the runtime and restarts the app on its launcher, like the side menu's Exit. */
    public void exitSession() {
        exit();
    }

    public void requestSessionShutdown() {
        runOnUiThread(() -> {
            externalShutdownRequested = true;
            shutdownRuntimeOnce();
            finish();
        });
    }

    public XServer getXServer() {
        return xServer;
    }

    public WinHandler getWinHandler() {
        return winHandler;
    }

    public XServerView getXServerView() {
        return xServerView;
    }

    public Container getContainer() {
        return container;
    }

    private void changeWineAudioDriver() {
        if (!audioDriver.equals(container.getExtra("audioDriver"))) {
            File rootDir = imageFs.getRootDir();
            File userRegFile = new File(rootDir, ImageFs.WINEPREFIX+"/user.reg");
            try (WineRegistryEditor registryEditor = new WineRegistryEditor(userRegFile)) {
                if (audioDriver.equals("alsa")) {
                    registryEditor.setStringValue("Software\\Wine\\Drivers", "Audio", "alsa");
                }
                else if (audioDriver.equals("pulseaudio")) {
                    registryEditor.setStringValue("Software\\Wine\\Drivers", "Audio", "pulse");
                }
            }
            container.putExtra("audioDriver", audioDriver);
            container.saveData();
        }
    }

    private void applyGeneralPatches(Container container) {
        File rootDir = imageFs.getRootDir();
        FileUtils.delete(new File(rootDir, "/opt/apps"));
        // Align with Ludashi/bionic: apply common prefix patches (e.g. winhandler/wfm) into the
        // active container via the /home/xuser symlink in imagefs.
        TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "container_pattern_common.tzst", rootDir, onExtractFileListener);
        // Vanilla: install native input helper (libfakeinput.so) into imagefs so it can be LD_PRELOAD'ed.
        ensureFakeInputInstalled(rootDir);
        ensureWinHandlerLiteInstalled(rootDir);
        ensureUrlOpenerInstalled(rootDir);
        TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "pulseaudio.tzst", new File(getFilesDir(), "pulseaudio"));
        WineUtils.applySystemTweaks(this, wineInfo);
        container.putExtra("graphicsDriver", null);
        container.putExtra("desktopTheme", null);
    }

    private void ensureFakeInputInstalled(File rootDir) {
        if (rootDir == null) return;

        try {
            String nativeLibDir = getApplicationInfo() != null ? getApplicationInfo().nativeLibraryDir : null;
            if (nativeLibDir == null || nativeLibDir.isEmpty()) return;

            File src = new File(nativeLibDir, "libfakeinput.so");
            if (!src.isFile()) return;

            File dstDir = new File(rootDir, "usr/lib");
            if (!dstDir.isDirectory()) dstDir.mkdirs();

            File dst = new File(dstDir, "libfakeinput.so");
            if (!dst.isFile() || dst.length() != src.length()) {
                FileUtils.copy(src, dst);
                FileUtils.chmod(dst, 0771);
            }

            // Vanilla sets FAKE_EVDEV_DIR to $ROOT/dev/input; ensure it exists.
            File devInput = new File(rootDir, "dev/input");
            if (!devInput.isDirectory()) devInput.mkdirs();
        }
        catch (Exception ignored) {}
    }

    private void ensureWinHandlerLiteInstalled(File rootDir) {
        if (rootDir == null) return;
        try {
            File dst = new File(rootDir, ImageFs.WINEPREFIX + "/drive_c/windows/winhandler-lite.exe");
            FileUtils.copy(this, WINHANDLER_LITE_ASSET, dst);
            FileUtils.chmod(dst, 0771);
        }
        catch (Exception e) {
            Log.w("ImeBridge", "Failed to install winhandler-lite", e);
        }
    }

    /**
     * Sends http/https links that the container opens to {@link #openGuestUrl}.
     * Wine's own browser cannot render current sign-in pages (Battle.net China
     * opens the NetEase account page in the default browser); the login callback
     * to 127.0.0.1 still reaches Battle.net, as Wine shares the phone's network.
     */
    private void ensureUrlOpenerInstalled(File rootDir) {
        if (rootDir == null) return;
        try {
            File dst = new File(rootDir, ImageFs.WINEPREFIX + "/drive_c/windows/openurl.exe");
            FileUtils.copy(this, OPEN_URL_ASSET, dst);
            FileUtils.chmod(dst, 0771);
            // HKCU classes override HKLM ones, so the handler goes into both hives.
            registerUrlOpener(new File(rootDir, ImageFs.WINEPREFIX + "/system.reg"));
            registerUrlOpener(new File(rootDir, ImageFs.WINEPREFIX + "/user.reg"));
        }
        catch (Exception e) {
            Log.w("OpenUrl", "Failed to install openurl", e);
        }
    }

    private static void registerUrlOpener(File regFile) {
        if (!regFile.isFile()) return;
        try (WineRegistryEditor editor = new WineRegistryEditor(regFile)) {
            for (String scheme : new String[] {"http", "https"}) {
                String key = "Software\\Classes\\" + scheme;
                String command = key + "\\shell\\open\\command";
                if (!OPEN_URL_COMMAND.equals(editor.getStringValue(command, null))) {
                    editor.setStringValue(key, "URL Protocol", "");
                    editor.setStringValue(command, null, OPEN_URL_COMMAND);
                }
                // A DDE verb would send the link to iexplore instead of running the command.
                editor.removeKey(key + "\\shell\\open\\ddeexec", true);
            }
        }
    }

    /**
     * A link that the container opened through openurl.exe; called on WinHandler's thread.
     * It opens in {@link GuestBrowserDialog}, or the phone's browser without a WebView.
     */
    public void openGuestUrl(String url) {
        runOnUiThread(() -> {
            long now = SystemClock.elapsedRealtime();
            if (url.equals(lastGuestUrl) && now - lastGuestUrlAt < 3000) return;
            lastGuestUrl = url;
            lastGuestUrlAt = now;
            if (isFinishing() || isDestroyed()) return;
            // In-app panel first: the phone's browser would send the session to the background.
            if (guestBrowser == null) {
                guestBrowser = GuestBrowserDialog.create(this);
                if (guestBrowser != null) guestBrowser.setOnClosed(this::refocusAfterGuestBrowser);
            }
            if (guestBrowser != null) {
                guestBrowser.load(url);
                return;
            }
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            try {
                startActivity(intent);
                AppUtils.showToast(this, R.string.guest_url_opened);
            }
            catch (ActivityNotFoundException e) {
                AppUtils.showToast(this, R.string.guest_url_no_browser);
            }
        });
    }

    /**
     * After sign-in, Battle.net waits for its window to be activated again, as
     * on a PC when you switch back from the browser. Until then Battle.net
     * China keeps its sign-in overlay over the page. Other links leave the
     * window order alone, so a link opened from the game doesn't raise
     * Battle.net over it.
     */
    private void refocusAfterGuestBrowser(boolean afterCallback) {
        xServerView.requestFocus();
        if (afterCallback && winHandler != null) winHandler.bringToFront("Battle.net.exe");
    }

    private void applyRootfsUtilsPatches() {
        File rootDir = imageFs.getRootDir();

        String[][] patches = new String[][] {
                {"rootfs-utils/aarch64/usr/bin/env", "/usr/bin/env"},
                {"rootfs-utils/aarch64/usr/bin/cat", "/usr/bin/cat"},
                {"rootfs-utils/aarch64/bin/cat", "/bin/cat"},
                {"rootfs-utils/aarch64/usr/bin/lscpu", "/usr/bin/lscpu"},
                // Bionic-compatible ALSA PCM plugin for the Android ALSA server.
                {"rootfs-utils/aarch64/usr/lib/alsa-lib/libasound_module_pcm_android_aserver.so", "/usr/lib/alsa-lib/libasound_module_pcm_android_aserver.so"}
        };

        for (String[] patch : patches) {
            String assetPath = patch[0];
            File dstFile = new File(rootDir, patch[1]);

            // Remove broken symlinks (busybox 32-bit) before copying the static replacement.
            FileUtils.delete(dstFile);
            FileUtils.copy(this, assetPath, dstFile);
            FileUtils.chmod(dstFile, 0771);

            Log.i(TAG_GUEST_DEBUG, "Patched rootfs utility: " + dstFile.getAbsolutePath());
        }
    }

    private void assignTaskAffinity(Window window) {
        if (taskAffinityMask == 0) return;
        int processId = window.getProcessId();
        String className = window.getClassName();
        int processAffinity = window.isWoW64() ? taskAffinityMaskWoW64 : taskAffinityMask;

        if (processId > 0) {
            winHandler.setProcessAffinity(processId, processAffinity);
        }
        else if (!className.isEmpty()) {
            winHandler.setProcessAffinity(window.getClassName(), processAffinity);
        }
    }
}
