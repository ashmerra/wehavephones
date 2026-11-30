package com.wehavephones.core;

import android.app.Activity;
import android.app.Dialog;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;

import com.wehavephones.R;

public class PreloaderDialog {
    private final Activity activity;
    private Dialog dialog;

    public PreloaderDialog(Activity activity) {
        this.activity = activity;
    }

    private final java.util.ArrayDeque<String> lines = new java.util.ArrayDeque<>();
    private final Callback<String> guestLine = line -> {
        if (!line.trim().isEmpty()) record(line);
    };
    private volatile String stage = "X-Server initialisieren";
    private long started;
    private final StringBuilder probe = new StringBuilder();
    private final java.util.ArrayDeque<String> requests = new java.util.ArrayDeque<>();
    private String attachFailure;
    private String failureContext;
    private int repeated;

    public void stage(String value) {
        stage = value;
        record("[Start] " + value);
    }

    public synchronized void record(String value) {
        String line = value.substring(0, Math.min(320, value.length()));
        if (line.startsWith("[X11-Test]")) {
            if (probe.length() < 3000) probe.append(line).append('\n');
            return;
        }
        if (line.startsWith("[X11]")) {
            if (requests.size() >= 40) requests.removeFirst();
            requests.addLast(line);
        }
        if (line.equals(lines.peekLast())) {
            repeated++;
            return;
        }
        if (repeated > 0) lines.addLast("(+" + repeated + " Wiederholungen)");
        repeated = 0;
        while (lines.size() >= 100) lines.removeFirst();
        lines.addLast(line);
        if (attachFailure == null && line.contains("process_attach") && line.contains("winex11.drv") && line.contains("failed")) {
            attachFailure = line;
            failureContext = history();
        }
    }

    private String history() {
        return probe.toString() + "X11-Anfragen (zuletzt)\n" + android.text.TextUtils.join("\n", requests)
                + "\nProzessverlauf\n" + android.text.TextUtils.join("\n", lines)
                + (repeated > 0 ? " (+" + repeated + ")" : "");
    }

    private synchronized String report(long seconds) {
        return "Start: " + seconds + " s · " + stage + "\nPage size: "
                + android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE) + "\n"
                + (failureContext != null ? failureContext : history());
    }

    public void showStartup() {
        show(R.string.starting_up);
        started = android.os.SystemClock.elapsedRealtime();
        TextView label = dialog.findViewById(R.id.TextView);
        label.setTextSize(14);
        label.setMaxWidth((int)(activity.getResources().getDisplayMetrics().widthPixels * 0.70));
        label.setOnClickListener(v -> {
            android.content.ClipboardManager clipboard = activity.getSystemService(android.content.ClipboardManager.class);
            long seconds = (android.os.SystemClock.elapsedRealtime() - started) / 1000;
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Startprotokoll", report(seconds)));
            android.widget.Toast.makeText(activity, "Startprotokoll kopiert", android.widget.Toast.LENGTH_SHORT).show();
        });
        ProcessHelper.addDebugCallback(guestLine);
        Runnable refresh = new Runnable() {
            long lastSaved = -1;
            public void run() {
                if (!isShowing() || activity.isDestroyed()) return;
                String output;
                synchronized (PreloaderDialog.this) {
                    String[] copy = lines.toArray(new String[0]);
                    output = copy.length == 0 ? "Noch keine Prozessausgabe" :
                        android.text.TextUtils.join("\n", java.util.Arrays.copyOfRange(copy, Math.max(0, copy.length - 4), copy.length));
                    if (attachFailure != null) output = "Wine konnte den X11-Treiber nicht starten.\n" + attachFailure;
                }
                long seconds = (android.os.SystemClock.elapsedRealtime() - started) / 1000;
                label.setText("Start · " + seconds + " s\n" + stage + "\n\n" + output + "\n\nZum Kopieren auf den Text tippen");
                if (seconds / 5 != lastSaved) {
                    lastSaved = seconds / 5;
                    activity.getSharedPreferences("startup_diagnostics", 0).edit().putString("report", report(seconds)).apply();
                }
                label.postDelayed(this, 1000);
            }
        };
        refresh.run();
    }

    private void create() {
        if (dialog != null) return;
        dialog = new Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setContentView(R.layout.preloader_dialog);

        Window window = dialog.getWindow();
        if (window != null) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
            window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        }
    }

    public synchronized void show(int textResId) {
        if (isShowing()) return;
        close();
        if (dialog == null) create();
        ((TextView)dialog.findViewById(R.id.TextView)).setText(textResId);
        dialog.show();
    }

    public void showOnUiThread(final int textResId) {
        activity.runOnUiThread(() -> show(textResId));
    }

    public synchronized void close() {
        ProcessHelper.removeDebugCallback(guestLine);
        try {
            if (dialog != null) {
                dialog.dismiss();
            }
        }
        catch (Exception e) {}
    }

    public void closeOnUiThread() {
        activity.runOnUiThread(this::close);
    }

    public boolean isShowing() {
        return dialog != null && dialog.isShowing();
    }
}
