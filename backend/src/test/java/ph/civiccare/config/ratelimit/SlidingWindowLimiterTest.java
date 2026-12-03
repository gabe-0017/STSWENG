package ph.civiccare.config.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SlidingWindowLimiterTest {

    @Test
    void blocksAfterTheLimitAndAllowsAgainWhenTheWindowPasses() {
        SlidingWindowLimiter limiter = new SlidingWindowLimiter(3, 60_000);

        assertThat(limiter.tryAcquire("a", 0)).isTrue();
        assertThat(limiter.tryAcquire("a", 1_000)).isTrue();
        assertThat(limiter.tryAcquire("a", 2_000)).isTrue();
        assertThat(limiter.tryAcquire("a", 3_000)).isFalse();

        // The first hit (t=0) has left the window at t=60_001
        assertThat(limiter.tryAcquire("a", 60_001)).isTrue();
        assertThat(limiter.tryAcquire("a", 60_002)).isFalse();
    }

    @Test
    void keysAreIndependent() {
        SlidingWindowLimiter limiter = new SlidingWindowLimiter(1, 60_000);

        assertThat(limiter.tryAcquire("shop-1", 0)).isTrue();
        assertThat(limiter.tryAcquire("shop-1", 1)).isFalse();
        assertThat(limiter.tryAcquire("shop-2", 1)).isTrue();
    }
}
