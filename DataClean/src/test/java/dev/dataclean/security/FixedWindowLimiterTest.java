package dev.dataclean.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class FixedWindowLimiterTest {
    private static final Instant START = Instant.parse("2026-12-14T10:00:00Z");

    private static Clock clockAt(long millis) {
        return Clock.fixed(START.plusMillis(millis), ZoneOffset.UTC);
    }

    @Test
    void allowsTheConfiguredNumberOfRequestsPerWindowThenRefuses() {
        var limiter = new FixedWindowLimiter(3, clockAt(0));
        assertThat(limiter.tryAcquire("10.0.0.1")).isTrue();
        assertThat(limiter.tryAcquire("10.0.0.1")).isTrue();
        assertThat(limiter.tryAcquire("10.0.0.1")).isTrue();
        assertThat(limiter.tryAcquire("10.0.0.1")).isFalse();
    }

    @Test
    void countsEachClientSeparately() {
        var limiter = new FixedWindowLimiter(1, clockAt(0));
        assertThat(limiter.tryAcquire("10.0.0.1")).isTrue();
        assertThat(limiter.tryAcquire("10.0.0.2")).isTrue();
        assertThat(limiter.tryAcquire("10.0.0.1")).isFalse();
    }

    @Test
    void resetsWhenTheWindowChanges() {
        var clock = new MutableClock(START);
        var limiter = new FixedWindowLimiter(1, clock);
        assertThat(limiter.tryAcquire("client")).isTrue();
        assertThat(limiter.tryAcquire("client")).isFalse();
        clock.advanceMillis(FixedWindowLimiter.WINDOW_MILLIS);
        assertThat(limiter.tryAcquire("client")).isTrue();
    }

    @Test
    void reportsHowLongUntilTheWindowEnds() {
        var limiter = new FixedWindowLimiter(1, clockAt(15_000));
        assertThat(limiter.retryAfterSeconds()).isEqualTo(45);
    }

    @Test
    void rejectsAZeroLimit() {
        assertThatThrownBy(() -> new FixedWindowLimiter(0, clockAt(0)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** A clock whose time the test controls. */
    private static final class MutableClock extends Clock {
        private long millis;

        MutableClock(Instant start) {
            this.millis = start.toEpochMilli();
        }

        void advanceMillis(long amount) {
            millis += amount;
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis);
        }
    }
}
