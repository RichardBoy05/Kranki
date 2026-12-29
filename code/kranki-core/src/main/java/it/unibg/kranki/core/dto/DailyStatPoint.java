package it.unibg.kranki.core.dto;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Immutable projection of review activity and streak qualification for a single
 * logical study day, intended for calendar heatmaps and trend charts.
 *
 * <p>
 * Requirements: REQ-21, REQ-22.
 * </p>
 *
 * @param date            logical study date (must not be {@code null})
 * @param againCount      number of {@code AGAIN} evaluations ({@code >= 0})
 * @param hardCount       number of {@code HARD} evaluations ({@code >= 0})
 * @param goodCount       number of {@code GOOD} evaluations ({@code >= 0})
 * @param easyCount       number of {@code EASY} evaluations ({@code >= 0})
 * @param studyTimeMillis accumulated active study time in milliseconds
 *                        ({@code >= 0})
 * @param streakQualified {@code true} if the daily streak goal was met on this
 *                        date
 */
public record DailyStatPoint(LocalDate date, int againCount, int hardCount, int goodCount, int easyCount,
        long studyTimeMillis, boolean streakQualified) {

    /**
     * Validates daily stat point invariants upon construction.
     */
    public DailyStatPoint {
        Objects.requireNonNull(date, "Stats date must not be null");
        requireNonNegative(againCount, "againCount");
        requireNonNegative(hardCount, "hardCount");
        requireNonNegative(goodCount, "goodCount");
        requireNonNegative(easyCount, "easyCount");
        if (studyTimeMillis < 0L) {
            throw new IllegalArgumentException("studyTimeMillis must not be negative, got: " + studyTimeMillis);
        }
        long total = (long) againCount + hardCount + goodCount + easyCount;
        if (total > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Total daily reviews exceed Integer.MAX_VALUE: " + total);
        }
        if (streakQualified && total == 0L) {
            throw new IllegalArgumentException("A day with zero reviews cannot qualify for a streak");
        }
    }

    /**
     * Returns the total number of review attempts recorded on {@link #date()}.
     *
     * @return total review count ({@code >= 0})
     */
    public int totalReviews() {
        return againCount + hardCount + goodCount + easyCount;
    }

    /**
     * Returns the number of positive evaluations ({@code HARD}, {@code GOOD}, and
     * {@code EASY}) recorded on {@link #date()}.
     *
     * @return positive review count ({@code >= 0})
     */
    public int positiveReviews() {
        return hardCount + goodCount + easyCount;
    }

    /**
     * Validates that a counter component is non-negative.
     *
     * @param value     counter value to check
     * @param fieldName descriptive field name for error messages
     */
    private static void requireNonNegative(int value, String fieldName) {
        if (value < 0) {
            throw new IllegalArgumentException(fieldName + " must not be negative, got: " + value);
        }
    }
}
