package com.wehavephones.widget;

import java.util.ArrayDeque;
import java.util.function.Consumer;

/**
 * Keeps pasted text and key presses for the guest in the order they were typed.
 * Text without a key, such as Hangul, goes in through the Windows clipboard, which takes a
 * moment. A Space, Backspace or Enter typed right after it would otherwise arrive first.
 * Everything runs on the thread that calls it, which must also be the scheduler's thread.
 */
public class GuestInputQueue {
    /** winhandler-lite keeps the clipboard for 220 ms per paste. */
    static final long PASTE_MS = 240L;

    public interface Scheduler {
        void postDelayed(Runnable action, long delayMs);
    }

    private final Scheduler scheduler;
    private final Consumer<String> paste;
    /** Waiting input in typing order: a StringBuilder to paste or a Runnable that presses keys. */
    private final ArrayDeque<Object> waiting = new ArrayDeque<>();
    private boolean pasting;

    public GuestInputQueue(Scheduler scheduler, Consumer<String> paste) {
        this.scheduler = scheduler;
        this.paste = paste;
    }

    public void paste(String text) {
        if (text.isEmpty() || appendToWaitingPaste(text)) return;
        waiting.add(new StringBuilder(text));
        drain();
    }

    /** Runs now, or after the pastes that came before it. */
    public void press(Runnable keys) {
        waiting.add(keys);
        drain();
    }

    /** Joins text to a paste that has not started yet, so fast typing needs fewer pastes. */
    public boolean appendToWaitingPaste(String text) {
        if (!(waiting.peekLast() instanceof StringBuilder)) return false;
        ((StringBuilder)waiting.peekLast()).append(text);
        return true;
    }

    /** The text field closed. A late paste would press Ctrl+V in the game itself. */
    public void dropWaitingPastes() {
        waiting.removeIf(item -> item instanceof StringBuilder);
    }

    private void drain() {
        while (!pasting && !waiting.isEmpty()) {
            Object next = waiting.poll();
            if (next instanceof Runnable) {
                ((Runnable)next).run();
                continue;
            }
            pasting = true;
            paste.accept(next.toString());
            scheduler.postDelayed(() -> {
                pasting = false;
                drain();
            }, PASTE_MS);
        }
    }
}
