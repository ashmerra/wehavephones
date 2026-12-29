package com.wehavephones.mobile;

import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.SystemClock;
import android.view.DisplayCutout;
import android.view.HapticFeedbackConstants;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import com.wehavephones.R;
import com.wehavephones.XServerDisplayActivity;
import com.wehavephones.xserver.Pointer;
import com.wehavephones.xserver.XKeycode;
import com.wehavephones.xserver.XServer;

/** Native movement/camera overlay. Spells and other game UI receive absolute mouse taps. */
public final class MobileTouchControlsView extends View implements MobileTouchInput.Sink, MobileTouchMenu.Host {
    // The app's navy keys, blue primary keys and silver labels, kept translucent over the game.
    private static final int LIP = 0xCC06162D, KEY_TOP = 0xD9173F6B, KEY_BOTTOM = 0xD90A2448, KEY_EDGE = 0xCC6FA6DB,
            ACTIVE_TOP = 0xF22272BA, ACTIVE_BOTTOM = 0xF21059AF, ACTIVE_EDGE = 0xFF75BDF4,
            SILVER_LIGHT = 0xFFEFF4F8, SILVER = 0xFFBAC7D6, BLUE_LIGHT = 0xFF2C91E5, WHITE = 0xFFFFFFFF,
            SHADE = 0x9906162D, PANEL = 0xF20B2344;
    private static final long BANNER_MS = 3400, STICK_AREA_MS = 2400, RIPPLE_MS = 260, PULSE_MS = 380, HOLD_DELAY_MS = 120;
    /** Floating stick reach in stick radii, with extra room to the right. */
    private static final float FLOAT_REACH = 1.6f, FLOAT_RIGHT_REACH = 1.9f;
    private static final int STICK = MobileTouchLayout.COUNT, WHEEL_CONTROL = STICK + 1,
            EDIT_DONE = WHEEL_CONTROL + 1, EDIT_RESET = WHEEL_CONTROL + 2;
    private static final String POSITION_PREFIX = "wehavephones_mobile_touch_position_",
            HIDDEN_PREFIX = "wehavephones_mobile_touch_hidden_";
    private static final MobileTouchInput.Zone[] ZONES = {MobileTouchInput.Zone.ESCAPE, MobileTouchInput.Zone.MAP,
            MobileTouchInput.Zone.BAGS, MobileTouchInput.Zone.MORE, MobileTouchInput.Zone.TARGET, MobileTouchInput.Zone.INTERACT,
            MobileTouchInput.Zone.JUMP, MobileTouchInput.Zone.PLAY, MobileTouchInput.Zone.MENUS, MobileTouchInput.Zone.KEYBOARD,
            MobileTouchInput.Zone.INSPECT, MobileTouchInput.Zone.HANDLE, MobileTouchInput.Zone.SHIFT};
    private static final int[] ICONS = {R.drawable.wehavephones_touch_ic_x, R.drawable.wehavephones_touch_ic_map_trifold,
            R.drawable.wehavephones_touch_ic_backpack, R.drawable.wehavephones_touch_ic_squares_four,
            R.drawable.wehavephones_touch_ic_crosshair, R.drawable.wehavephones_touch_ic_hand_grabbing,
            R.drawable.wehavephones_touch_ic_arrow_fat_line_up, R.drawable.wehavephones_touch_ic_sword,
            R.drawable.wehavephones_touch_ic_cursor_click, R.drawable.wehavephones_touch_ic_keyboard,
            R.drawable.wehavephones_touch_ic_magnifying_glass, R.drawable.wehavephones_flip_phone,
            R.drawable.wehavephones_touch_ic_arrow_fat_up};
    private static final int[] LABELS = {R.string.wehavephones_touch_menu, R.string.wehavephones_touch_map,
            R.string.wehavephones_touch_bags, R.string.wehavephones_touch_more, R.string.wehavephones_touch_target,
            R.string.wehavephones_touch_interact, R.string.wehavephones_touch_jump, R.string.wehavephones_touch_play,
            R.string.wehavephones_touch_menus, R.string.wehavephones_touch_keyboard, R.string.wehavephones_touch_inspect,
            R.string.wehavephones_touch_handle, R.string.wehavephones_touch_shift};

    private final XServer xServer;
    private final XServerDisplayActivity activity;
    private final MobileTouchInput input;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final Typeface bold = Typeface.create("sans-serif-medium", Typeface.BOLD);
    private final Path path = new Path();
    private final RectF face = new RectF(), scratch = new RectF();
    private float density;
    private final RectF[] buttons = new RectF[MobileTouchLayout.COUNT];
    private final Drawable[] icons = new Drawable[MobileTouchLayout.COUNT];
    private final String[] labels = new String[MobileTouchLayout.COUNT];
    private final Drawable dive, skull, runner, expand, prohibit;
    private MobileTouchLayout layout;
    private MobileTouchLayout.Bounds lastViewport;
    private MobileTouchLayout.Bounds safeArea;
    private MobileTouchLayout.Wheel wheel;
    private PointF wheelPosition;
    private float stickX, stickY, radius, knobX, knobY;
    /** Where the stick rests. A floating stick moves its center to the thumb and returns here. */
    private float homeX, homeY;
    private int stickPointer = -1;
    private XKeycode nextModifier, heldModifier;
    private final Runnable holdCheck;
    private boolean runLockArmed;
    private boolean diving;
    private boolean toolbarCollapsed;
    private int handlePointer = -1;
    private float handleX = .03f, handleY = .43f, handleLastX, handleLastY;
    private float insetLeft, insetTop, insetRight, insetBottom;
    // Feedback that the finger would otherwise hide: hint banners, tap ripples and completed holds.
    private String bannerTitle, bannerHint;
    private final Set<String> sessionHints = new HashSet<>();
    private Drawable bannerIcon;
    private long stickAreaAt = -STICK_AREA_MS;
    private long bannerAt = -BANNER_MS, rippleAt = -RIPPLE_MS, pulseAt = -PULSE_MS;
    private float rippleX, rippleY, pulseX, pulseY;
    // The keyboard pan when the gesture began, and when a touch last placed the pointer.
    private int gesturePan;
    private long pointerPlacedAt = -TAPPED_FIELD_MS, cameraReleasedAt;
    // Where this gesture's two-finger scroll began, and when it may send wheel clicks.
    private boolean scrollAnchored;
    private float scrollX, scrollY;
    private long scrollReadyAt;
    private static final long SCROLL_SETTLE_MS = 100;
    private static final long TAPPED_FIELD_MS = 1500, POINTER_REST_MS = 120, DRAG_PRESS_MS = 50;
    // A UI drag whose button press still waits at its start, and where the finger is now.
    private boolean dragPressPending;
    private float dragX, dragY;
    // Where the finger last was on the game's screen while a UI drag holds the button, or null.
    private int[] draggedTo;
    /** Guest pixel inside the touch addon's pointer rest frame in the top-left corner. */
    private static final int POINTER_REST = 2;
    private boolean guide, swallowing;
    private final MobileTouchMenu menu;
    /** Whether the running game is Forever, which has windows the other games lack. */
    private volatile boolean forever;
    private final PointF[] positions = new PointF[STICK + 1];
    /** Controls hidden in the layout editor. Play and Menus share the switch's entry. */
    private final boolean[] hidden = new boolean[STICK + 1];
    private final RectF editDone = new RectF(), editReset = new RectF();
    private final int touchSlop;
    private boolean editing, movedControl;
    private int editPointer = -1, editTarget = -1;
    private float editDownX, editDownY, grabX, grabY;

    public MobileTouchControlsView(XServerDisplayActivity activity) {
        super(activity);
        this.activity = activity;
        xServer = activity.getXServer();
        density = getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(activity).getScaledTouchSlop();
        input = new MobileTouchInput(this, touchSlop);
        SharedPreferences prefs = WeHavePhonesConfig.prefs(activity);
        wheelPosition = WeHavePhonesConfig.getMobileTouchWheelPosition(activity);
        for (int i = 0; i < positions.length; i++) {
            String key = positionKey(i);
            float x = prefs.getFloat(key + "_x", Float.NaN), y = prefs.getFloat(key + "_y", Float.NaN);
            if (x >= 0 && x <= 1 && y >= 0 && y <= 1) positions[i] = new PointF(x, y);
            hidden[i] = MobileTouchLayout.canHide(i) && prefs.getBoolean(HIDDEN_PREFIX + controlName(i), false);
        }
        paint.setTypeface(medium);
        text.setTypeface(medium);
        holdCheck = () -> input.advanceTime(SystemClock.uptimeMillis());
        for (int i = 0; i < buttons.length; i++) {
            buttons[i] = new RectF();
            icons[i] = activity.getDrawable(ICONS[i]).mutate();
            labels[i] = activity.getString(LABELS[i]);
        }
        dive = activity.getDrawable(R.drawable.wehavephones_touch_ic_arrow_fat_line_down).mutate();
        skull = activity.getDrawable(R.drawable.wehavephones_touch_ic_skull).mutate();
        runner = activity.getDrawable(R.drawable.wehavephones_touch_ic_person_simple_run).mutate();
        expand = activity.getDrawable(R.drawable.wehavephones_touch_ic_caret_down).mutate();
        prohibit = activity.getDrawable(R.drawable.wehavephones_touch_ic_prohibit).mutate();
        menu = new MobileTouchMenu(activity, this);
        setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentDescription(activity.getString(R.string.wehavephones_settings_mobile_touch));
        // Android drops every performHapticFeedback call on this view while this is off.
        // Only the auto run lock, ring changes and the editor vibrate. Presses and holds stay silent.
        setHapticFeedbackEnabled(WeHavePhonesConfig.isMobileTouchHaptics(activity));
        setVisibility(GONE);
    }

    /** {@code show} is true while a game prepared for touch mode runs. */
    public void showForGame(boolean show) {
        if (show == (getVisibility() == VISIBLE)) return;
        cancelTouches();
        nextModifier = null;
        guide = false;
        editing = false;
        // Login, realm selection and character creation need the whole screen.
        // Play explicitly returns to movement after entering the world.
        if (show) {
            sessionHints.clear();
            forever = false;
            // Reading every process is too slow for the UI thread. The menu opens much later.
            new Thread(() -> {
                ProcessScanner.Entry wow = ProcessScanner.findWowProcess();
                forever = wow != null && WowFlavor.forExecutable(wow.argv0).family == WowFlavor.Family.FOREVER;
            }, "wehavephones-touch-game").start();
            bannerAt = -BANNER_MS;
            input.setUiMode(true);
            chord(XKeycode.KEY_SHIFT_L, XKeycode.KEY_F9);
            toolbarCollapsed = true;
            refreshLayout();
            if (!WeHavePhonesConfig.isMobileTouchGuideSeen(getContext(), "menus")) {
                banner(icons[MobileTouchLayout.HANDLE], labels[MobileTouchLayout.HANDLE],
                        getContext().getString(R.string.wehavephones_touch_handle_hint));
            }
        } else menu.dismiss();
        setVisibility(show ? VISIBLE : GONE);
        syncCursor();
        writeTestLayout();
    }

    /**
     * Play aims with fingers, so the pointer only marks the last tap or the start of the last
     * camera drag. Hide it there. Menus, Inspect and the collapsed Controls tab keep it.
     */
    private void syncCursor() {
        if (xServer.getRenderer() == null) return;
        xServer.getRenderer().setCursorHidden(getVisibility() == VISIBLE && !toolbarCollapsed && !input.isUiMode());
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        cancelTouches();
        refreshLayout();
    }

    @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        cancelTouches();
        refreshLayout();
        return super.onApplyWindowInsets(insets);
    }

    @Override protected void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        cancelTouches();
        refreshLayout();
    }

    private void refreshLayout() {
        density = getResources().getDisplayMetrics().density;
        float left = 0, top = 0, right = 0, bottom = 0;
        if (Build.VERSION.SDK_INT >= 28 && getRootWindowInsets() != null) {
            DisplayCutout cutout = getRootWindowInsets().getDisplayCutout();
            if (cutout != null) {
                left = cutout.getSafeInsetLeft(); top = cutout.getSafeInsetTop();
                right = cutout.getSafeInsetRight(); bottom = cutout.getSafeInsetBottom();
            }
        }
        lastViewport = viewport();
        layout = new MobileTouchLayout(getWidth(), getHeight(), density, left, top, right, bottom, lastViewport, input.isUiMode(),
                MobileTouchLayout.controlScale(WeHavePhonesConfig.getMobileTouchScale(getContext())));
        insetLeft = left; insetTop = top; insetRight = right; insetBottom = bottom;
        safeArea = new MobileTouchLayout.Bounds(left, top, Math.max(left + 1, getWidth() - right),
                Math.max(top + 1, getHeight() - bottom));
        radius = layout.radius;
        applyPositions();
        labels[MobileTouchLayout.JUMP] = getContext().getString(diving ? R.string.wehavephones_touch_dive : R.string.wehavephones_touch_jump);
        syncCursor();
        invalidate();
        writeTestLayout();
    }

    private void applyPositions() {
        updateWheel(wheelPosition);
        stickX = knobX = homeX = layout.stickX;
        stickY = knobY = homeY = layout.stickY;
        for (int i = 0; i < buttons.length; i++) {
            MobileTouchLayout.Bounds bounds = layout.buttons[i];
            if (bounds == null || toolbarCollapsed) buttons[i].setEmpty();
            else buttons[i].set(bounds.left, bounds.top, bounds.right, bounds.bottom);
        }
        if (toolbarCollapsed) {
            updateHandle();
            return;
        }
        for (int i = 0; i < positions.length; i++) {
            PointF position = positions[i];
            if (position == null || i == MobileTouchLayout.MENUS || i == MobileTouchLayout.HANDLE) continue;
            if (i == STICK ? input.isUiMode() : buttons[i].isEmpty()) continue;
            placeControl(i, safeArea.left + safeArea.width() * position.x, safeArea.top + safeArea.height() * position.y);
        }
        // The editor keeps hidden controls on screen, so a tap can show them again.
        if (editing) layoutEditActions();
        else for (int i = 0; i < buttons.length; i++) if (isHidden(i)) buttons[i].setEmpty();
    }

    /**
     * Debuggable builds only: the current mode and key bounds in screen pixels, in
     * files/wehavephones/touch-layout.json, so device tests press keys without fixed coordinates.
     */
    private void writeTestLayout() {
        if ((getContext().getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0 || layout == null) return;
        int[] origin = new int[2];
        getLocationOnScreen(origin);
        try {
            JSONObject json = new JSONObject()
                    .put("mode", toolbarCollapsed ? "collapsed" : input.isInspectMode() ? "inspect" : input.isUiMode() ? "menus" : "play")
                    .put("visible", getVisibility() == VISIBLE)
                    .put("guide", guide)
                    .put("editing", editing)
                    .put("hidden", hiddenNames())
                    .put("stick", new JSONArray().put(origin[0] + homeX).put(origin[1] + homeY).put(radius));
            if (editing) {
                json.put("editDone", new JSONArray().put(origin[0] + editDone.centerX()).put(origin[1] + editDone.centerY()));
                json.put("editReset", new JSONArray().put(origin[0] + editReset.centerX()).put(origin[1] + editReset.centerY()));
            }
            if (lastViewport != null) json.put("viewport", new JSONArray().put(origin[0] + lastViewport.left)
                    .put(origin[1] + lastViewport.top).put(origin[0] + lastViewport.right).put(origin[1] + lastViewport.bottom));
            // The action wheel's hub and unit, when it takes swipes.
            if (wheelEnabled()) json.put("wheel",
                    new JSONArray().put(origin[0] + wheel.x).put(origin[1] + wheel.y).put(wheel.unitY));
            JSONObject keys = new JSONObject();
            for (int i = 0; i < buttons.length; i++) {
                RectF rect = buttons[i];
                if (rect.isEmpty()) continue;
                keys.put(ZONES[i].name().toLowerCase(Locale.ROOT), new JSONArray().put(origin[0] + rect.left)
                        .put(origin[1] + rect.top).put(origin[0] + rect.right).put(origin[1] + rect.bottom));
            }
            json.put("keys", keys);
            File dir = new File(getContext().getFilesDir(), "wehavephones");
            File target = new File(dir, "touch-layout.json"), temp = new File(dir, "touch-layout.json.tmp");
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            try (FileOutputStream out = new FileOutputStream(temp)) {
                out.write(json.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (!temp.renameTo(target)) temp.delete();
        } catch (IOException | JSONException ignored) {
            // Test aid only.
        }
    }

    private void updateHandle() {
        MobileTouchLayout.Bounds handle = MobileTouchLayout.handle(getWidth(), getHeight(), density,
                handleX * getWidth(), handleY * getHeight(), insetLeft, insetTop, insetRight, insetBottom);
        buttons[MobileTouchLayout.HANDLE].set(handle.left, handle.top, handle.right, handle.bottom);
    }

    private static String controlName(int control) {
        return control == STICK ? "stick" : ZONES[control].name().toLowerCase(Locale.ROOT);
    }

    private static String positionKey(int control) {
        return POSITION_PREFIX + controlName(control);
    }

    private boolean isHidden(int control) {
        if (control == WHEEL_CONTROL) return !WeHavePhonesConfig.isMobileTouchWheel(getContext());
        if (control == MobileTouchLayout.SHIFT) return !WeHavePhonesConfig.isMobileTouchShiftKey(getContext());
        return hidden[control == MobileTouchLayout.MENUS ? MobileTouchLayout.PLAY : control];
    }

    private JSONArray hiddenNames() {
        JSONArray names = new JSONArray();
        for (int i = 0; i < hidden.length; i++) if (hidden[i]) names.put(controlName(i));
        if (wheel != null && isHidden(WHEEL_CONTROL)) names.put("wheel");
        return names;
    }

    /**
     * A tap in the editor hides or shows a control. A hidden wheel turns the Action wheel setting
     * off, so the stock action grid returns, the same as the menu entry. The Shift key follows
     * its setting too.
     */
    private void toggleHidden(int control) {
        if (!MobileTouchLayout.canHide(control)) return;
        if (control == WHEEL_CONTROL) {
            setWheel(isHidden(WHEEL_CONTROL), false);
            return;
        }
        if (control == MobileTouchLayout.SHIFT) {
            setShiftKey(isHidden(control));
            return;
        }
        hidden[control] = !hidden[control];
        SharedPreferences.Editor prefs = WeHavePhonesConfig.prefs(getContext()).edit();
        if (hidden[control]) prefs.putBoolean(HIDDEN_PREFIX + controlName(control), true);
        else prefs.remove(HIDDEN_PREFIX + controlName(control));
        prefs.apply();
    }

    private RectF controlBounds(int control) {
        if (control == WHEEL_CONTROL) {
            MobileTouchLayout.Bounds bounds = wheel.bounds();
            return new RectF(bounds.left, bounds.top, bounds.right, bounds.bottom);
        }
        if (control == STICK) {
            float reach = radius * 1.2f;
            return new RectF(stickX - reach, stickY - reach, stickX + reach, stickY + reach);
        }
        if (control == MobileTouchLayout.PLAY) {
            RectF bounds = new RectF(buttons[control]);
            bounds.union(buttons[MobileTouchLayout.MENUS]);
            return bounds;
        }
        return buttons[control];
    }

    private void placeControl(int control, float x, float y) {
        if (control == WHEEL_CONTROL) {
            updateWheel(new PointF(
                    Math.max(0, Math.min(1, (x - lastViewport.left) / lastViewport.width())),
                    Math.max(0, Math.min(1, (y - lastViewport.top) / lastViewport.height()))));
            return;
        }
        RectF bounds = controlBounds(control);
        MobileTouchLayout.Bounds area = safeArea;
        if (control == STICK) {
            // The auto-run target needs to stay reachable above the movement stick.
            float runRoom = radius * (MobileTouchInput.RUN_LOCK_MIN_OFFSET + MobileTouchInput.RUN_LOCK_RADIUS - 1.2f);
            area = new MobileTouchLayout.Bounds(area.left, area.top + runRoom, area.right, area.bottom);
        }
        MobileTouchLayout.Bounds placed = new MobileTouchLayout.Bounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
                .centeredInside(x, y, area);
        if (control == STICK) {
            stickX = knobX = homeX = placed.left + placed.width() / 2;
            stickY = knobY = homeY = placed.top + placed.height() / 2;
        } else {
            float dx = placed.left - bounds.left, dy = placed.top - bounds.top;
            buttons[control].offset(dx, dy);
            if (control == MobileTouchLayout.PLAY) buttons[MobileTouchLayout.MENUS].offset(dx, dy);
        }
    }

    private void savePosition(int control) {
        if (control == WHEEL_CONTROL) {
            wheelPosition = new PointF((wheel.x - lastViewport.left) / lastViewport.width(),
                    (wheel.y - lastViewport.top) / lastViewport.height());
            WeHavePhonesConfig.setMobileTouchWheelPosition(getContext(), wheelPosition);
            applyWheelPosition();
            return;
        }
        RectF bounds = controlBounds(control);
        PointF position = new PointF((bounds.centerX() - safeArea.left) / safeArea.width(),
                (bounds.centerY() - safeArea.top) / safeArea.height());
        positions[control] = position;
        String key = positionKey(control);
        WeHavePhonesConfig.prefs(getContext()).edit().putFloat(key + "_x", position.x)
                .putFloat(key + "_y", position.y).apply();
    }

    private void resetPositions() {
        SharedPreferences.Editor prefs = WeHavePhonesConfig.prefs(getContext()).edit();
        for (int i = 0; i < positions.length; i++) {
            String key = positionKey(i);
            prefs.remove(key + "_x").remove(key + "_y").remove(HIDDEN_PREFIX + controlName(i));
        }
        prefs.apply();
        Arrays.fill(positions, null);
        Arrays.fill(hidden, false);
        if (wheel != null && isHidden(WHEEL_CONTROL)) setWheel(true, false);
        setShiftKey(false);
        if (wheelPosition != null) {
            wheelPosition = null;
            WeHavePhonesConfig.setMobileTouchWheelPosition(getContext(), null);
            applyWheelPosition();
        }
        applyPositions();
    }

    private void updateWheel(PointF position) {
        float gameAspect = (float) xServer.screenInfo.width / xServer.screenInfo.height;
        wheel = new MobileTouchLayout.Wheel(lastViewport,
                gameAspect, layout.controls, position == null ? Float.NaN : position.x, position == null ? Float.NaN : position.y);
        input.setWheel(wheel.x, wheel.y, MobileTouchLayout.WHEEL_DEAD * wheel.unitY, wheel.unitX / wheel.unitY);
    }

    private boolean wheelEnabled() {
        return wheel != null && WeHavePhonesConfig.isMobileTouchWheel(getContext());
    }

    private void applyWheelPosition() {
        // The touch addon samples the guest pointer on the move chord. No mouse button is sent.
        if (wheelPosition != null) xServer.injectPointerMove(Math.round(wheelPosition.x * xServer.screenInfo.width),
                Math.round(wheelPosition.y * xServer.screenInfo.height));
        chord(XKeycode.KEY_CTRL_L, XKeycode.KEY_SHIFT_L, wheelPosition == null ? XKeycode.KEY_DEL : XKeycode.KEY_END);
    }

    /**
     * Done and Reset sit at the bottom center. When controls cover that spot, they take the first
     * free row from the top down, so they never cover a key the player wants to move or hide.
     */
    private void layoutEditActions() {
        float center = safeArea.left + safeArea.width() / 2;
        float width = Math.min(116 * density, safeArea.width() * .23f);
        float height = 44 * density, gap = 4 * density, margin = 8 * density;
        float top = safeArea.bottom - margin - height;
        if (editActionsBlocked(center, width, height, gap, top)) {
            top = safeArea.top + (safeArea.height() - height) / 2;
            for (float y = safeArea.top + margin; y + height <= safeArea.bottom - margin; y += height / 4) {
                if (!editActionsBlocked(center, width, height, gap, y)) {
                    top = y;
                    break;
                }
            }
        }
        editReset.set(center - gap - width, top, center - gap, top + height);
        editDone.set(center + gap, top, center + gap + width, top + height);
    }

    private boolean editActionsBlocked(float center, float width, float height, float gap, float top) {
        RectF row = new RectF(center - gap - width, top, center + gap + width, top + height);
        for (RectF button : buttons) if (RectF.intersects(row, button)) return true;
        return (!input.isUiMode() && RectF.intersects(row, controlBounds(STICK)))
                || (wheel != null && RectF.intersects(row, controlBounds(WHEEL_CONTROL)));
    }

    private boolean editTouch(MotionEvent event) {
        int action = event.getActionMasked();
        int index = event.getActionIndex();
        if (action == MotionEvent.ACTION_DOWN) {
            editPointer = event.getPointerId(index);
            editDownX = event.getX(index);
            editDownY = event.getY(index);
            if (editDone.contains(editDownX, editDownY)) editTarget = EDIT_DONE;
            else if (editReset.contains(editDownX, editDownY)) editTarget = EDIT_RESET;
            else {
                editTarget = buttonAt(editDownX, editDownY);
                if (editTarget == MobileTouchLayout.MENUS) editTarget = MobileTouchLayout.PLAY;
                if (editTarget == -1 && !input.isUiMode() && hitsStick(editDownX, editDownY)) editTarget = STICK;
                if (editTarget == -1 && wheel != null && wheel.contains(editDownX, editDownY)) editTarget = WHEEL_CONTROL;
                if (editTarget == WHEEL_CONTROL) {
                    grabX = editDownX - wheel.x;
                    grabY = editDownY - wheel.y;
                } else if (editTarget != -1) {
                    RectF bounds = controlBounds(editTarget);
                    grabX = editDownX - bounds.centerX();
                    grabY = editDownY - bounds.centerY();
                }
            }
            if (editTarget != -1) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        } else if (action == MotionEvent.ACTION_MOVE && editTarget >= 0 && editTarget <= WHEEL_CONTROL) {
            int pointer = event.findPointerIndex(editPointer);
            if (pointer != -1) dragControl(event.getX(pointer), event.getY(pointer));
        } else if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP)
                && event.getPointerId(index) == editPointer) {
            float x = event.getX(index), y = event.getY(index);
            if (editTarget == EDIT_DONE && editDone.contains(x, y)) {
                editing = false;
                swallowing = action == MotionEvent.ACTION_POINTER_UP;
                applyPositions();
            } else if (editTarget == EDIT_RESET && editReset.contains(x, y)) resetPositions();
            else if (editTarget >= 0 && editTarget <= WHEEL_CONTROL) {
                dragControl(x, y);
                if (movedControl) savePosition(editTarget);
                else toggleHidden(editTarget);
                layoutEditActions();
            }
            editPointer = editTarget = -1;
            movedControl = false;
            writeTestLayout();
        } else if (action == MotionEvent.ACTION_CANCEL) cancelTouches();
        invalidate();
        return true;
    }

    private void dragControl(float x, float y) {
        if (!movedControl && Math.hypot(x - editDownX, y - editDownY) <= touchSlop) return;
        movedControl = true;
        placeControl(editTarget, x - grabX, y - grabY);
    }

    private int buttonAt(float x, float y) {
        // Keep the menu reachable if another customized control covers its position.
        if (buttons[MobileTouchLayout.MORE].contains(x, y)) return MobileTouchLayout.MORE;
        for (int i = buttons.length - 1; i >= 0; i--) if (buttons[i].contains(x, y)) return i;
        return -1;
    }

    private boolean hitsStick(float x, float y) {
        if (!editing && hidden[STICK]) return false;
        float reach = stickReach(false);
        float dx = x - homeX;
        if (dx > 0) dx *= reach / stickReach(true);
        return Math.hypot(dx, y - homeY) <= reach;
    }

    /**
     * A floating stick catches a thumb in a wider area and centers itself where the thumb
     * lands, so an off-center touch starts still instead of already walking that way.
     */
    private float stickReach(boolean right) {
        if (!editing && WeHavePhonesConfig.isMobileTouchFloatingStick(getContext())) {
            // The wide area extends the right edge to the left third of the screen while keeping
            // the local reach around sticks that have been moved farther to the right.
            return right && WeHavePhonesConfig.isMobileTouchWideStick(getContext()) ? Math.max(radius * FLOAT_RIGHT_REACH, getWidth() / 3f - homeX) : radius * FLOAT_REACH;
        }
        return radius * 1.2f;
    }

    /** Shows where a touch starts the stick, after the player changes that area. */
    private void drawStickArea(Canvas canvas, float strength) {
        float left = stickReach(false), right = stickReach(true);
        Path area = new Path();
        area.addArc(homeX - left, homeY - left, homeX + left, homeY + left, 90, 180);
        area.arcTo(homeX - right, homeY - left, homeX + right, homeY + left, 270, 180, false);
        area.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(BLUE_LIGHT);
        paint.setAlpha((int)(60 * strength));
        canvas.drawPath(area, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * density);
        paint.setColor(ACTIVE_EDGE);
        paint.setAlpha((int)(230 * strength));
        canvas.drawPath(area, paint);
        paint.setAlpha(255);
    }

    private void centerStick() {
        stickPointer = -1;
        stickX = knobX = homeX;
        stickY = knobY = homeY;
    }

    private MobileTouchInput.Zone zone(float x, float y) {
        int key = buttonAt(x, y);
        if (key != -1) return ZONES[key];
        if (toolbarCollapsed || input.isUiMode()) return MobileTouchInput.Zone.UI;
        if (hitsStick(x, y)) return MobileTouchInput.Zone.STICK;
        if (wheelEnabled() && wheel.contains(x, y)) return MobileTouchInput.Zone.WHEEL;
        MobileTouchLayout.Bounds viewport = viewport();
        if (viewport.contains(x, y) && MobileTouchInput.isCameraArea(x - viewport.left, y - viewport.top,
                viewport.width(), viewport.height())) return MobileTouchInput.Zone.CAMERA;
        return MobileTouchInput.Zone.UI;
    }

    /** Vibrates once when the auto run target turns blue, so the thumb knows it can let go. */
    private void checkRunLock() {
        boolean armed = input.isRunLockArmed();
        if (armed && !runLockArmed) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        runLockArmed = armed;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.isFromSource(InputDevice.SOURCE_MOUSE)) return false;
        if (editing) return editTouch(event);
        int action = event.getActionMasked();
        // The guide closes on the first touch. That gesture never reaches the game.
        if (guide && action == MotionEvent.ACTION_DOWN) {
            guide = false;
            swallowing = true;
            invalidate();
            writeTestLayout();
        }
        if (swallowing) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) swallowing = false;
            return true;
        }
        int index = event.getActionIndex(), id = event.getPointerId(index);
        if (action == MotionEvent.ACTION_DOWN) {
            // Placing the pointer moves the pan, so a whole gesture keeps the pan it started with.
            gesturePan = xServer.getRenderer() != null ? xServer.getRenderer().getScreenOffsetY() : 0;
            scrollAnchored = false;
        }
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                if (handlePointer != -1) return true;
                MobileTouchLayout.Bounds viewport = viewport();
                if (lastViewport == null || viewport.width() != lastViewport.width() || viewport.height() != lastViewport.height()) {
                    // The renderer changed between letterboxed and stretched output.
                    refreshLayout();
                }
                MobileTouchInput.Zone zone = zone(event.getX(index), event.getY(index));
                if (zone == MobileTouchInput.Zone.HANDLE) {
                    handlePointer = id;
                    handleLastX = event.getX(index); handleLastY = event.getY(index);
                }
                if (zone == MobileTouchInput.Zone.STICK && stickPointer == -1) {
                    stickPointer = id;
                    if (WeHavePhonesConfig.isMobileTouchFloatingStick(getContext())) {
                        stickX = knobX = event.getX(index);
                        stickY = knobY = event.getY(index);
                    }
                    input.setRunLockRoom((stickY - safeArea.top) / radius);
                }
                input.down(id, zone, event.getX(index), event.getY(index), SystemClock.uptimeMillis());
                if (stickPointer != -1 && !input.isStickHeld()) centerStick();
                postDelayed(holdCheck, MobileTouchInput.HOLD_MS);
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < event.getPointerCount(); i++) {
                    input.updateMultiPosition(event.getPointerId(i), event.getX(i), event.getY(i));
                }
                for (int i = 0; i < event.getPointerCount(); i++) {
                    int pointer = event.getPointerId(i);
                    float x = event.getX(i), y = event.getY(i);
                    input.move(pointer, x, y, stickX, stickY, radius, SystemClock.uptimeMillis());
                    if (pointer == handlePointer) {
                        handleX += (x - handleLastX) / Math.max(1, getWidth());
                        handleY += (y - handleLastY) / Math.max(1, getHeight());
                        updateHandle();
                        handleX = buttons[MobileTouchLayout.HANDLE].left / Math.max(1, getWidth());
                        handleY = buttons[MobileTouchLayout.HANDLE].top / Math.max(1, getHeight());
                        handleLastX = x; handleLastY = y;
                    }
                    if (pointer == stickPointer) {
                        float distance = (float)Math.hypot(x - stickX, y - stickY);
                        float fraction = Math.min(1, radius / Math.max(1, distance));
                        knobX = stickX + (x - stickX) * fraction;
                        knobY = stickY + (y - stickY) * fraction;
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (id == stickPointer) input.move(id, event.getX(index), event.getY(index),
                        stickX, stickY, radius, SystemClock.uptimeMillis());
                input.advanceTime(SystemClock.uptimeMillis());
                input.up(id);
                if (id == handlePointer) handlePointer = -1;
                if (id == stickPointer) centerStick();
                break;
            case MotionEvent.ACTION_CANCEL:
                cancelTouches();
                break;
        }
        checkRunLock();
        invalidate();
        return true;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (layout == null) return;
        if (editing) {
            drawEditor(canvas);
            return;
        }
        long now = SystemClock.uptimeMillis();
        input.advanceTime(now);
        checkRunLock();
        boolean animating = false;
        boolean menus = input.isUiMode();
        if (menus && !toolbarCollapsed) drawModeBadge(canvas);
        drawControls(canvas);
        if (now - stickAreaAt < STICK_AREA_MS && !menus && !hidden[STICK]) {
            drawStickArea(canvas, Math.min(1, (STICK_AREA_MS - (now - stickAreaAt)) / 400f));
            animating = true;
        }
        // Keep animating from the first touch: a still finger sends no move events.
        MobileTouchInput.Hold hold = input.pendingHold(now, 0);
        if (hold != null) animating = true;
        if (hold != null && hold.progress * MobileTouchInput.HOLD_MS >= HOLD_DELAY_MS) {
            float[] center = holdCenter(hold.zone, hold.x, hold.y);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(7 * density);
            paint.setColor(SHADE);
            canvas.drawCircle(center[0], center[1], center[2], paint);
            paint.setStrokeWidth(4 * density);
            paint.setColor(BLUE_LIGHT);
            scratch.set(center[0] - center[2], center[1] - center[2], center[0] + center[2], center[1] + center[2]);
            canvas.drawArc(scratch, -90, 360 * hold.progress, false, paint);
        }
        if (now - pulseAt < PULSE_MS) {
            float t = (now - pulseAt) / (float) PULSE_MS;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(BLUE_LIGHT);
            paint.setAlpha((int)(150 * (1 - t)));
            canvas.drawCircle(pulseX, pulseY, (30 + 22 * t) * density, paint);
            animating = true;
        }
        if (now - rippleAt < RIPPLE_MS) {
            float t = (now - rippleAt) / (float) RIPPLE_MS;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3 * density);
            paint.setColor(SILVER_LIGHT);
            paint.setAlpha((int)(220 * (1 - t)));
            canvas.drawCircle(rippleX, rippleY, (6 + 20 * t) * density, paint);
            animating = true;
        }
        paint.setAlpha(255);
        if (now - bannerAt < BANNER_MS) {
            drawBanner(canvas, now - bannerAt);
            animating = true;
        }
        if (guide) drawGuide(canvas);
        if (animating) postInvalidateOnAnimation();
    }

    private void drawControls(Canvas canvas) {
        if (!input.isUiMode() && !toolbarCollapsed && (editing || !hidden[STICK])) drawEditable(canvas, STICK);
        for (int i = 0; i < buttons.length; i++) {
            if (buttons[i].isEmpty() || i == MobileTouchLayout.MENUS || i == MobileTouchLayout.MORE) continue;
            drawEditable(canvas, i);
        }
        if (!buttons[MobileTouchLayout.MORE].isEmpty()) drawKey(canvas, MobileTouchLayout.MORE);
    }

    private void drawControl(Canvas canvas, int control) {
        if (control == STICK) drawStick(canvas);
        else if (control == MobileTouchLayout.PLAY) drawSwitch(canvas);
        else if (control == MobileTouchLayout.HANDLE) drawHandle(canvas);
        else drawKey(canvas, control);
    }

    /** Draws a control, faded and marked in the editor when it is hidden in play. */
    private void drawEditable(Canvas canvas, int control) {
        if (!editing || !isHidden(control)) {
            drawControl(canvas, control);
            return;
        }
        RectF bounds = new RectF(controlBounds(control));
        int save = canvas.saveLayerAlpha(bounds, 90);
        drawControl(canvas, control);
        canvas.restoreToCount(save);
        drawHiddenBadge(canvas, bounds);
    }

    private void drawHiddenBadge(Canvas canvas, RectF bounds) {
        float r = Math.max(9 * density, Math.min(bounds.width(), bounds.height()) * .16f);
        float cx = bounds.right - r * .8f, cy = bounds.top + r * .8f;
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(PANEL);
        canvas.drawCircle(cx, cy, r, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.2f * density);
        paint.setColor(ACTIVE_EDGE);
        canvas.drawCircle(cx, cy, r, paint);
        drawIcon(canvas, prohibit, cx, cy, r * 1.3f, SILVER_LIGHT);
    }

    private void drawEditor(Canvas canvas) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x6606162D);
        canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
        if (wheel != null) drawWheelEditor(canvas);
        drawControls(canvas);
        if (editTarget >= 0 && editTarget <= STICK) {
            drawEditable(canvas, editTarget);
            scratch.set(controlBounds(editTarget));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * density);
            paint.setColor(ACTIVE_EDGE);
            if (editTarget == STICK) canvas.drawOval(scratch, paint);
            else canvas.drawRoundRect(scratch, 9 * density, 9 * density, paint);
        }
        drawEditAction(canvas, editReset, R.string.wehavephones_touch_move_reset, false, editTarget == EDIT_RESET);
        drawEditAction(canvas, editDone, R.string.wehavephones_touch_move_done, true, editTarget == EDIT_DONE);
        boolean atTop = editDone.centerY() < getHeight() / 2f;
        pill(canvas, getContext().getString(R.string.wehavephones_touch_move_hint),
                safeArea.left + safeArea.width() / 2, atTop ? editDone.bottom + 4 * density : editDone.top - 4 * density,
                0, atTop ? -1 : 1);
    }

    private void drawWheelEditor(Canvas canvas) {
        boolean wheelHidden = isHidden(WHEEL_CONTROL);
        int save = wheelHidden ? canvas.saveLayerAlpha(null, 90) : -1;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * density);
        paint.setColor(ACTIVE_EDGE);
        for (int i = 0; i < MobileTouchLayout.WHEEL_ANGLES.length; i++) {
            double angle = Math.toRadians(MobileTouchLayout.WHEEL_ANGLES[i]);
            float radius = i < 4 ? MobileTouchLayout.WHEEL_INNER : MobileTouchLayout.WHEEL_OUTER;
            wheelRect(wheel.x + (float) Math.cos(angle) * radius * wheel.unitX,
                    wheel.y - (float) Math.sin(angle) * radius * wheel.unitY, MobileTouchLayout.WHEEL_SLOT);
            canvas.drawRoundRect(scratch, 8 * density, 8 * density, paint);
        }
        wheelRect(wheel.x + MobileTouchLayout.WHEEL_KEY_X * wheel.unitX, wheel.y + MobileTouchLayout.WHEEL_KEY_Y * wheel.unitY,
                MobileTouchLayout.WHEEL_KEY);
        drawFace(canvas, scratch, editTarget == WHEEL_CONTROL, false);
        drawIcon(canvas, icons[MobileTouchLayout.MORE], face.centerX(), face.centerY(),
                Math.min(face.width(), face.height()) * .5f, SILVER_LIGHT);
        if (wheelHidden) {
            canvas.restoreToCount(save);
            drawHiddenBadge(canvas, new RectF(scratch));
        }
    }

    private void wheelRect(float x, float y, float size) {
        float halfX = size * wheel.unitX / 2, halfY = size * wheel.unitY / 2;
        scratch.set(x - halfX, y - halfY, x + halfX, y + halfY);
    }

    private void drawEditAction(Canvas canvas, RectF bounds, int labelId, boolean primary, boolean pressed) {
        drawFace(canvas, bounds, primary, pressed);
        String label = getContext().getString(labelId);
        text.setTypeface(medium);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(14 * density);
        float width = text.measureText(label);
        if (width > bounds.width() * .85f) text.setTextSize(text.getTextSize() * bounds.width() * .85f / width);
        text.setColor(SILVER_LIGHT);
        canvas.drawText(label, face.centerX(), face.centerY() - (text.ascent() + text.descent()) / 2, text);
    }

    /** Center and radius of a hold ring: around the finger, or around the Target key. */
    private float[] holdCenter(MobileTouchInput.Zone zone, float x, float y) {
        RectF target = buttons[MobileTouchLayout.TARGET];
        if (zone == MobileTouchInput.Zone.TARGET && !target.isEmpty()) {
            return new float[]{target.centerX(), target.centerY(), target.width() * .62f};
        }
        return new float[]{x, y, 34 * density};
    }

    private boolean isActive(int key) {
        switch (key) {
            case MobileTouchLayout.INSPECT: return input.isInspectMode();
            // An armed Shift lights its own key where there is one.
            case MobileTouchLayout.MORE: return nextModifier != null && !(shiftKeyShown() && nextModifier == XKeycode.KEY_SHIFT_L);
            case MobileTouchLayout.SHIFT: return nextModifier == XKeycode.KEY_SHIFT_L;
            case MobileTouchLayout.JUMP: return diving;
            default: return false;
        }
    }

    private void drawKey(Canvas canvas, int key) {
        RectF rect = buttons[key];
        boolean active = isActive(key), pressed = input.isPressed(ZONES[key]);
        drawFace(canvas, rect, active, pressed);
        Drawable icon = key == MobileTouchLayout.JUMP && diving ? dive : icons[key];
        String label = key == MobileTouchLayout.MORE && active ? modifierName() : labels[key];
        drawIconLabel(canvas, face, icon, label, active || pressed);
        if (key == MobileTouchLayout.TARGET) {
            // Holding Target selects a nearby corpse. Show that second action on the key.
            float r = rect.width() * .17f, cx = face.right - r * .55f, cy = face.top + r * .55f;
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(PANEL);
            canvas.drawCircle(cx, cy, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.2f * density);
            paint.setColor(ACTIVE_EDGE);
            canvas.drawCircle(cx, cy, r, paint);
            drawIcon(canvas, skull, cx, cy, r * 1.25f, SILVER_LIGHT);
        }
    }

    /** A raised key: dark lip, gradient face and outline. The face sinks onto the lip while pressed. */
    private void drawFace(Canvas canvas, RectF rect, boolean active, boolean pressed) {
        float corner = Math.min(12 * density, rect.width() * .24f), lip = 2.5f * density;
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(LIP);
        canvas.drawRoundRect(rect, corner, corner, paint);
        float shift = pressed ? lip : 0;
        face.set(rect.left, rect.top + shift, rect.right, rect.bottom - lip + shift);
        boolean blue = active || pressed;
        paint.setShader(new LinearGradient(0, face.top, 0, face.bottom, blue ? ACTIVE_TOP : KEY_TOP,
                blue ? ACTIVE_BOTTOM : KEY_BOTTOM, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(face, corner, corner, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.2f * density);
        paint.setColor(blue ? ACTIVE_EDGE : KEY_EDGE);
        canvas.drawRoundRect(face, corner, corner, paint);
    }

    private void drawIconLabel(Canvas canvas, RectF area, Drawable icon, String label, boolean active) {
        float size = layout.textSize;
        text.setTypeface(medium);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(size);
        float width = text.measureText(label);
        if (width > area.width() * .9f) text.setTextSize(size * area.width() * .9f / width);
        float iconSize = Math.min(area.width(), area.height()) * .42f, gap = area.height() * .05f;
        float top = area.centerY() - (iconSize + gap + text.getTextSize()) / 2;
        drawIcon(canvas, icon, area.centerX(), top + iconSize / 2, iconSize, active ? WHITE : SILVER_LIGHT);
        text.setColor(active ? WHITE : SILVER);
        canvas.drawText(label, area.centerX(), top + iconSize + gap - text.ascent() * .92f, text);
    }

    private void drawIcon(Canvas canvas, Drawable icon, float cx, float cy, float size, int tint) {
        icon.setBounds(Math.round(cx - size / 2), Math.round(cy - size / 2), Math.round(cx + size / 2), Math.round(cy + size / 2));
        if (tint != 0) icon.setTint(tint);
        icon.draw(canvas);
    }

    /** Play and Menus as one switch. The current mode is always the blue half. */
    private void drawSwitch(Canvas canvas) {
        RectF play = buttons[MobileTouchLayout.PLAY], menus = buttons[MobileTouchLayout.MENUS];
        scratch.set(Math.min(play.left, menus.left), Math.min(play.top, menus.top),
                Math.max(play.right, menus.right), Math.max(play.bottom, menus.bottom));
        drawFace(canvas, scratch, false, false);
        RectF outer = new RectF(face);
        boolean horizontal = menus.left >= play.right - 1;
        for (int key : new int[]{MobileTouchLayout.PLAY, MobileTouchLayout.MENUS}) {
            RectF segment = new RectF(buttons[key]);
            if (!segment.intersect(outer)) continue;
            boolean current = (key == MobileTouchLayout.MENUS) == input.isUiMode();
            boolean pressed = !current && input.isPressed(ZONES[key]);
            if (current || pressed) {
                float inset = 3 * density, corner = Math.min(10 * density, segment.width() * .22f);
                scratch.set(segment.left + inset, segment.top + inset, segment.right - inset, segment.bottom - inset);
                paint.setStyle(Paint.Style.FILL);
                paint.setShader(new LinearGradient(0, scratch.top, 0, scratch.bottom, ACTIVE_TOP, ACTIVE_BOTTOM, Shader.TileMode.CLAMP));
                if (pressed) paint.setAlpha(140);
                canvas.drawRoundRect(scratch, corner, corner, paint);
                paint.setShader(null);
                paint.setAlpha(255);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.2f * density);
                paint.setColor(ACTIVE_EDGE);
                canvas.drawRoundRect(scratch, corner, corner, paint);
            }
            drawIconLabel(canvas, segment, icons[key], labels[key], current);
        }
        // A hairline between the halves keeps them readable as two choices.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(density);
        paint.setColor(KEY_EDGE);
        if (horizontal) canvas.drawLine(menus.left, outer.top + outer.height() * .2f, menus.left, outer.bottom - outer.height() * .2f, paint);
        else canvas.drawLine(outer.left + outer.width() * .2f, menus.top, outer.right - outer.width() * .2f, menus.top, paint);
    }

    private void drawHandle(Canvas canvas) {
        RectF rect = buttons[MobileTouchLayout.HANDLE];
        drawFace(canvas, rect, false, input.isPressed(MobileTouchInput.Zone.HANDLE));
        float h = face.height(), icon = h * .7f;
        drawIcon(canvas, icons[MobileTouchLayout.HANDLE], face.left + h * .55f, face.centerY(), icon, 0);
        drawIcon(canvas, expand, face.right - h * .42f, face.centerY(), h * .42f, SILVER_LIGHT);
        text.setTypeface(medium);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(Math.min(13 * density, h * .34f));
        text.setColor(SILVER_LIGHT);
        float labelX = (face.left + h * .95f + face.right - h * .7f) / 2;
        canvas.drawText(labels[MobileTouchLayout.HANDLE], labelX, face.centerY() - (text.ascent() + text.descent()) / 2, text);
    }

    private void drawStick(Canvas canvas) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x59091628);
        canvas.drawCircle(stickX, stickY, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * density);
        paint.setColor(input.isAutoRunning() ? BLUE_LIGHT : 0xB38CC4F7);
        canvas.drawCircle(stickX, stickY, radius, paint);
        // Small arrows at the four edges, like the controller overlay's D-pad.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x80EFF4F8);
        float tip = radius * .9f, base = radius * .76f, half = radius * .08f;
        for (int i = 0; i < 4; i++) {
            float dx = i == 1 ? 1 : i == 3 ? -1 : 0, dy = i == 0 ? -1 : i == 2 ? 1 : 0;
            path.reset();
            path.moveTo(stickX + dx * tip, stickY + dy * tip);
            path.lineTo(stickX + dx * base - dy * half, stickY + dy * base + dx * half);
            path.lineTo(stickX + dx * base + dy * half, stickY + dy * base - dx * half);
            path.close();
            canvas.drawPath(path, paint);
        }
        if (input.isRunLockShown()) {
            // Slide up to the runner until it turns blue, then release to keep running.
            float cx = stickX, cy = stickY - radius * input.getRunLockOffset(), r = radius * MobileTouchInput.RUN_LOCK_RADIUS;
            boolean armed = input.isRunLockArmed();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * density);
            paint.setColor(0x998CC4F7);
            paint.setPathEffect(new DashPathEffect(new float[]{4 * density, 4 * density}, 0));
            canvas.drawLine(cx, stickY - radius, cx, cy + r, paint);
            paint.setPathEffect(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(armed ? new LinearGradient(0, cy - r, 0, cy + r, ACTIVE_TOP, ACTIVE_BOTTOM, Shader.TileMode.CLAMP) : null);
            if (!armed) paint.setColor(PANEL);
            canvas.drawCircle(cx, cy, r, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(ACTIVE_EDGE);
            canvas.drawCircle(cx, cy, r, paint);
            drawIcon(canvas, runner, cx, cy, r * 1.15f, WHITE);
        }
        paint.setStyle(Paint.Style.FILL);
        float knob = radius * .38f;
        paint.setShader(new LinearGradient(0, knobY - knob, 0, knobY + knob, ACTIVE_TOP, ACTIVE_BOTTOM, Shader.TileMode.CLAMP));
        canvas.drawCircle(knobX, knobY, knob, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f * density);
        paint.setColor(ACTIVE_EDGE);
        canvas.drawCircle(knobX, knobY, knob, paint);
        if (input.isAutoRunning()) drawIcon(canvas, runner, knobX, knobY, knob * 1.1f, WHITE);
    }

    /**
     * Menus turn the whole game into a pointer surface. A small badge beside the toolbar marks
     * that state: left of a toolbar row, or under a toolbar column, where Menus has no thumb keys.
     * It is drawn only. Touches on it reach the game like any other spot.
     */
    private void drawModeBadge(Canvas canvas) {
        boolean inspect = input.isInspectMode();
        int key = inspect ? MobileTouchLayout.INSPECT : MobileTouchLayout.MENUS;
        String label = labels[key];
        float h = Math.min(30 * density, layout.side * .62f), pad = h * .38f, iconSize = h * .58f;
        text.setTypeface(medium);
        text.setTextAlign(Paint.Align.LEFT);
        text.setTextSize(h * .46f);
        float w = pad * 2.4f + iconSize + text.measureText(label);
        MobileTouchLayout.Bounds toolbar = layout.toolbar, shift = layout.buttons[MobileTouchLayout.SHIFT];
        // Leave room for a Shift key that is still in its own place.
        boolean beside = shiftKeyShown() && positions[MobileTouchLayout.SHIFT] == null;
        float left, top;
        if (layout.column) {
            left = toolbar.right - w;
            top = (beside && shift.top >= toolbar.bottom ? Math.max(toolbar.bottom, shift.bottom) : toolbar.bottom)
                    + layout.side * MobileTouchLayout.GAP;
        } else {
            left = (beside ? shift.left : toolbar.left) - layout.side * MobileTouchLayout.GAP - w;
            top = (toolbar.top + toolbar.bottom - h) / 2;
        }
        left = Math.max(insetLeft + 4 * density, left);
        scratch.set(left, top, left + w, top + h);
        int accent = inspect ? SILVER_LIGHT : BLUE_LIGHT;
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(PANEL);
        canvas.drawRoundRect(scratch, h / 2, h / 2, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f * density);
        paint.setColor(accent);
        canvas.drawRoundRect(scratch, h / 2, h / 2, paint);
        drawIcon(canvas, icons[key], left + pad + iconSize / 2, scratch.centerY(), iconSize, accent);
        text.setColor(SILVER_LIGHT);
        canvas.drawText(label, left + pad * 1.4f + iconSize, scratch.centerY() - (text.ascent() + text.descent()) / 2, text);
    }

    private void drawBanner(Canvas canvas, long age) {
        float alpha = Math.min(1, Math.min(age / 150f, (BANNER_MS - age) / 400f));
        MobileTouchLayout.Bounds viewport = viewport();
        float titleSize = 15 * density, hintSize = 12.5f * density, iconSize = 24 * density, pad = 12 * density;
        text.setTextAlign(Paint.Align.LEFT);
        text.setTypeface(bold);
        text.setTextSize(titleSize);
        float titleWidth = text.measureText(bannerTitle);
        text.setTypeface(medium);
        text.setTextSize(hintSize);
        float maxText = viewport.width() * .82f - iconSize - 3 * pad;
        float hintWidth = bannerHint == null ? 0 : text.measureText(bannerHint);
        if (hintWidth > maxText) { hintSize *= maxText / hintWidth; hintWidth = maxText; }
        float width = 3 * pad + iconSize + Math.max(titleWidth, hintWidth);
        float height = pad * 1.6f + titleSize + (bannerHint == null ? 0 : hintSize * 1.35f);
        // Over the world while playing. In Menus, over the unused action bars so windows stay readable.
        float cx = viewport.left + viewport.width() / 2, top = input.isUiMode()
                ? Math.min(viewport.bottom, getHeight() - insetBottom) - height - 14 * density
                : viewport.top + viewport.height() * .27f;
        scratch.set(cx - width / 2, top, cx + width / 2, top + height);
        int a = (int)(255 * alpha);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(PANEL);
        paint.setAlpha((int)(0xF2 * alpha));
        canvas.drawRoundRect(scratch, 14 * density, 14 * density, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f * density);
        paint.setColor(ACTIVE_EDGE);
        paint.setAlpha(a);
        canvas.drawRoundRect(scratch, 14 * density, 14 * density, paint);
        paint.setAlpha(255);
        if (bannerIcon != null) {
            bannerIcon.setAlpha(a);
            drawIcon(canvas, bannerIcon, scratch.left + pad + iconSize / 2, scratch.centerY(), iconSize,
                    bannerIcon == icons[MobileTouchLayout.HANDLE] ? 0 : SILVER_LIGHT);
            bannerIcon.setAlpha(255);
        }
        float x = scratch.left + 2 * pad + iconSize, y = scratch.top + pad * .8f;
        text.setTypeface(bold);
        text.setTextSize(titleSize);
        text.setColor(WHITE);
        text.setAlpha(a);
        canvas.drawText(bannerTitle, x, y - text.ascent(), text);
        if (bannerHint != null) {
            text.setTypeface(medium);
            text.setTextSize(hintSize);
            text.setColor(SILVER);
            text.setAlpha(a);
            canvas.drawText(bannerHint, x, y + titleSize * 1.15f - text.ascent(), text);
        }
        text.setAlpha(255);
    }

    /** First use, or Menu, Touch guide: outline every control and say what it does. */
    private void drawGuide(Canvas canvas) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xB8071C39);
        canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
        boolean menus = input.isUiMode();
        if (menus) drawModeBadge(canvas);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * density);
        paint.setColor(BLUE_LIGHT);
        for (int i = 0; i < buttons.length; i++) {
            if (buttons[i].isEmpty() || i == MobileTouchLayout.HANDLE) continue;
            scratch.set(buttons[i]);
            scratch.inset(-3 * density, -3 * density);
            canvas.drawRoundRect(scratch, 12 * density, 12 * density, paint);
        }
        for (int i = 0; i < buttons.length; i++) {
            if (buttons[i].isEmpty() || i == MobileTouchLayout.MENUS || i == MobileTouchLayout.HANDLE) continue;
            if (i == MobileTouchLayout.PLAY) drawSwitch(canvas);
            else drawKey(canvas, i);
        }
        if (!menus) {
            MobileTouchLayout.Bounds viewport = viewport();
            float[][] rects = MobileTouchInput.cameraRects(viewport.width(), viewport.height());
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * density);
            paint.setColor(SILVER_LIGHT);
            paint.setPathEffect(new DashPathEffect(new float[]{8 * density, 6 * density}, 0));
            for (float[] rect : rects) {
                scratch.set(viewport.left + rect[0] * viewport.width(), viewport.top + rect[1] * viewport.height(),
                        viewport.left + rect[2] * viewport.width(), viewport.top + rect[3] * viewport.height());
                canvas.drawRoundRect(scratch, 10 * density, 10 * density, paint);
            }
            paint.setPathEffect(null);
            float[] first = rects[0];
            pill(canvas, getContext().getString(R.string.wehavephones_touch_guide_camera),
                    viewport.left + (first[0] + first[2]) / 2 * viewport.width(),
                    viewport.top + (first[1] + first[3]) / 2 * viewport.height(), 0, 0);
            drawStick(canvas);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * density);
            paint.setColor(BLUE_LIGHT);
            float reach = stickReach(false), rightReach = stickReach(true);
            path.rewind();
            path.arcTo(homeX - reach, homeY - reach, homeX + reach, homeY + reach, 90, 180, true);
            path.arcTo(homeX - rightReach, homeY - reach, homeX + rightReach, homeY + reach, 270, 180, false);
            path.close();
            canvas.drawPath(path, paint);
            pill(canvas, getContext().getString(R.string.wehavephones_touch_guide_stick), homeX, homeY - reach - 8 * density, 0, 1);
            String[] thumbs = {getContext().getString(R.string.wehavephones_touch_guide_target),
                    getContext().getString(R.string.wehavephones_touch_guide_use), getContext().getString(R.string.wehavephones_touch_guide_jump)};
            for (int i = 0; i < 3; i++) {
                RectF key = buttons[MobileTouchLayout.TARGET + i];
                if (!key.isEmpty()) pill(canvas, thumbs[i], key.left - 10 * density, key.centerY(), 1, 0);
            }
        }
        String[] legend = menus
                ? new String[]{getContext().getString(R.string.wehavephones_touch_guide_menus_switch),
                        getContext().getString(R.string.wehavephones_touch_guide_keyboard),
                        getContext().getString(R.string.wehavephones_touch_guide_inspect),
                        getContext().getString(R.string.wehavephones_touch_guide_more),
                        getContext().getString(R.string.wehavephones_touch_guide_escape)}
                : new String[]{getContext().getString(R.string.wehavephones_touch_guide_play_switch),
                        getContext().getString(R.string.wehavephones_touch_guide_more),
                        getContext().getString(R.string.wehavephones_touch_guide_bags),
                        getContext().getString(R.string.wehavephones_touch_guide_escape)};
        // Toolbar notes stack beside the toolbar: below a top row, or left of a rail column.
        MobileTouchLayout.Bounds toolbar = layout.toolbar;
        float line = 30 * density;
        for (int i = 0; i < legend.length; i++) {
            if (layout.column) pill(canvas, legend[i], toolbar.left - 10 * density, toolbar.top + line * (i + .5f), 1, 0);
            else pill(canvas, legend[i], toolbar.right, toolbar.bottom + 10 * density + line * i, 1, -1);
        }
        MobileTouchLayout.Bounds viewport = viewport();
        String taps = getContext().getString(menus ? R.string.wehavephones_touch_guide_menus_taps : R.string.wehavephones_touch_guide_play_taps);
        float cx = viewport.left + viewport.width() / 2;
        pill(canvas, taps, cx, viewport.top + viewport.height() * (menus ? .5f : .8f), 0, 0);
        pill(canvas, getContext().getString(R.string.wehavephones_touch_guide_dismiss), cx, getHeight() - insetBottom - 12 * density, 0, 1);
    }

    /**
     * A label pill. {@code alignX}: 0 centers on x, 1 ends at x. {@code alignY}: 0 centers on y,
     * 1 ends at y, -1 starts at y. Pills are clamped inside the safe area.
     */
    private void pill(Canvas canvas, String label, float x, float y, int alignX, int alignY) {
        float size = 12.5f * density, padX = 10 * density, padY = 6 * density;
        text.setTypeface(medium);
        text.setTextSize(size);
        text.setTextAlign(Paint.Align.LEFT);
        float maxWidth = getWidth() * .6f, width = text.measureText(label);
        if (width > maxWidth) { text.setTextSize(size * maxWidth / width); width = maxWidth; }
        float w = width + 2 * padX, h = text.getTextSize() + 2 * padY;
        float left = alignX == 0 ? x - w / 2 : x - w;
        float top = alignY == 0 ? y - h / 2 : alignY == 1 ? y - h : y;
        left = Math.max(insetLeft + 4 * density, Math.min(getWidth() - insetRight - 4 * density - w, left));
        top = Math.max(insetTop + 4 * density, Math.min(getHeight() - insetBottom - 4 * density - h, top));
        scratch.set(left, top, left + w, top + h);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(PANEL);
        canvas.drawRoundRect(scratch, h / 2, h / 2, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.2f * density);
        paint.setColor(ACTIVE_EDGE);
        canvas.drawRoundRect(scratch, h / 2, h / 2, paint);
        text.setColor(SILVER_LIGHT);
        canvas.drawText(label, left + padX, top + padY - text.ascent() * .95f, text);
    }

    private void banner(Drawable icon, String title, String hint) {
        if (hint != null && !sessionHints.add(hint)) return;
        bannerIcon = icon;
        bannerTitle = title;
        bannerHint = hint;
        bannerAt = SystemClock.uptimeMillis();
        invalidate();
    }

    private void modeBanner() {
        if (input.isInspectMode()) banner(icons[MobileTouchLayout.INSPECT], labels[MobileTouchLayout.INSPECT],
                getContext().getString(R.string.wehavephones_touch_inspect_hint));
        else if (input.isUiMode()) banner(icons[MobileTouchLayout.MENUS], labels[MobileTouchLayout.MENUS],
                getContext().getString(R.string.wehavephones_touch_menus_hint));
        else banner(icons[MobileTouchLayout.PLAY], labels[MobileTouchLayout.PLAY],
                getContext().getString(R.string.wehavephones_touch_play_hint));
    }

    private void maybeShowGuide() {
        String mode = input.isUiMode() ? "menus" : "play";
        if (toolbarCollapsed || WeHavePhonesConfig.isMobileTouchGuideSeen(getContext(), mode)) return;
        WeHavePhonesConfig.setMobileTouchGuideSeen(getContext(), mode);
        showGuide();
    }

    private void showGuide() {
        cancelTouches();
        bannerAt = -BANNER_MS;
        guide = true;
        invalidate();
        writeTestLayout();
    }

    @Override public void key(MobileTouchInput.Key key, boolean down) {
        switch (key) {
            case MORE:
                if (!down) post(this::showMenu);
                return;
            case SHIFT:
                if (!down) post(this::toggleShift);
                return;
            case PLAY:
            case MENUS:
            case HANDLE:
            case KEYBOARD:
            case INSPECT:
                if (!down) post(() -> {
                    if (key == MobileTouchInput.Key.HANDLE) {
                        // Most players open the controls to play. Menus is one tap away on the switch.
                        setWindows(false);
                    } else if (key == MobileTouchInput.Key.PLAY) {
                        if (input.isUiMode()) setWindows(false);
                        else modeBanner();
                    } else if (key == MobileTouchInput.Key.MENUS) {
                        if (!input.isUiMode() || input.isInspectMode()) setWindows(true);
                        else modeBanner();
                    } else if (key == MobileTouchInput.Key.KEYBOARD) showKeyboard();
                    else setInspect(!input.isInspectMode());
                });
                return;
            case CORPSE:
                if (down) {
                    RectF target = buttons[MobileTouchLayout.TARGET];
                    pulse(target.centerX(), target.centerY());
                }
                break;
            case RING_NEXT:
            case RING_PREV:
                // Session bindings from the touch addon: Shift-F10 and Shift-F11 click its secure ring buttons.
                if (down) {
                    chord(XKeycode.KEY_SHIFT_L, key == MobileTouchInput.Key.RING_NEXT ? XKeycode.KEY_F10 : XKeycode.KEY_F11);
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                }
                return;
            case AUTORUN:
                // Tapping the stick sends the same key to stop, which needs no banner.
                if (!down) post(() -> {
                    if (input.isAutoRunning()) banner(runner, getContext().getString(R.string.wehavephones_touch_auto_run),
                            getContext().getString(R.string.wehavephones_touch_auto_run_hint));
                });
                break;
            default:
                break;
        }
        XKeycode code;
        switch (key) {
            case FORWARD: code = XKeycode.KEY_W; break;
            case BACK: code = XKeycode.KEY_S; break;
            case LEFT: code = XKeycode.KEY_A; break;
            case RIGHT: code = XKeycode.KEY_D; break;
            case JUMP: code = diving ? XKeycode.KEY_F11 : XKeycode.KEY_SPACE; break;
            case TARGET: code = XKeycode.KEY_TAB; break;
            case CORPSE: code = XKeycode.KEY_F10; break;
            case INTERACT: code = XKeycode.KEY_F; break;
            case BAGS: code = XKeycode.KEY_B; break;
            case MAP: code = XKeycode.KEY_M; break;
            case BAR: code = XKeycode.KEY_N; break;
            case AUTORUN: code = XKeycode.KEY_R; break;
            default: code = XKeycode.KEY_ESC;
        }
        if (down) xServer.injectKeyPress(code);
        else xServer.injectKeyRelease(code);
        // Use also loots corpses. Use, Map and Bags keep the current mode so
        // movement and camera controls stay available with those windows open.
    }

    @Override public void click(float x, float y) {
        if (!position(x, y)) return;
        rippleX = x;
        rippleY = y;
        rippleAt = SystemClock.uptimeMillis();
        pressModifier();
        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_LEFT);
        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
        releaseModifier();
    }

    private boolean position(float x, float y) {
        int[] guest = guestPoint(x, y);
        if (guest == null) return false;
        xServer.injectPointerMove(guest[0], guest[1]);
        pointerPlacedAt = SystemClock.uptimeMillis();
        return true;
    }

    /** Where a touch lands on the game's screen, or null outside it. */
    private int[] guestPoint(float x, float y) {
        MobileTouchLayout.Bounds viewport = viewport();
        if (!viewport.contains(x, y)) return null;
        int guestX = Math.min(xServer.screenInfo.width - 1,
                (int)((x - viewport.left) * xServer.screenInfo.width / viewport.width()));
        int guestY = Math.min(xServer.screenInfo.height - 1,
                (int)((y - viewport.top) * xServer.screenInfo.height / viewport.height()) + gesturePan);
        if (guestX < 0 || guestY < 0 || guestX >= xServer.screenInfo.width || guestY >= xServer.screenInfo.height) return null;
        return new int[] {guestX, guestY};
    }

    private MobileTouchLayout.Bounds viewport() {
        boolean fullscreen = xServer.getRenderer() != null && xServer.getRenderer().isFullscreen();
        return MobileTouchLayout.viewport(Math.max(1, getWidth()), Math.max(1, getHeight()), xServer.screenInfo.width,
                xServer.screenInfo.height, fullscreen);
    }

    @Override public void hover(float x, float y) {
        if (dragPressPending) {
            dragX = x;
            dragY = y;
            return;
        }
        if (draggedTo != null) moveDrag(x, y);
        else position(x, y);
    }

    /**
     * Moves the pointer by as much as the finger moved. That is the finger's own spot while
     * windows, items and sliders are dragged. A drag in the world turns the camera, and when it
     * comes near an edge WoW moves the pointer to the middle and goes on from there. Placing it
     * under the finger again would then add that whole distance to every small move.
     */
    private void moveDrag(float x, float y) {
        int[] guest = guestPoint(x, y);
        if (guest == null) return;
        int moveX = guest[0] - draggedTo[0], moveY = guest[1] - draggedTo[1];
        draggedTo = guest;
        if (moveX != 0 || moveY != 0) xServer.injectPointerMoveDelta(moveX, moveY);
        pointerPlacedAt = SystemClock.uptimeMillis();
    }

    @Override public void contextClick(float x, float y) {
        if (!position(x, y)) return;
        pulse(x, y);
        pressModifier();
        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT);
        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT);
        releaseModifier();
    }

    private void pulse(float x, float y) {
        pulseX = x;
        pulseY = y;
        pulseAt = SystemClock.uptimeMillis();
        postInvalidateOnAnimation();
    }

    /**
     * WoW starts a left-drag camera turn at the pointer position it read before the press. A
     * press in the same instant as the move to the drag's start would anchor the turn where an
     * earlier tap left the pointer, and every later move would then swing the camera by that
     * whole distance. The press waits a moment at the start, and moves wait for the press.
     */
    @Override public void drag(float x, float y, boolean down) {
        if (down) {
            if (!position(x, y)) return;
            dragPressPending = true;
            dragX = x;
            dragY = y;
            postDelayed(pressDrag, DRAG_PRESS_MS);
            return;
        }
        if (dragPressPending) {
            removeCallbacks(pressDrag);
            pressDrag();
        }
        if (draggedTo != null) moveDrag(x, y);
        draggedTo = null;
        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
        releaseModifier();
    }

    private final Runnable pressDrag = this::pressDrag;

    private void pressDrag() {
        if (!dragPressPending) return;
        dragPressPending = false;
        pressModifier();
        draggedTo = new int[] {xServer.pointer.getX(), xServer.pointer.getY()};
        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_LEFT);
        moveDrag(dragX, dragY);
    }

    @Override public void scroll(float x, float y, int clicks) {
        // WoW sends a wheel click to whatever it last saw under the pointer, and zooms the camera
        // when that is the world. A scroll stays where it began, so fingers that drift off chat
        // keep scrolling it. A new scroll moves the pointer and clicks at once, so let WoW see
        // the new spot first.
        long now = SystemClock.uptimeMillis();
        if (!scrollAnchored) {
            scrollAnchored = true;
            scrollX = x;
            scrollY = y;
            scrollReadyAt = now + SCROLL_SETTLE_MS;
        }
        if (!position(scrollX, scrollY)) return;
        Pointer.Button button = clicks > 0 ? Pointer.Button.BUTTON_SCROLL_UP : Pointer.Button.BUTTON_SCROLL_DOWN;
        int count = Math.abs(clicks);
        Runnable send = () -> {
            for (int i = 0; i < count; i++) {
                xServer.injectPointerButtonPress(button);
                xServer.injectPointerButtonRelease(button);
            }
        };
        if (now < scrollReadyAt) postDelayed(send, scrollReadyAt - now);
        else send.run();
    }

    private void tap(XKeycode code) {
        xServer.injectKeyPress(code);
        xServer.injectKeyRelease(code);
    }

    /** Session-only override bindings from the touch addon. Function keys with Ctrl or Shift, never Alt. */
    private void chord(XKeycode modifier, XKeycode key) {
        xServer.injectKeyPress(modifier);
        tap(key);
        xServer.injectKeyRelease(modifier);
    }

    private void chord(XKeycode first, XKeycode second, XKeycode key) {
        xServer.injectKeyPress(first);
        xServer.injectKeyPress(second);
        tap(key);
        xServer.injectKeyRelease(second);
        xServer.injectKeyRelease(first);
    }

    private void showMenu() {
        if (activity.isFinishing() || !activity.hasWindowFocus()) return;
        cancelTouches();
        guide = false;
        // Surface windows while playing, and typing and item modifiers while using windows.
        menu.show(input.isUiMode() ? MobileTouchMenu.Category.TYPING : MobileTouchMenu.Category.WINDOWS);
    }

    @Override public void run(MobileTouchMenu.Action action) {
        // Let the game window regain focus before the bindings arrive.
        postDelayed(() -> runAction(action), 180);
    }

    @Override public boolean isActive(MobileTouchMenu.Action action) {
        switch (action) {
            case SIZE_75: case SIZE_90: case SIZE_110: case SIZE_125: case SIZE_150: case SIZE_175:
                return WeHavePhonesConfig.getMobileTouchScale(getContext()) == action.arg / 100f;
            case WHEEL: return WeHavePhonesConfig.isMobileTouchWheel(getContext());
            case FLOATING_STICK: return WeHavePhonesConfig.isMobileTouchFloatingStick(getContext());
            case WIDE_STICK: return WeHavePhonesConfig.isMobileTouchWideStick(getContext());
            case SHIFT_KEY: return WeHavePhonesConfig.isMobileTouchShiftKey(getContext());
            case HAPTICS: return WeHavePhonesConfig.isMobileTouchHaptics(getContext());
            case EXTRA_BAR: return WeHavePhonesConfig.isMobileTouchExtraBar(getContext());
            case DIVE: return diving;
            case SHIFT: return nextModifier == XKeycode.KEY_SHIFT_L;
            case CTRL: return nextModifier == XKeycode.KEY_CTRL_L;
            case ALT: return nextModifier == XKeycode.KEY_ALT_L;
            case INSPECT: return input.isInspectMode();
            case AUTO_RUN: return input.isAutoRunning();
            default: return false;
        }
    }

    @Override public boolean isAvailable(MobileTouchMenu.Action action) {
        // Only a floating stick has an area to choose.
        if (action == MobileTouchMenu.Action.WIDE_STICK) return WeHavePhonesConfig.isMobileTouchFloatingStick(getContext());
        // The extra action bar sits beside the wheel and goes with it.
        return action != MobileTouchMenu.Action.EXTRA_BAR || WeHavePhonesConfig.isMobileTouchWheel(getContext());
    }

    @Override public boolean isShown(MobileTouchMenu.Action action) {
        return action != MobileTouchMenu.Action.LEGACY || forever;
    }

    @Override public String modeName() {
        return labels[input.isInspectMode() ? MobileTouchLayout.INSPECT : input.isUiMode() ? MobileTouchLayout.MENUS : MobileTouchLayout.PLAY];
    }

    private void runAction(MobileTouchMenu.Action action) {
        XKeycode ctrl = XKeycode.KEY_CTRL_L, shift = XKeycode.KEY_SHIFT_L, alt = XKeycode.KEY_ALT_L;
        switch (action) {
            case CHARACTER: chord(ctrl, shift, XKeycode.KEY_F1); setWindows(true); break;
            case SPELLBOOK: chord(ctrl, shift, XKeycode.KEY_F2); setWindows(true); break;
            case TALENTS: chord(ctrl, shift, XKeycode.KEY_F3); setWindows(true); break;
            case LEGACY: chord(ctrl, shift, XKeycode.KEY_UP); setWindows(true); break;
            case QUESTS: chord(ctrl, shift, XKeycode.KEY_F4); setWindows(true); break;
            case SOCIAL: chord(ctrl, shift, XKeycode.KEY_F5); setWindows(true); break;
            case GUILD: chord(ctrl, shift, XKeycode.KEY_HOME); setWindows(true); break;
            case SKILLS: chord(ctrl, shift, XKeycode.KEY_F6); setWindows(true); break;
            case REPUTATION: chord(ctrl, shift, XKeycode.KEY_F7); setWindows(true); break;
            case HONOR: chord(ctrl, shift, XKeycode.KEY_F8); setWindows(true); break;
            case GROUP_FINDER: chord(ctrl, shift, XKeycode.KEY_INSERT); setWindows(true); break;
            case PET_SPELLS: chord(ctrl, shift, XKeycode.KEY_F9); setWindows(true); break;
            case GAME_MENU: chord(ctrl, shift, XKeycode.KEY_F10); setWindows(true); break;
            case MACROS: chord(shift, XKeycode.KEY_F1); setWindows(true); break;
            case HELP: chord(shift, XKeycode.KEY_F2); setWindows(true); break;
            case MAP: tap(XKeycode.KEY_M); break;
            case BAGS: tap(XKeycode.KEY_B); break;
            case SELF: tap(XKeycode.KEY_F1); break;
            case PARTY1: tap(XKeycode.KEY_F2); break;
            case PARTY2: tap(XKeycode.KEY_F3); break;
            case PARTY3: tap(XKeycode.KEY_F4); break;
            case PARTY4: tap(XKeycode.KEY_F5); break;
            case FRIEND: tap(XKeycode.KEY_F6); break;
            case ASSIST: tap(XKeycode.KEY_G); break;
            case PREVIOUS:
                xServer.injectKeyPress(shift);
                tap(XKeycode.KEY_TAB);
                xServer.injectKeyRelease(shift);
                break;
            case CORPSE: tap(XKeycode.KEY_F10); break;
            case NAMEPLATES: chord(shift, XKeycode.KEY_F7); break;
            case AUTO_RUN:
                tap(XKeycode.KEY_R);
                input.toggleAutoRun();
                if (input.isAutoRunning()) banner(runner, getContext().getString(R.string.wehavephones_touch_auto_run),
                        getContext().getString(R.string.wehavephones_touch_auto_run_hint));
                break;
            case FOLLOW: chord(ctrl, shift, XKeycode.KEY_F11); break;
            case WALK: tap(XKeycode.KEY_F7); break;
            case SIT: tap(XKeycode.KEY_X); break;
            case DIVE:
                diving = !diving;
                refreshLayout();
                if (diving) banner(dive, labels[MobileTouchLayout.JUMP], getContext().getString(R.string.wehavephones_touch_dive_hint));
                else banner(icons[MobileTouchLayout.JUMP], labels[MobileTouchLayout.JUMP], getContext().getString(R.string.wehavephones_touch_jump_hint));
                break;
            case CHAT: parkPointerForChat(); tap(XKeycode.KEY_ENTER); postDelayed(this::showKeyboard, 150); break;
            case REPLY: parkPointerForChat(); chord(ctrl, shift, XKeycode.KEY_F12); postDelayed(this::showKeyboard, 150); break;
            case KEYBOARD: showKeyboard(); break;
            case INSPECT: setInspect(!input.isInspectMode()); break;
            case SHIFT: armModifier(shift); break;
            case CTRL: armModifier(ctrl); break;
            case ALT: armModifier(alt); break;
            case NO_MODIFIER:
                nextModifier = null;
                banner(icons[MobileTouchLayout.MORE], getContext().getString(R.string.wehavephones_touch_modifier_cleared), null);
                break;
            // Each size has its own chord, matching the hidden buttons in the touch addon.
            // Ctrl-F9 and Ctrl-F10 are stance keys no class has. Shift-F10 and F11 change wheel rings.
            case SIZE_75: setScale(.75f, ctrl, XKeycode.KEY_F9); break;
            case SIZE_90: setScale(.9f, ctrl, XKeycode.KEY_F10); break;
            case SIZE_110: setScale(1.1f, shift, XKeycode.KEY_F12); break;
            case SIZE_125: setScale(1.25f, shift, XKeycode.KEY_F4); break;
            case SIZE_150: setScale(1.5f, shift, XKeycode.KEY_F5); break;
            case SIZE_175: setScale(1.75f, shift, XKeycode.KEY_F6); break;
            case MOVE:
                if (getVisibility() != VISIBLE || toolbarCollapsed) break;
                cancelTouches();
                guide = false;
                bannerAt = -BANNER_MS;
                editing = true;
                refreshLayout();
                break;
            case GUIDE: showGuide(); break;
            case HIDE:
                setWindows(true);
                nextModifier = null;
                toolbarCollapsed = true;
                refreshLayout();
                banner(icons[MobileTouchLayout.HANDLE], labels[MobileTouchLayout.HANDLE],
                        getContext().getString(R.string.wehavephones_touch_handle_hint));
                break;
            case UNDO: chord(shift, XKeycode.KEY_F3); break;
            case PAGE: tap(XKeycode.KEY_N); break;
            case WHEEL: setWheel(!WeHavePhonesConfig.isMobileTouchWheel(getContext()), true); break;
            case EXTRA_BAR: {
                if (!WeHavePhonesConfig.isMobileTouchWheel(getContext())) break;
                boolean extraBar = !WeHavePhonesConfig.isMobileTouchExtraBar(getContext());
                WeHavePhonesConfig.setMobileTouchExtraBar(getContext(), extraBar);
                // Ctrl-Shift-Page Up shows the bar and Page Down hides it, after combat if needed.
                chord(XKeycode.KEY_CTRL_L, XKeycode.KEY_SHIFT_L, extraBar ? XKeycode.KEY_PRIOR : XKeycode.KEY_NEXT);
                banner(activity.getDrawable(R.drawable.wehavephones_touch_ic_rows).mutate(),
                        getContext().getString(extraBar ? R.string.wehavephones_touch_extra_bar_on
                                : R.string.wehavephones_touch_extra_bar_off),
                        extraBar ? getContext().getString(R.string.wehavephones_touch_extra_bar_hint) : null);
                break;
            }
            case FLOATING_STICK: {
                boolean floating = !WeHavePhonesConfig.isMobileTouchFloatingStick(getContext());
                WeHavePhonesConfig.setMobileTouchFloatingStick(getContext(), floating);
                banner(activity.getDrawable(R.drawable.wehavephones_touch_ic_joystick).mutate(),
                        getContext().getString(floating ? R.string.wehavephones_touch_floating_stick_on
                                : R.string.wehavephones_touch_floating_stick_off),
                        floating ? getContext().getString(R.string.wehavephones_touch_floating_stick_hint) : null);
                break;
            }
            case WIDE_STICK: {
                if (!WeHavePhonesConfig.isMobileTouchFloatingStick(getContext())) break;
                boolean wide = !WeHavePhonesConfig.isMobileTouchWideStick(getContext());
                WeHavePhonesConfig.setMobileTouchWideStick(getContext(), wide);
                stickAreaAt = SystemClock.uptimeMillis();
                banner(activity.getDrawable(R.drawable.wehavephones_touch_ic_joystick).mutate(),
                        getContext().getString(wide ? R.string.wehavephones_touch_wide_stick_on
                                : R.string.wehavephones_touch_wide_stick_off),
                        getContext().getString(wide ? R.string.wehavephones_touch_wide_stick_on_hint
                                : R.string.wehavephones_touch_wide_stick_off_hint));
                break;
            }
            case SHIFT_KEY: {
                boolean shown = !WeHavePhonesConfig.isMobileTouchShiftKey(getContext());
                setShiftKey(shown);
                refreshLayout();
                banner(icons[MobileTouchLayout.SHIFT],
                        getContext().getString(shown ? R.string.wehavephones_touch_shift_key_on : R.string.wehavephones_touch_shift_key_off),
                        shown ? getContext().getString(R.string.wehavephones_touch_shift_key_hint) : null);
                break;
            }
            case HAPTICS: {
                boolean haptics = !WeHavePhonesConfig.isMobileTouchHaptics(getContext());
                WeHavePhonesConfig.setMobileTouchHaptics(getContext(), haptics);
                setHapticFeedbackEnabled(haptics);
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                banner(activity.getDrawable(R.drawable.wehavephones_touch_ic_vibrate).mutate(),
                        getContext().getString(haptics ? R.string.wehavephones_touch_haptics_on
                                : R.string.wehavephones_touch_haptics_off), null);
                break;
            }
        }
        invalidate();
    }

    private void setWheel(boolean wheel, boolean announce) {
        WeHavePhonesConfig.setMobileTouchWheel(getContext(), wheel);
        // Ctrl-F11 shows the wheel and Ctrl-F12 returns the stock grid, after combat if needed.
        chord(XKeycode.KEY_CTRL_L, wheel ? XKeycode.KEY_F11 : XKeycode.KEY_F12);
        if (!announce) return;
        banner(activity.getDrawable(R.drawable.wehavephones_touch_ic_squares_four).mutate(),
                getContext().getString(wheel ? R.string.wehavephones_touch_wheel_on : R.string.wehavephones_touch_wheel_off),
                wheel ? getContext().getString(R.string.wehavephones_touch_wheel_hint) : null);
    }

    /**
     * The renderer pans the game to keep the pointer above the keyboard. The touch addon raises
     * the chat box to the upper part of the game, so a pointer there leaves the game unpanned.
     */
    private void parkPointerForChat() {
        xServer.injectPointerMove(xServer.screenInfo.width / 2, xServer.screenInfo.height / 5);
    }

    /**
     * WoW gave one of its text fields focus. Without a tap just before it, WoW opened chat
     * itself, for example with Enter or a whisper reply. After a tap the pointer marks where the
     * field was, but the touch addon raises a tapped chat input below the toolbar, so that spot
     * must not pan the game either. A later touch pans as usual.
     */
    public void onGameTextField() {
        if (getVisibility() != VISIBLE) return;
        if (SystemClock.uptimeMillis() - pointerPlacedAt < TAPPED_FIELD_MS) {
            if (xServer.getRenderer() != null) xServer.getRenderer().holdKeyboardPan();
            return;
        }
        setWindows(true);
        parkPointerForChat();
    }

    /** Chat opened inside WoW needs the same keyboard position as the touch menu. */
    public void onTextFocus(String boxName) {
        if (getVisibility() != VISIBLE || boxName == null
                || !boxName.matches("ChatFrame[0-9]+EditBox")) return;
        setWindows(true);
        parkPointerForChat();
    }

    private void setScale(float scale, XKeycode modifier, XKeycode key) {
        WeHavePhonesConfig.setMobileTouchScale(getContext(), scale);
        chord(modifier, key);
        cancelTouches();
        refreshLayout();
        banner(activity.getDrawable(R.drawable.wehavephones_touch_ic_text_aa).mutate(),
                getContext().getString(R.string.wehavephones_touch_size_hint, Math.round(scale * 100)), null);
    }

    private void setWindows(boolean enabled) {
        boolean changed = enabled != input.isUiMode() || input.isInspectMode() || toolbarCollapsed;
        cancelTouches();
        input.setUiMode(enabled);
        chord(XKeycode.KEY_SHIFT_L, XKeycode.KEY_F9);
        toolbarCollapsed = false;
        refreshLayout();
        if (changed) {
            modeBanner();
            maybeShowGuide();
        }
    }

    private void setInspect(boolean enabled) {
        cancelTouches();
        if (enabled) {
            input.setInspectMode(true);
            chord(XKeycode.KEY_SHIFT_L, XKeycode.KEY_F8);
            // Leave the last cast button so inspecting that same spell triggers a fresh hover.
            xServer.injectPointerMove(0, xServer.screenInfo.height - 1);
            nextModifier = null;
            toolbarCollapsed = false;
            refreshLayout();
            modeBanner();
        } else setWindows(true);
    }

    private void showKeyboard() {
        setWindows(true);
        // Reopening the keyboard for a field that kept focus brings no new focus report, and the
        // pointer may still mark where the field was before the touch addon raised it.
        if (activity.isGameTextFieldFocused() && xServer.getRenderer() != null) {
            xServer.getRenderer().holdKeyboardPan();
        }
        android.view.MenuItem keyboard = new android.widget.PopupMenu(activity, this).getMenu()
                .add(0, R.id.main_menu_keyboard, 0, R.string.wehavephones_touch_keyboard);
        activity.onNavigationItemSelected(keyboard);
    }

    private void pressModifier() {
        if (nextModifier == null) return;
        heldModifier = nextModifier;
        nextModifier = null;
        xServer.injectKeyPress(heldModifier);
        invalidate();
    }

    private String modifierName() {
        return nextModifier == XKeycode.KEY_SHIFT_L ? "Shift" : nextModifier == XKeycode.KEY_CTRL_L ? "Ctrl" : "Alt";
    }

    private void armModifier(XKeycode code) {
        nextModifier = code;
        banner(icons[code == XKeycode.KEY_SHIFT_L ? MobileTouchLayout.SHIFT : MobileTouchLayout.MORE],
                getContext().getString(R.string.wehavephones_touch_next_modifier, modifierName()),
                getContext().getString(R.string.wehavephones_touch_modifier_hint));
    }

    private boolean shiftKeyShown() { return !buttons[MobileTouchLayout.SHIFT].isEmpty(); }

    private void setShiftKey(boolean shown) {
        WeHavePhonesConfig.setMobileTouchShiftKey(getContext(), shown);
        if (!shown && nextModifier == XKeycode.KEY_SHIFT_L) nextModifier = null;
    }

    /** The Shift key arms Shift for one tap, hold or drag. A second tap lets go of it. */
    private void toggleShift() {
        if (nextModifier == XKeycode.KEY_SHIFT_L) nextModifier = null;
        else armModifier(XKeycode.KEY_SHIFT_L);
        invalidate();
    }

    private void releaseModifier() {
        if (heldModifier == null) return;
        xServer.injectKeyRelease(heldModifier);
        heldModifier = null;
    }

    /**
     * A held right button would turn the camera too, but WoW treats a short right drag as a right
     * click on whatever stands under the pointer in the middle of the screen. Walking past an NPC
     * then opened its dialog. The touch addon binds this key to WoW's own mouselook instead, which
     * turns the camera and the character together without a mouse button.
     */
    private static final XKeycode MOUSELOOK_KEY = XKeycode.KEY_F12;
    private boolean mouselook;
    private float cameraScale, cameraRemainderX, cameraRemainderY;

    @Override public void camera(boolean down) {
        removeCallbacks(restPointer);
        mouselook = down;
        if (down) {
            cameraScale = .65f * (WeHavePhonesConfig.getMobileTouchCameraSensitivity(getContext()) / 100f);
            cameraRemainderX = cameraRemainderY = 0;
            // WoW turns by how far the pointer moves from here each frame, so it needs room every
            // way. Near an edge, turns toward that edge are lost. WoW puts the pointer back here
            // at the end, where the touch addon's blank frame keeps tooltips away.
            xServer.injectPointerMove(xServer.screenInfo.width / 2, xServer.screenInfo.height / 2);
            xServer.injectKeyPress(MOUSELOOK_KEY);
        } else {
            xServer.injectKeyRelease(MOUSELOOK_KEY);
            cameraReleasedAt = SystemClock.uptimeMillis();
            postDelayed(restPointer, POINTER_REST_MS);
        }
    }

    /**
     * A pointer left over the world shows the tooltip of anything that walks under it, and a later
     * click lands on it. The touch addon keeps a small blank frame in the top-left corner for the
     * pointer to rest on, and a camera drag moves it there when it ends. The wait lets WoW finish ending its mouselook first. A touch that placed the pointer since the
     * drag ended keeps it.
     */
    private final Runnable restPointer = this::restPointer;

    private void restPointer() {
        if (pointerPlacedAt >= cameraReleasedAt || mouselook) return;
        xServer.injectPointerMove(POINTER_REST, POINTER_REST);
    }

    @Override public void moveCamera(float dx, float dy) {
        MobileTouchLayout.Bounds viewport = viewport();
        // Keep movement lost to integer rounding so small swipes still register at low sensitivity.
        float x = dx * xServer.screenInfo.width / viewport.width() * cameraScale + cameraRemainderX;
        float y = dy * xServer.screenInfo.height / viewport.height() * cameraScale + cameraRemainderY;
        int moveX = Math.round(x), moveY = Math.round(y);
        cameraRemainderX = x - moveX;
        cameraRemainderY = y - moveY;
        if (moveX != 0 || moveY != 0) xServer.injectPointerMoveDelta(moveX, moveY);
    }

    public void cancelTouches() {
        removeCallbacks(holdCheck);
        input.cancel();
        releaseModifier();
        stickPointer = -1;
        handlePointer = -1;
        if (movedControl) applyPositions();
        editPointer = editTarget = -1;
        movedControl = false;
        stickX = knobX = homeX;
        stickY = knobY = homeY;
        invalidate();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) cancelTouches();
    }

    @Override protected void onDetachedFromWindow() {
        cancelTouches();
        menu.dismiss();
        super.onDetachedFromWindow();
    }
}
