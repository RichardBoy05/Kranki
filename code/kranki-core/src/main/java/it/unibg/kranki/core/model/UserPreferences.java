package it.unibg.kranki.core.model;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Objects;

/**
 * Domain object holding default user preferences and computing the logical
 * study date according to the day rollover hour.
 */
public final class UserPreferences {

    public static final int DEFAULT_ROLLOVER_HOUR = 4;

    private final int rolloverHour;

    /**
     * Creates user preferences initialized with the default rollover hour (04:00).
     */
    public UserPreferences() {
        this.rolloverHour = DEFAULT_ROLLOVER_HOUR;
    }

    /**
     * Returns the logical-day rollover hour ({@code 0..23}).
     *
     * @return rollover hour
     */
    public int getRolloverHour() {
        return rolloverHour;
    }

    /**
     * Computes the logical study date for the instant and time zone provided by the
     * given {@link Clock}. Times strictly before {@code rolloverHour} belong to the
     * previous calendar day.
     *
     * @param clock time source providing instant and time zone (must not be
     *              {@code null})
     * @return the logical {@link LocalDate}
     */
    public LocalDate computeLogicalDate(Clock clock) {
        Objects.requireNonNull(clock, "clock must not be null");
        ZonedDateTime now = ZonedDateTime.now(clock);
        return now.getHour() < rolloverHour ? now.toLocalDate().minusDays(1) : now.toLocalDate();
    }
}