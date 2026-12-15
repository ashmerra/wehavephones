package com.parswow.mobile.security;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import com.parswow.XServerDisplayActivity;
import com.parswow.mobile.ParsWowActivity;
import com.parswow.mobile.license.LicenseActivity;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Re-checks the realmlist, the client and the app every two minutes for as long as the app process lives. When
 * something is wrong the running game is closed and the player lands on the Setup page, where the realmlist is
 * repaired and the client is checked again.
 */
public final class IntegrityMonitor {
    public static final String EXTRA_PROBLEM = "parswow_integrity_problem";
    public static final long PERIOD_MS = 2 * 60 * 1000L;

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static Handler handler;
    private static boolean started;

    private IntegrityMonitor() {}

    public static synchronized void start(Context context) {
        if (started) return;
        started = true;
        final Context app = context.getApplicationContext();
        handler = new Handler(Looper.getMainLooper());
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                WORKER.execute(() -> {
                    IntegrityGuard.Result result = IntegrityGuard.check(app);
                    if (!result.ok()) handler.post(() -> onFailure(app, result));
                });
                handler.postDelayed(this, PERIOD_MS);
            }
        }, PERIOD_MS);
    }

    /** Closes the game (if one is running) and opens the page that fixes the problem. */
    public static void onFailure(Context app, IntegrityGuard.Result result) {
        XServerDisplayActivity game = XServerDisplayActivity.getActiveInstance();
        if (game != null && game.isSessionActive()) game.requestSessionShutdown();
        Intent intent;
        if (result.problem == IntegrityGuard.Problem.LICENSE) {
            intent = new Intent(app, LicenseActivity.class);
        }
        else {
            intent = new Intent(app, ParsWowActivity.class);
            intent.putExtra(EXTRA_PROBLEM, result.problem.name());
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            app.startActivity(intent);
        }
        catch (Exception ignored) { /* app is in the background; the next resume re-checks */ }
    }
}
