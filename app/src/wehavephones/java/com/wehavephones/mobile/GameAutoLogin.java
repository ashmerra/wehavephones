package com.wehavephones.mobile;

import android.os.SystemClock;
import android.util.Log;

import com.wehavephones.XServerDisplayActivity;
import com.wehavephones.xserver.XKeycode;
import com.wehavephones.xserver.XServer;

/**
 * Types the website password into WoW 4.3.4's login screen. The client has no
 * launcher token, so this is how "sign in on the website, then press Play" reaches
 * the game: Config.wtf already holds the account name, which puts the cursor in the
 * password box, and after a fixed delay (the login screen waits for input
 * indefinitely) the password and Enter are sent as key events to the session.
 *
 * <p>Only runs when the player ticked "remember password" at sign-in. The password
 * never leaves the app's memory except as these key events.
 */
final class GameAutoLogin {
    private static final String TAG = "WeHavePhonesAutoLogin";
    private static final long WAIT_FOR_GAME_MS = 240_000L;

    private GameAutoLogin() {}

    interface Listener {
        void onResult(boolean typed, String detail);
    }

    static void start(final String password, final int delaySeconds, final Listener listener) {
        Thread thread = new Thread(() -> {
            boolean typed = false;
            String detail;
            try {
                detail = run(password, delaySeconds);
                typed = detail == null;
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            catch (Throwable throwable) {
                Log.w(TAG, "auto-login failed", throwable);
                detail = String.valueOf(throwable);
            }
            if (listener != null) listener.onResult(typed, detail);
        }, "wehavephones-auto-login");
        thread.setDaemon(true);
        thread.start();
    }

    /** Returns null when typed, otherwise the reason it was skipped. */
    private static String run(String password, int delaySeconds) throws InterruptedException {
        long deadline = SystemClock.elapsedRealtime() + WAIT_FOR_GAME_MS;
        while (ProcessScanner.findWowProcess() == null) {
            if (SystemClock.elapsedRealtime() > deadline) return "game did not start";
            Thread.sleep(1000);
        }
        Thread.sleep(delaySeconds * 1000L);
        if (ProcessScanner.findWowProcess() == null) return "game closed before the login screen";
        XServerDisplayActivity session = XServerDisplayActivity.getActiveInstance();
        XServer xServer = session != null && session.isSessionActive() ? session.getXServer() : null;
        if (xServer == null) return "no live session";
        for (int i = 0; i < password.length(); i++) {
            if (key(password.charAt(i)) == null) return "password has a character that cannot be typed";
        }
        for (int i = 0; i < password.length(); i++) {
            Key key = key(password.charAt(i));
            if (key.shift) SessionInput.shiftedKey(xServer, key.code);
            else SessionInput.key(xServer, key.code);
            Thread.sleep(40);
        }
        Thread.sleep(200);
        SessionInput.key(xServer, XKeycode.KEY_ENTER);
        return null;
    }

    private static final class Key {
        final XKeycode code;
        final boolean shift;

        Key(XKeycode code, boolean shift) {
            this.code = code;
            this.shift = shift;
        }
    }

    /** US keyboard layout. */
    private static Key key(char c) {
        if (c >= 'a' && c <= 'z') return new Key(XKeycode.valueOf("KEY_" + Character.toUpperCase(c)), false);
        if (c >= 'A' && c <= 'Z') return new Key(XKeycode.valueOf("KEY_" + c), true);
        if (c >= '0' && c <= '9') return new Key(XKeycode.valueOf("KEY_" + c), false);
        switch (c) {
            case ' ': return new Key(XKeycode.KEY_SPACE, false);
            case '-': return new Key(XKeycode.KEY_MINUS, false);
            case '_': return new Key(XKeycode.KEY_MINUS, true);
            case '=': return new Key(XKeycode.KEY_EQUAL, false);
            case '+': return new Key(XKeycode.KEY_EQUAL, true);
            case '[': return new Key(XKeycode.KEY_BRACKET_LEFT, false);
            case '{': return new Key(XKeycode.KEY_BRACKET_LEFT, true);
            case ']': return new Key(XKeycode.KEY_BRACKET_RIGHT, false);
            case '}': return new Key(XKeycode.KEY_BRACKET_RIGHT, true);
            case '\\': return new Key(XKeycode.KEY_BACKSLASH, false);
            case '|': return new Key(XKeycode.KEY_BACKSLASH, true);
            case ';': return new Key(XKeycode.KEY_SEMICOLON, false);
            case ':': return new Key(XKeycode.KEY_SEMICOLON, true);
            case '\'': return new Key(XKeycode.KEY_APOSTROPHE, false);
            case '"': return new Key(XKeycode.KEY_APOSTROPHE, true);
            case ',': return new Key(XKeycode.KEY_COMMA, false);
            case '<': return new Key(XKeycode.KEY_COMMA, true);
            case '.': return new Key(XKeycode.KEY_PERIOD, false);
            case '>': return new Key(XKeycode.KEY_PERIOD, true);
            case '/': return new Key(XKeycode.KEY_SLASH, false);
            case '?': return new Key(XKeycode.KEY_SLASH, true);
            case '`': return new Key(XKeycode.KEY_GRAVE, false);
            case '~': return new Key(XKeycode.KEY_GRAVE, true);
            case '!': return new Key(XKeycode.KEY_1, true);
            case '@': return new Key(XKeycode.KEY_2, true);
            case '#': return new Key(XKeycode.KEY_3, true);
            case '$': return new Key(XKeycode.KEY_4, true);
            case '%': return new Key(XKeycode.KEY_5, true);
            case '^': return new Key(XKeycode.KEY_6, true);
            case '&': return new Key(XKeycode.KEY_7, true);
            case '*': return new Key(XKeycode.KEY_8, true);
            case '(': return new Key(XKeycode.KEY_9, true);
            case ')': return new Key(XKeycode.KEY_0, true);
            default: return null;
        }
    }
}
