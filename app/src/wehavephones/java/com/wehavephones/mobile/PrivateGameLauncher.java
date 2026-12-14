package com.wehavephones.mobile;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import com.wehavephones.R;
import com.wehavephones.XServerDisplayActivity;
import com.wehavephones.container.Container;
import com.wehavephones.core.FileUtils;
import com.wehavephones.winhandler.WinHandler;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Play for the private server: no Battle.net. Applies the runtime profile, points the
 * 4.3.4 client at the server ({@link PrivateClient#prepare}), starts {@code Wow.exe} or
 * {@code Wow-64.exe} directly in the Wine session and, when the player chose to
 * remember the password, types it into the login screen ({@link GameAutoLogin}).
 *
 * <p>Stages are reported through {@link OneButtonLauncher.Listener} (the same one the
 * launch overlay already understands): STARTING, LAUNCHING, RUNNING or FAILED.
 */
public final class PrivateGameLauncher {
    public static final String TAG = "WeHavePhonesPrivate";
    private static final long SESSION_TIMEOUT_MS = 90_000L;
    private static final long GAME_TIMEOUT_MS = 180_000L;
    /** Pars-WoW.exe may not be recognised by ProcessScanner: after this the session is shown anyway. */
    private static final long PARS_DETECT_MS = 20_000L;

    private static final AtomicInteger GENERATION = new AtomicInteger();
    private static volatile PrivateGameLauncher active;

    private final Context appContext;
    private final OneButtonLauncher.Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final int generation = GENERATION.incrementAndGet();
    private volatile boolean running = true;
    private Container container;

    private PrivateGameLauncher(Context context, OneButtonLauncher.Listener listener) {
        this.appContext = context.getApplicationContext();
        this.listener = listener;
    }

    public static boolean isRunning() {
        PrivateGameLauncher launcher = active;
        return launcher != null && launcher.running;
    }

    public static void cancelActive() {
        GENERATION.incrementAndGet();
        PrivateGameLauncher launcher = active;
        if (launcher != null) launcher.running = false;
    }

    public static PrivateGameLauncher start(Context context, OneButtonLauncher.Listener listener) {
        PrivateGameLauncher existing = active;
        if (existing != null && existing.running) return existing;
        PrivateGameLauncher launcher = new PrivateGameLauncher(context, listener);
        active = launcher;
        Thread thread = new Thread(launcher::run, "wehavephones-private-launch");
        thread.setDaemon(true);
        thread.start();
        return launcher;
    }

    private void run() {
        try {
            runFlow();
        }
        catch (Throwable throwable) {
            Log.e(TAG, "launch failed", throwable);
            fail(appContext.getString(R.string.wehavephones_launch_error, String.valueOf(throwable)));
        }
        finally {
            running = false;
            if (active == this) active = null;
        }
    }

    private void runFlow() throws Exception {
        stage(OneButtonLauncher.Stage.STARTING, appContext.getString(R.string.wehavephones_pg_starting));
        final ServerConfig config = ServerConfig.get(appContext);
        final SiteAuth.Session account = SiteAuth.saved(appContext);
        if (account == null) {
            fail(appContext.getString(R.string.wehavephones_pg_need_login));
            return;
        }
        // Fixed in the app (PrivateClient.REALMLIST): neither the API nor a file can change it.
        final String realmlist = PrivateClient.REALMLIST;
        ClientLocator.restore(appContext);

        XServerDisplayActivity session = liveSession();
        boolean warm = session != null;
        if (!warm) {
            WeHavePhonesRuntimeApplier.Result applied = WeHavePhonesRuntimeApplier.apply(appContext, WeHavePhonesRuntimeApplier.Stage.SINGLE);
            if (!applied.success) {
                fail(appContext.getString(R.string.wehavephones_stage_apply_failed) + ": " + String.join("; ", applied.errors));
                return;
            }
            container = applied.container;
        }
        else {
            container = WeHavePhonesContainers.resolve(appContext);
        }
        if (container == null) {
            fail(appContext.getString(R.string.wehavephones_stage_setup_required));
            return;
        }

        File root = PrivateClient.hostRoot(container, config);
        if (!PrivateClient.isInstalled(root)) {
            // The game folder moved or was never found: look for Pars-WoW.exe on every drive.
            ClientLocator.Found found = ClientLocator.search(appContext, container);
            if (found != null) root = found.hostDir;
        }
        if (!PrivateClient.isInstalled(root)) {
            fail(appContext.getString(R.string.wehavephones_pg_no_client, config.clientFolder));
            return;
        }
        if (ProcessScanner.findWowProcess() != null) {
            bringSessionToFront();
            stage(OneButtonLauncher.Stage.RUNNING, appContext.getString(R.string.wehavephones_launch_already_running));
            return;
        }

        String executable = PrivateClient.pickExecutable(root, WeHavePhonesConfig.getClientArch(appContext));
        try {
            PrivateClient.prepare(root, PrivateClient.detectLocale(root), realmlist, account.account,
                    config.gxApi, WeHavePhonesConfig.getGameScreenSize(appContext));
        }
        catch (java.io.IOException failure) {
            fail(appContext.getString(R.string.wehavephones_pg_prepare_failed, String.valueOf(failure.getMessage())));
            return;
        }
        String bat = PrivateClient.startBat(PrivateClient.guestRoot(config), executable);
        if (!FileUtils.write(WeHavePhonesPaths.startBat(container), bat.getBytes(StandardCharsets.UTF_8))) {
            fail(appContext.getString(R.string.wehavephones_launch_write_failed, WeHavePhonesLaunchPlan.START_BAT_NAME));
            return;
        }

        stage(OneButtonLauncher.Stage.LAUNCHING, appContext.getString(R.string.wehavephones_pg_launching, executable));
        if (!warm) {
            File shortcut = WeHavePhonesShortcuts.ensureShortcut(container,
                    WeHavePhonesLaunchPlan.START_SHORTCUT_NAME, WeHavePhonesLaunchPlan.START_BAT_GUEST);
            if (shortcut == null || !launchOnMain(shortcut)) {
                fail(appContext.getString(R.string.wehavephones_stage_launch_failed));
                return;
            }
        }
        WinHandler winHandler = waitForWinHandler(SESSION_TIMEOUT_MS);
        if (winHandler == null) {
            fail(appContext.getString(R.string.wehavephones_launch_session_timeout, (int)(SESSION_TIMEOUT_MS / 1000)));
            return;
        }
        if (warm) {
            // A session that is already up (for example Battle.net-free Setup) needs the batch run inside it.
            String command = WeHavePhonesLaunchPlan.winHandlerCommand(WeHavePhonesLaunchPlan.START_BAT_GUEST);
            if (!WeHavePhonesLaunchPlan.fitsWinHandler(command)) {
                fail(appContext.getString(R.string.wehavephones_stage_launch_failed));
                return;
            }
            winHandler.exec(command);
        }

        final boolean pars = PrivateClient.EXE_PARS.equalsIgnoreCase(executable);
        long deadline = SystemClock.elapsedRealtime() + (pars ? PARS_DETECT_MS : GAME_TIMEOUT_MS);
        while (running && ProcessScanner.findWowProcess() == null) {
            if (SystemClock.elapsedRealtime() > deadline) {
                if (pars) break; // the game runs inside the session even when the scanner does not see it
                bringSessionToFront();
                fail(appContext.getString(R.string.wehavephones_pg_timeout));
                return;
            }
            sleep(500);
        }
        if (!running) return;
        bringSessionToFront();
        stage(OneButtonLauncher.Stage.RUNNING, appContext.getString(R.string.wehavephones_pg_running));

        String password = SiteAuth.savedPassword(appContext);
        if (password != null) {
            GameAutoLogin.start(password, config.autoLoginDelaySeconds, (typed, detail) -> {
                if (!typed && detail != null) Log.i(TAG, "auto-login skipped: " + detail);
            });
        }
    }

    // ---- helpers -------------------------------------------------------------------------

    private static XServerDisplayActivity liveSession() {
        XServerDisplayActivity session = XServerDisplayActivity.getActiveInstance();
        return session != null && session.isSessionActive() ? session : null;
    }

    private WinHandler waitForWinHandler(long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (running && SystemClock.elapsedRealtime() < deadline) {
            XServerDisplayActivity session = liveSession();
            WinHandler winHandler = session != null ? session.getWinHandler() : null;
            if (winHandler != null && winHandler.isReady()) return winHandler;
            sleep(500);
        }
        return null;
    }

    private void bringSessionToFront() {
        final XServerDisplayActivity session = liveSession();
        if (session == null || container == null) return;
        main.post(() -> {
            try {
                appContext.startActivity(WeHavePhonesSessionLauncher.buildIntent(appContext, container, null));
            }
            catch (Exception e) {
                Log.w(TAG, "could not bring the session to front", e);
            }
        });
    }

    private boolean launchOnMain(final File shortcut) {
        final boolean[] launched = {false};
        final CountDownLatch latch = new CountDownLatch(1);
        main.post(() -> {
            try {
                launched[0] = WeHavePhonesSessionLauncher.launch(appContext, container, shortcut);
            }
            finally {
                latch.countDown();
            }
        });
        try {
            latch.await(10, TimeUnit.SECONDS);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return launched[0];
    }

    private void stage(final OneButtonLauncher.Stage stage, final String message) {
        Log.i(TAG, "stage " + stage + ": " + message);
        if (listener != null) main.post(() -> { if (generation == GENERATION.get()) listener.onStage(stage, message, false); });
    }

    private void fail(final String message) {
        Log.w(TAG, "FAILED: " + message);
        if (listener != null) main.post(() -> { if (generation == GENERATION.get()) listener.onStage(OneButtonLauncher.Stage.FAILED, message, true); });
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
