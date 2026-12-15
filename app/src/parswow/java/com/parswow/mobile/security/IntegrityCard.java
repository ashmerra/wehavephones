package com.parswow.mobile.security;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.parswow.R;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Card on the Setup page: shows whether the client and the realmlist are right and repairs the realmlist.
 * The Play page opens only when both are fine.
 */
public class IntegrityCard extends LinearLayout {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private final TextView clientStatus, realmStatus, hint;
    private final Button repair, goPlay;
    private final Runnable onHealthy;
    private boolean busy;

    public IntegrityCard(Context context, Runnable onHealthy) {
        super(context);
        this.onHealthy = onHealthy;
        setOrientation(VERTICAL);
        float d = getResources().getDisplayMetrics().density;
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF17212F);
        bg.setCornerRadius(10 * d);
        bg.setStroke(Math.round(d), 0xFF2C3B4F);
        setBackground(bg);
        int pad = Math.round(14 * d);
        setPadding(pad, pad, pad, pad);

        TextView title = new TextView(context);
        title.setText(R.string.parswow_integrity_card_title);
        title.setTextColor(0xFFE8EEF4);
        title.setTextSize(16);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        addView(title);

        clientStatus = line(context);
        realmStatus = line(context);
        hint = line(context);
        hint.setTextColor(0xFF9FB2C4);
        addView(clientStatus);
        addView(realmStatus);
        addView(hint);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        repair = new Button(context);
        repair.setText(R.string.parswow_integrity_repair);
        repair.setAllCaps(false);
        repair.setOnClickListener(v -> run(true));
        goPlay = new Button(context);
        goPlay.setText(R.string.parswow_integrity_go_play);
        goPlay.setAllCaps(false);
        goPlay.setVisibility(GONE);
        goPlay.setOnClickListener(v -> { if (this.onHealthy != null) this.onHealthy.run(); });
        row.addView(repair, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        row.addView(goPlay, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        addView(row);
    }

    private TextView line(Context context) {
        TextView view = new TextView(context);
        view.setTextColor(Color.WHITE);
        view.setTextSize(14);
        view.setPadding(0, Math.round(6 * getResources().getDisplayMetrics().density), 0, 0);
        return view;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        run(false);
    }

    private void run(boolean doRepair) {
        if (busy) return;
        busy = true;
        repair.setEnabled(false);
        hint.setText(R.string.parswow_integrity_checking);
        final Context app = getContext().getApplicationContext();
        WORKER.execute(() -> {
            IntegrityGuard.Result result = doRepair ? IntegrityGuard.repair(app) : IntegrityGuard.check(app);
            post(() -> {
                busy = false;
                repair.setEnabled(true);
                show(result, doRepair);
            });
        });
    }

    private void show(IntegrityGuard.Result result, boolean repaired) {
        boolean clientOk = result.clientOk();
        clientStatus.setText(getContext().getString(clientOk ? R.string.parswow_integrity_client_ok : R.string.parswow_integrity_client_bad));
        clientStatus.setTextColor(clientOk ? 0xFF7DDC8C : 0xFFFF6B6B);
        if (!clientOk) {
            realmStatus.setText(R.string.parswow_integrity_realm_unknown);
            realmStatus.setTextColor(0xFF9FB2C4);
        }
        else {
            boolean realmOk = result.ok();
            realmStatus.setText(getContext().getString(realmOk ? R.string.parswow_integrity_realm_ok : R.string.parswow_integrity_realm_bad));
            realmStatus.setTextColor(realmOk ? 0xFF7DDC8C : 0xFFFF6B6B);
        }
        goPlay.setVisibility(result.ok() ? VISIBLE : GONE);
        repair.setVisibility(result.ok() ? GONE : VISIBLE);
        hint.setText(messageFor(getContext(), result.problem));
    }

    public static String messageFor(Context context, IntegrityGuard.Problem problem) {
        switch (problem) {
            case NONE: return context.getString(R.string.parswow_integrity_all_ok);
            case CLIENT_MISSING: return context.getString(R.string.parswow_integrity_msg_missing);
            case CLIENT_FILES: return context.getString(R.string.parswow_integrity_msg_files);
            case REALMLIST: return context.getString(R.string.parswow_integrity_msg_realm);
            case LICENSE: return context.getString(R.string.license_required);
            default: return context.getString(R.string.parswow_integrity_msg_env);
        }
    }
}
