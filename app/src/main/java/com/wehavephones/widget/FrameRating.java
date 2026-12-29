package com.wehavephones.widget;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.preference.PreferenceManager;

import com.wehavephones.R;
import com.wehavephones.xserver.Window;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.Locale;

/**
 * FPS and optional performance details in a small box. Drag it to move it. Its
 * place is saved as a share of the free space around it, so it fits any screen.
 */
public class FrameRating extends FrameLayout implements Runnable {
    private static final long SAMPLE_INTERVAL_MS = 1000;
    private static final String KEY_POSITION_X = "performance_overlay_position_x";
    private static final String KEY_POSITION_Y = "performance_overlay_position_y";
    private final FrameCounter counter = new FrameCounter();
    private boolean showDetails = false;
    private final SharedPreferences preferences;
    private final OnLayoutChangeListener parentLayoutListener =
            (view, l, t, r, b, oldL, oldT, oldR, oldB) -> applyPosition();
    /** Share of the free space left of and above the box, 0 to 1. */
    private float positionX;
    private float positionY;
    private boolean dragging;
    private boolean moved;
    private float grabX;
    private float grabY;
    private final TextView textView;
    private final TextView detailsView;

    public FrameRating(Context context) {
        this(context, null);
    }

    public FrameRating(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public FrameRating(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);

        LayoutInflater.from(context).inflate(R.layout.frame_rating, this, true);
        textView = findViewById(R.id.TVFPS);
        detailsView = findViewById(R.id.TVPerfDetails);
        setBackgroundResource(R.drawable.frame_rating_background);

        preferences = PreferenceManager.getDefaultSharedPreferences(context);
        positionX = preferences.getFloat(KEY_POSITION_X, 0.01f);
        positionY = preferences.getFloat(KEY_POSITION_Y, 0.01f);
    }

    /** Stacks frame time, free memory and battery temperature under the FPS. */
    public void setShowDetails(boolean showDetails) {
        this.showDetails = showDetails;
        detailsView.setVisibility(showDetails ? View.VISIBLE : View.GONE);
    }

    /** A window presented a frame. Any thread. */
    public void onWindowFrame(Window window) {
        counter.onWindowFrame(window, System.nanoTime());
    }

    /** The host drew a frame. Any thread. */
    public void onHostFrame() {
        counter.onHostFrame(System.nanoTime());
    }

    /** Stops counting the frames of this window and the windows inside it. Any thread. */
    public void onWindowUnmapped(Window unmapped) {
        counter.removeWindows((source) -> {
            for (Window window = (Window)source; window != null; window = window.getParent()) {
                if (window == unmapped) return true;
            }
            return false;
        });
    }

    private float freeSpace(boolean horizontal) {
        View parent = (View)getParent();
        if (parent == null) return 0;
        return Math.max(0, horizontal ? parent.getWidth() - getWidth() : parent.getHeight() - getHeight());
    }

    private void applyPosition() {
        setTranslationX(positionX * freeSpace(true));
        setTranslationY(positionY * freeSpace(false));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        applyPosition();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                moved = false;
                grabX = event.getX();
                grabY = event.getY();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) drag(event.getX() - grabX, event.getY() - grabY);
                return true;
            case MotionEvent.ACTION_POINTER_UP:
                // The finger that holds the box left. Another one must not make it jump.
                if (event.getActionIndex() == 0) dragging = false;
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                if (moved) {
                    preferences.edit().putFloat(KEY_POSITION_X, positionX).putFloat(KEY_POSITION_Y, positionY).apply();
                }
                else if (event.getActionMasked() == MotionEvent.ACTION_UP) performClick();
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    /** Event coordinates move with the box, so each step is the distance still to go. */
    private void drag(float dx, float dy) {
        if (!moved && Math.hypot(dx, dy) < ViewConfiguration.get(getContext()).getScaledTouchSlop()) return;
        moved = true;
        float freeX = freeSpace(true);
        float freeY = freeSpace(false);
        if (freeX > 0) positionX = Math.max(0, Math.min(1, (getTranslationX() + dx) / freeX));
        if (freeY > 0) positionY = Math.max(0, Math.min(1, (getTranslationY() + dy) / freeY));
        applyPosition();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ((View)getParent()).addOnLayoutChangeListener(parentLayoutListener);
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        removeCallbacks(this);
        if (visibility == VISIBLE) {
            counter.sample();
            postDelayed(this, SAMPLE_INTERVAL_MS);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(this);
        ((View)getParent()).removeOnLayoutChangeListener(parentLayoutListener);
        super.onDetachedFromWindow();
    }

    @Override
    public void run() {
        counter.sample();
        textView.setText(String.format(Locale.ENGLISH, "%.1f", counter.getFps()));
        if (showDetails) detailsView.setText(formatDetails());
        postDelayed(this, SAMPLE_INTERVAL_MS);
    }

    private String formatDetails() {
        StringBuilder sb = new StringBuilder();
        float fps = counter.getFps();
        if (fps > 0) {
            sb.append(String.format(Locale.ENGLISH, "%.1f ms (max %d)", 1000f / fps, counter.getMaxIntervalMs()));
        }
        long availableMB = readMemAvailableMB();
        if (availableMB >= 0) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(String.format(Locale.ENGLISH, "RAM %.1f GB free", availableMB / 1024f));
        }
        Intent battery = getContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int temperature = battery != null ? battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE) : Integer.MIN_VALUE;
        if (temperature != Integer.MIN_VALUE) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(String.format(Locale.ENGLISH, "%.1f\u00B0C", temperature / 10f));
        }
        return sb.toString();
    }

    private static long readMemAvailableMB() {
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/meminfo"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("MemAvailable:")) {
                    return Long.parseLong(line.replaceAll("[^0-9]", "")) / 1024;
                }
            }
        }
        catch (Exception e) {}
        return -1;
    }
}