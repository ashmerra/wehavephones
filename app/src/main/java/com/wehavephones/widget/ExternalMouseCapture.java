package com.wehavephones.widget;

import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;

import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;

/**
 * Captures a physical mouse (USB or Bluetooth) while the game window has focus.
 * Android then hides its own cursor and sends raw movement, so the guest cursor is
 * the only one on screen and camera turns are not stopped by the screen edge.
 * The capture ends while the drawer or a dialog is open, so the mouse can use them.
 */
public class ExternalMouseCapture {
    private final Window window;
    private final DrawerLayout drawerLayout;
    private final View fallbackTarget;
    private final TouchpadView touchpadView;
    private final View.OnCapturedPointerListener listener;
    private final boolean enabled;
    private boolean mouseSeen;

    public ExternalMouseCapture(Window window, DrawerLayout drawerLayout, View fallbackTarget,
                                TouchpadView touchpadView, boolean enabled) {
        this.window = window;
        this.drawerLayout = drawerLayout;
        this.fallbackTarget = fallbackTarget;
        this.touchpadView = touchpadView;
        this.enabled = enabled;
        this.listener = (view, event) -> touchpadView.onCapturedMouseEvent(event);

        // Captured events go to the focused view, which moves between the game view,
        // the drawer and the keyboard bridge.
        View decor = window.getDecorView();
        decor.getViewTreeObserver().addOnGlobalFocusChangeListener((oldFocus, newFocus) -> {
            if (newFocus != null) newFocus.setOnCapturedPointerListener(listener);
        });
        drawerLayout.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
            @Override
            public void onDrawerOpened(View drawerView) {
                release();
            }

            @Override
            public void onDrawerClosed(View drawerView) {
                request();
            }
        });
    }

    /** True for a physical mouse, not a touchpad gesture or an injected test pointer. */
    public static boolean isPhysicalMouse(MotionEvent event) {
        if (!event.isFromSource(InputDevice.SOURCE_MOUSE)) return false;
        InputDevice device = event.getDevice();
        return device != null && !device.isVirtual();
    }

    /** Called for uncaptured pointer events: the first physical mouse movement starts the capture. */
    public void onPointerEvent(MotionEvent event) {
        if (!enabled || !isPhysicalMouse(event)) return;
        mouseSeen = true;
        request();
    }

    public void onWindowFocusChanged(boolean hasFocus) {
        if (hasFocus) window.getDecorView().post(this::request);
    }

    public void onPointerCaptureChanged(boolean hasCapture) {
        if (!hasCapture) touchpadView.releaseCapturedMouseButtons();
    }

    public void request() {
        if (!enabled || !mouseSeen) return;
        View decor = window.getDecorView();
        if (!decor.hasWindowFocus() || drawerLayout.isDrawerOpen(GravityCompat.START)) return;
        View target = decor.findFocus();
        if (target == null) {
            fallbackTarget.setFocusableInTouchMode(true);
            fallbackTarget.requestFocus();
            target = fallbackTarget;
        }
        target.setOnCapturedPointerListener(listener);
        if (!target.hasPointerCapture()) target.requestPointerCapture();
    }

    public void release() {
        View decor = window.getDecorView();
        if (decor.hasPointerCapture()) decor.releasePointerCapture();
        touchpadView.releaseCapturedMouseButtons();
    }
}
