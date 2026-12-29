package com.wehavephones.widget;

/**
 * Host test for FrameCounter: the overlay shows the game's presented frames,
 * not the host's, reads 0 while the game is stalled, and falls back to host
 * frames once no window presents.
 */
public final class FrameCounterSelfTest {
    private static final long MS = 1_000_000;
    private static int failures;

    public static void main(String[] args) {
        FrameCounter counter = new FrameCounter();
        Object game = "game";
        Object other = "other";

        counter.sample();
        check("nothing drawn: 0", counter.getFps(), 0);

        for (int t = 0; t <= 1000; t += 50) counter.onHostFrame(t * MS);
        counter.sample();
        check("no presenting window: host frames", counter.getFps(), 20);

        for (int t = 1000; t <= 2000; t += 25) counter.onWindowFrame(game, t * MS);
        for (int t = 1000; t <= 2000; t += 10) counter.onHostFrame(t * MS);
        for (int t = 1000; t <= 2000; t += 500) counter.onWindowFrame(other, t * MS);
        counter.sample();
        check("game frames, not host frames or a slower window", counter.getFps(), 40);
        check("steady frames: longest interval", counter.getMaxIntervalMs(), 25);

        // The sample ends between two frames: the partial interval counts next time.
        for (int t = 2025; t <= 2900; t += 25) counter.onWindowFrame(game, t * MS);
        counter.onWindowFrame(game, 3000 * MS);
        counter.sample();
        check("one long frame: rate", counter.getFps(), 37);
        check("one long frame: longest interval", counter.getMaxIntervalMs(), 100);

        for (int t = 3000; t <= 4000; t += 10) counter.onHostFrame(t * MS);
        counter.sample();
        check("game stalled while the host draws: 0", counter.getFps(), 0);

        for (int t = 9000; t <= 9500; t += 25) counter.onWindowFrame(game, t * MS);
        counter.sample();
        check("after a stall: the new rate only", counter.getFps(), 40);

        counter.removeWindows((window) -> window == game || window == other);
        for (int t = 9500; t <= 10000; t += 50) counter.onHostFrame(t * MS);
        counter.sample();
        counter.sample();
        for (int t = 10000; t <= 11000; t += 50) counter.onHostFrame(t * MS);
        counter.sample();
        check("game window gone: host frames again", counter.getFps(), 20);

        if (failures > 0) System.exit(1);
        System.out.println("FrameCounterSelfTest: PASS");
    }

    private static void check(String name, float actual, float expected) {
        if (Math.abs(actual - expected) < 0.01f) return;
        failures++;
        System.err.println("FAIL: " + name + ": expected " + expected + ", got " + actual);
    }
}
