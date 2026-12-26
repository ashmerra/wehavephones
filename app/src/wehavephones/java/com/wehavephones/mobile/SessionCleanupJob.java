package com.wehavephones.mobile;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * Kills Wine processes that outlive their session. Android can kill the app
 * for memory, or the player can swipe it away, before anything in the app runs
 * again. A WoW left that way held over 1 GB on the S23 for an hour. A scheduled
 * job outlives the app process, so Android starts the app again to clean up.
 */
public final class SessionCleanupJob extends JobService {
    private static final String TAG = "WeHavePhones";
    private static final int JOB_ID = 0x5743;
    /** Wine services become zombie leaders a few seconds after a session ends. */
    private static final long AFTER_SESSION_MS = 10_000L;
    /** How often a running session renews the job, so one is pending if the app is killed. */
    private static final long DURING_SESSION_MS = 5 * 60_000L;

    public static void onSessionStarted(Context context) {
        schedule(context, DURING_SESSION_MS);
    }

    public static void onSessionEnded(Context context) {
        schedule(context, AFTER_SESSION_MS);
    }

    private static void schedule(Context context, long delayMs) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return;
        try {
            scheduler.schedule(new JobInfo.Builder(JOB_ID, new ComponentName(context, SessionCleanupJob.class))
                    .setMinimumLatency(delayMs)
                    .build());
        }
        catch (RuntimeException e) {
            Log.w(TAG, "Could not schedule the session cleanup", e);
        }
    }

    private static int cleanUp() {
        int reaped = WeHavePhonesSessionLauncher.reapLeftoversWhenIdle();
        if (reaped > 0) Log.i(TAG, "Session cleanup killed " + reaped + " leftover Wine process(es)");
        return reaped;
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            int reaped = cleanUp();
            new Handler(Looper.getMainLooper()).post(() -> {
                jobFinished(params, false);
                // Scheduling the same ID replaces a running job, so only after it finished.
                if (WeHavePhonesSessionLauncher.isSessionActive()) onSessionStarted(this);
                else if (reaped > 0) onSessionEnded(this);
            });
        }, "wehavephones-cleanup").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }
}
