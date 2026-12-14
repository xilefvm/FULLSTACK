package dev.dataclean.security;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Counts requests per key in one-minute windows. Old windows are dropped when the table grows. */
final class FixedWindowLimiter {
    static final long WINDOW_MILLIS = 60_000;
    private static final int MAX_KEYS = 10_000;

    private record Window(long start, AtomicInteger count) {}

    private final int limit;
    private final Clock clock;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    FixedWindowLimiter(int limit, Clock clock) {
        if (limit < 1) throw new IllegalArgumentException("The request limit must be at least 1");
        this.limit = limit;
        this.clock = clock;
    }

    /** Returns true when the request is allowed. */
    boolean tryAcquire(String key) {
        long now = clock.millis();
        long start = now - (now % WINDOW_MILLIS);
        if (windows.size() > MAX_KEYS) windows.values().removeIf(window -> window.start() < start);
        Window window = windows.compute(key, (ignored, current) ->
                current == null || current.start() != start ? new Window(start, new AtomicInteger()) : current);
        return window.count().incrementAndGet() <= limit;
    }

    /** Seconds until the current window ends, for the Retry-After header. */
    long retryAfterSeconds() {
        long now = clock.millis();
        return Math.max(1, (WINDOW_MILLIS - now % WINDOW_MILLIS + 999) / 1000);
    }
}
