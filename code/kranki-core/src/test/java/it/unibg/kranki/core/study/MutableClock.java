package it.unibg.kranki.core.study;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * Controllable package-private {@link Clock} allowing deterministic time
 * progression in study unit tests.
 */
final class MutableClock extends Clock {

    private Instant current;
    private final ZoneId zone;

    MutableClock(Instant initial) {
        this(initial, ZoneOffset.UTC);
    }

    MutableClock(Instant initial, ZoneId zone) {
        this.current = initial;
        this.zone = zone;
    }

    void advanceMillis(long deltaMillis) {
        this.current = this.current.plusMillis(deltaMillis);
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId targetZone) {
        return new MutableClock(current, targetZone);
    }

    @Override
    public Instant instant() {
        return current;
    }
}