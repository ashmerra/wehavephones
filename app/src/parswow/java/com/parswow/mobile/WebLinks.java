package com.parswow.mobile;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.parswow.R;

/** The server's website pages. A tap opens exactly these addresses in the player's browser. */
public final class WebLinks {
    public static final String REGISTER = "https://me.pars-wow.ir/register.html";
    /** Second address of the same registration page (both talk to the same server API). */
    public static final String REGISTER_ALT = "https://my.pars-wow.ir/register.html";
    public static final String STORE = "https://me.pars-wow.ir/store.html";
    public static final String ARMORY = "https://me.pars-wow.ir/armory.html";
    public static final String DOWNLOAD = "https://me.pars-wow.ir/addons.html";

    private WebLinks() {}

    public static void open(Context context, String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        }
        catch (Exception e) {
            Toast.makeText(context, R.string.parswow_web_open_failed, Toast.LENGTH_LONG).show();
        }
    }

    /** "No account?" card: create account on top, store / armory / download underneath. */
    public static View card(Context context) {
        float d = context.getResources().getDisplayMetrics().density;
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF17212F);
        bg.setCornerRadius(10 * d);
        bg.setStroke(Math.round(d), 0xFF2C3B4F);
        card.setBackground(bg);
        int pad = Math.round(12 * d);
        card.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(context);
        title.setText(R.string.parswow_web_title);
        title.setTextColor(0xFFE8EEF4);
        title.setTextSize(15);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        card.addView(title);

        card.addView(button(context, R.string.parswow_web_register, REGISTER, true));
        card.addView(button(context, R.string.parswow_web_store, STORE, false));
        card.addView(button(context, R.string.parswow_web_armory, ARMORY, false));
        card.addView(button(context, R.string.parswow_web_download, DOWNLOAD, false));
        return card;
    }

    private static Button button(Context context, int label, String url, boolean primary) {
        float d = context.getResources().getDisplayMetrics().density;
        Button button = new Button(context);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTextColor(primary ? Color.BLACK : 0xFFE8EEF4);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(primary ? 0xFF62B2F2 : 0xFF223044);
        bg.setCornerRadius(8 * d);
        button.setBackground(bg);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.round(44 * d));
        params.topMargin = Math.round(8 * d);
        button.setLayoutParams(params);
        button.setOnClickListener(v -> open(context, url));
        return button;
    }
}
