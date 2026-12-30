package com.wehavephones.widget;

import java.util.ArrayDeque;

/** Typing order of clipboard pastes and key presses sent to the guest. */
public class GuestInputQueueSelfTest {
    private static int checks;
    private static final StringBuilder guest = new StringBuilder();
    private static final ArrayDeque<Runnable> timers = new ArrayDeque<>();

    public static void main(String[] args) {
        GuestInputQueue queue = new GuestInputQueue((action, delay) -> timers.add(action),
                text -> guest.append('[').append(text).append(']'));

        queue.press(() -> guest.append("a"));
        expect("a", "keys go straight in when nothing is pasted");
        reset();

        queue.paste("안");
        queue.press(() -> guest.append("<Enter>"));
        expect("[안]", "Enter waits for the paste before it");
        timers.poll().run();
        expect("[안]<Enter>", "Enter follows the paste");
        reset();

        queue.paste("안");
        queue.paste("녕");
        queue.paste("하");
        check(queue.appendToWaitingPaste(" "), "a space joins the waiting paste");
        queue.press(() -> guest.append("<Backspace>"));
        check(!queue.appendToWaitingPaste("x"), "text after a key does not jump ahead of it");
        queue.paste("세");
        timers.poll().run();
        expect("[안][녕하 ]", "waiting text goes in as one paste");
        timers.poll().run();
        expect("[안][녕하 ]<Backspace>[세]", "a key keeps its place between pastes");
        timers.poll().run();
        reset();

        queue.paste("안");
        queue.paste("녕");
        queue.press(() -> guest.append("<release>"));
        queue.dropWaitingPastes();
        timers.poll().run();
        expect("[안]<release>", "a closed field drops pastes but not key releases");
        reset();
        queue.press(() -> guest.append("b"));
        expect("b", "the queue is idle again");
        System.out.println("GuestInputQueue self-test: " + checks + " checks passed");
    }

    private static void reset() {
        check(timers.isEmpty(), "no timer is left over");
        guest.setLength(0);
    }

    private static void expect(String expected, String name) {
        check(expected.contentEquals(guest), name + ": expected " + expected + ", got " + guest);
    }

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        checks++;
    }
}
