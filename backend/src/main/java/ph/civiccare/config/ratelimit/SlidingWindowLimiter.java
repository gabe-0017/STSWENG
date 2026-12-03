package ph.civiccare.config.ratelimit;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Allows at most {@code max} hits per key inside a sliding time window. Plain Java so it is easy to test. */
public final class SlidingWindowLimiter {

    private static final int PURGE_ABOVE_KEYS = 10_000;

    private final int max;
    private final long windowMillis;
    private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<>();

    public SlidingWindowLimiter(int max, long windowMillis) {
        if (max <= 0 || windowMillis <= 0) {
            throw new IllegalArgumentException("max and window must be positive");
        }
        this.max = max;
        this.windowMillis = windowMillis;
    }

    /** True if this hit is allowed (and counted); false if the key is over its limit. */
    public boolean tryAcquire(String key, long nowMillis) {
        if (hits.size() > PURGE_ABOVE_KEYS) {
            purge(nowMillis);
        }
        Deque<Long> times = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && times.peekFirst() <= nowMillis - windowMillis) {
                times.pollFirst();
            }
            if (times.size() >= max) {
                return false;
            }
            times.addLast(nowMillis);
            return true;
        }
    }

    /** Keeps memory bounded: forget keys whose hits have all expired. */
    private void purge(long nowMillis) {
        hits.entrySet().removeIf(e -> {
            synchronized (e.getValue()) {
                Long newest = e.getValue().peekLast();
                return newest == null || newest <= nowMillis - windowMillis;
            }
        });
    }
}
