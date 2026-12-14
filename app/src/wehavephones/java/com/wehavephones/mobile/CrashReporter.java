package com.wehavephones.mobile;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Process;

import com.wehavephones.BuildConfig;

import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Catches the app's uncaught Java exceptions, builds a readable report (stack trace, phone,
 * Android and app version) and opens {@link CrashReportActivity} with it. Native crashes
 * (a signal inside Wine/FEX) are not Java exceptions and are not covered.
 */
final class CrashReporter {
    private static final int MAX_CHARS = 30_000;
    private static boolean installed;

    private CrashReporter() {}

    static synchronized void install(Context context) {
        if (installed) return;
        installed = true;
        final Context app = context.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                StringWriter text = new StringWriter();
                PrintWriter writer = new PrintWriter(text);
                writer.println("App " + BuildConfig.VERSION_NAME + " (" + BuildConfig.APPLICATION_ID + ")");
                writer.println("Phone " + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE
                        + " (API " + Build.VERSION.SDK_INT + "), ABI " + Build.SUPPORTED_ABIS[0]);
                writer.println("Thread " + thread.getName());
                writer.println();
                throwable.printStackTrace(writer);
                writer.flush();
                String report = text.toString();
                if (report.length() > MAX_CHARS) report = report.substring(0, MAX_CHARS);
                Intent intent = new Intent(app, CrashReportActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        .putExtra(CrashReportActivity.EXTRA_REPORT, report);
                app.startActivity(intent);
                Thread.sleep(600);
            }
            catch (Throwable ignored) {
                if (previous != null) previous.uncaughtException(thread, throwable);
            }
            Process.killProcess(Process.myPid());
            System.exit(10);
        });
    }
}
