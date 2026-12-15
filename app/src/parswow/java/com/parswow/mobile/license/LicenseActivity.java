package com.parswow.mobile.license;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.parswow.R;
import com.parswow.mobile.ParsWowActivity;

/**
 * Activation screen and the app's launcher entry. Until the admin's code for this device's ID has been
 * entered, nothing else in the app can be opened. Built in code (no layout file) so it has no
 * dependency on the rest of the UI.
 */
public class LicenseActivity extends AppCompatActivity {
    private static final int BG = 0xFF0E1621, CARD = 0xFF17212F, ACCENT = 0xFF62B2F2, TEXT = 0xFFE8EEF4,
            HINT = 0xFF9FB2C4, ERROR = 0xFFFF6B6B;

    private EditText codeField;
    private TextView errorView;

    /** Sends the player to the activation screen when this device is not activated yet. */
    public static boolean ensureActivated(Activity activity) {
        if (LicenseManager.isActivated(activity)) return true;
        Intent intent = new Intent(activity, LicenseActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        activity.startActivity(intent);
        activity.finish();
        return false;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (LicenseManager.isActivated(this)) {
            openApp();
            return;
        }
        getWindow().getDecorView().setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        buildUi();
    }

    private void openApp() {
        Intent intent = new Intent(this, ParsWowActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(intent);
        finish();
    }

    private void buildUi() {
        final String deviceId = LicenseManager.deviceId(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        scroll.setFitsSystemWindows(true);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = dp(24);
        column.setPadding(pad, dp(20), pad, dp(20));
        scroll.addView(column, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setLayoutParams(new LinearLayout.LayoutParams(Math.min(dp(560), getResources().getDisplayMetrics().widthPixels - 2 * pad),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(panel);

        TextView title = text(getString(R.string.license_title), 24, TEXT, true);
        panel.addView(title);
        TextView intro = text(getString(R.string.license_intro), 14, HINT, false);
        intro.setPadding(0, dp(6), 0, dp(14));
        panel.addView(intro);

        // device ID card
        LinearLayout idCard = card();
        idCard.addView(text(getString(R.string.license_device_id), 13, HINT, false));
        TextView id = text(deviceId, 26, ACCENT, true);
        id.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        id.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        id.setTextDirection(View.TEXT_DIRECTION_LTR);
        id.setGravity(Gravity.CENTER);
        id.setTextIsSelectable(true);
        id.setPadding(0, dp(8), 0, dp(8));
        idCard.addView(id);
        LinearLayout idButtons = new LinearLayout(this);
        idButtons.setOrientation(LinearLayout.HORIZONTAL);
        Button copy = button(getString(R.string.license_copy_id), false);
        copy.setOnClickListener(v -> {
            ClipboardManager clipboard = (ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) clipboard.setPrimaryClip(ClipData.newPlainText("Pars-WoW", deviceId));
            Toast.makeText(this, R.string.license_copied, Toast.LENGTH_SHORT).show();
        });
        Button share = button(getString(R.string.license_share_id), false);
        share.setOnClickListener(v -> {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, getString(R.string.license_share_text, deviceId));
            startActivity(Intent.createChooser(send, getString(R.string.license_share_id)));
        });
        idButtons.addView(copy, weight());
        idButtons.addView(share, weight());
        idCard.addView(idButtons);
        panel.addView(idCard);

        // how to activate
        TextView steps = text(getString(R.string.license_steps, LicenseConfig.SUPPORT_CONTACT), 14, TEXT, false);
        steps.setLineSpacing(0, 1.25f);
        steps.setPadding(dp(4), dp(14), dp(4), dp(10));
        panel.addView(steps);

        // code entry
        codeField = new EditText(this);
        codeField.setHint(R.string.license_code_hint);
        codeField.setHintTextColor(HINT);
        codeField.setTextColor(TEXT);
        codeField.setTextSize(14);
        codeField.setTypeface(Typeface.MONOSPACE);
        codeField.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        codeField.setTextDirection(View.TEXT_DIRECTION_LTR);
        codeField.setGravity(Gravity.START | Gravity.TOP);
        codeField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        codeField.setMinLines(3);
        codeField.setMaxLines(6);
        codeField.setBackground(rounded(CARD, 0xFF2C3B4F));
        codeField.setPadding(dp(12), dp(10), dp(12), dp(10));
        panel.addView(codeField, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        errorView = text("", 13, ERROR, false);
        errorView.setPadding(0, dp(6), 0, 0);
        errorView.setVisibility(View.GONE);
        panel.addView(errorView);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(12), 0, 0);
        Button paste = button(getString(R.string.license_paste), false);
        paste.setOnClickListener(v -> {
            ClipboardManager clipboard = (ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null && clipboard.hasPrimaryClip() && clipboard.getPrimaryClip().getItemCount() > 0) {
                CharSequence pasted = clipboard.getPrimaryClip().getItemAt(0).coerceToText(this);
                if (pasted != null) codeField.setText(pasted);
            }
        });
        Button activate = button(getString(R.string.license_activate), true);
        activate.setOnClickListener(v -> tryActivate());
        actions.addView(paste, weight());
        actions.addView(activate, weight());
        panel.addView(actions);

        if (!LicenseManager.isConfigured()) {
            TextView notConfigured = text(getString(R.string.license_not_configured), 13, ERROR, false);
            notConfigured.setPadding(0, dp(12), 0, 0);
            panel.addView(notConfigured);
        }
        View web = com.parswow.mobile.WebLinks.card(this);
        LinearLayout.LayoutParams webParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        webParams.topMargin = dp(16);
        panel.addView(web, webParams);
        setContentView(scroll);
    }

    private void tryActivate() {
        String code = codeField.getText().toString();
        if (LicenseManager.normalizeCode(code).isEmpty()) {
            showError(getString(R.string.license_code_empty));
        }
        else if (LicenseManager.activate(this, code)) {
            Toast.makeText(this, R.string.license_activated, Toast.LENGTH_LONG).show();
            openApp();
        }
        else {
            showError(getString(R.string.license_code_invalid));
        }
    }

    private void showError(String message) {
        errorView.setText(message);
        errorView.setVisibility(View.VISIBLE);
    }

    // ---- small view helpers ----------------------------------------------------------------

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView text(String value, int sp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        if (bold) view.setTypeface(view.getTypeface(), Typeface.BOLD);
        return view;
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(rounded(CARD, 0xFF2C3B4F));
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        return card;
    }

    private GradientDrawable rounded(int fill, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(10));
        drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private Button button(String label, boolean primary) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTextColor(primary ? Color.BLACK : TEXT);
        button.setBackground(rounded(primary ? ACCENT : CARD, primary ? ACCENT : 0xFF3A4C63));
        return button;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        params.setMargins(dp(4), dp(4), dp(4), dp(4));
        return params;
    }
}
