package com.wehavephones.widget;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Frame rate of the game on screen. Counts the frames each window presents,
 * which is what the game's own counter shows, and reports the busiest window.
 * The host's own frames are no measure of that: it also draws for the pointer
 * and other windows, and merges game frames it has not drawn yet. They only
 * stand in while no window presents, as with Battle.net's pages.
 * Thread-safe. Times are nanoseconds of one monotonic clock.
 */
final class FrameCounter {
    private static final class Stream {
        private boolean started;
        private long startNs;
        private long lastNs;
        private long maxIntervalNs;
        private int intervals;

        private void frame(long nowNs) {
            if (started) {
                intervals++;
                maxIntervalNs = Math.max(maxIntervalNs, nowNs - lastNs);
            }
            else {
                started = true;
                startNs = nowNs;
            }
            lastNs = nowNs;
        }

        /** Starts the next sample at the latest frame, or at the next one after a stall. */
        private void next() {
            started = started && intervals > 0;
            startNs = lastNs;
            intervals = 0;
            maxIntervalNs = 0;
        }
    }

    private final Map<Object, Stream> windows = new HashMap<>();
    private final Stream host = new Stream();
    private float fps;
    private long maxIntervalMs;

    synchronized void onWindowFrame(Object window, long nowNs) {
        windows.computeIfAbsent(window, (key) -> new Stream()).frame(nowNs);
    }

    synchronized void onHostFrame(long nowNs) {
        host.frame(nowNs);
    }

    synchronized void removeWindows(Predicate<Object> gone) {
        Iterator<Object> iterator = windows.keySet().iterator();
        while (iterator.hasNext()) {
            if (gone.test(iterator.next())) iterator.remove();
        }
    }

    /** Computes the rate since the last call and starts the next sample. */
    synchronized void sample() {
        Stream shown = windows.isEmpty() ? host : null;
        for (Stream stream : windows.values()) {
            if (shown == null || stream.intervals > shown.intervals) shown = stream;
        }

        long elapsedNs = shown.lastNs - shown.startNs;
        fps = elapsedNs > 0 ? shown.intervals * 1e9f / elapsedNs : 0;
        maxIntervalMs = Math.round(shown.maxIntervalNs / 1e6);

        for (Stream stream : windows.values()) stream.next();
        host.next();
    }

    /** Frames per second in the last sample; 0 when nothing was drawn. */
    synchronized float getFps() {
        return fps;
    }

    /** Longest time between two frames in the last sample. */
    synchronized long getMaxIntervalMs() {
        return maxIntervalMs;
    }
}
