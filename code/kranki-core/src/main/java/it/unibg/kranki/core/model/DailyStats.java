package it.unibg.kranki.core.model;

import java.util.Objects;

import it.unibg.kranki.core.types.ReviewRating;

/**
 * Immutable value object aggregating all review activity and streak
 * qualification recorded on a single logical study day.
 *
 * <p>
 * Requirements: REQ-21, REQ-22.
 * </p>
 *
 * @param againCount      number of {@link ReviewRating#AGAIN} ratings
 *                        ({@code >= 0})
 * @param hardCount       number of {@link ReviewRating#HARD} ratings
 *                        ({@code >= 0})
 * @param goodCount       number of {@link ReviewRating#GOOD} ratings
 *                        ({@code >= 0})
 * @param easyCount       number of {@link ReviewRating#EASY} ratings
 *                        ({@code >= 0})
 * @param studyTimeMillis accumulated active study time in milliseconds
 *                        ({@code >= 0})
 * @param streakQualified {@code true} if the daily streak rules were satisfied
 *                        on this logical day (requires at least one review)
 */
public record DailyStats(int againCount, int hardCount, int goodCount, int easyCount, long studyTimeMillis,
        boolean streakQualified) {

    private static final DailyStats EMPTY = new DailyStats(0, 0, 0, 0, 0L, false);

    /**
     * Validates daily statistics invariants upon construction.
     */
    public DailyStats {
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
     * Returns an empty {@link DailyStats} instance with zero reviews, zero study
     * time, and {@code streakQualified = false}.
     *
     * @return empty {@link DailyStats}
     */
    public static DailyStats empty() {
        return EMPTY;
    }

    /**
     * Returns the total number of review attempts recorded on this logical day
     * across all ratings.
     *
     * @return total review count ({@code >= 0})
     */
    public int totalReviews() {
        return againCount + hardCount + goodCount + easyCount;
    }

    /**
     * Returns the number of positive recall evaluations ({@link ReviewRating#HARD},
     * {@link ReviewRating#GOOD}, and {@link ReviewRating#EASY}) recorded on this
     * logical day.
     *
     * @return positive review count ({@code >= 0})
     */
    public int positiveReviews() {
        return hardCount + goodCount + easyCount;
    }

    /**
     * Returns the review count associated with the specified {@link ReviewRating}.
     *
     * @param rating rating to query (must not be {@code null})
     * @return review count for {@code rating} ({@code >= 0})
     * @throws NullPointerException if {@code rating} is {@code null}
     */
    public int countFor(ReviewRating rating) {
        Objects.requireNonNull(rating, "rating must not be null");
        return switch (rating) {
        case AGAIN -> againCount;
        case HARD -> hardCount;
        case GOOD -> goodCount;
        case EASY -> easyCount;
        };
    }

    /**
     * Checks whether this record contains no recorded study activity.
     *
     * @return {@code true} if both review count and study time are zero
     */
    public boolean isEmpty() {
        return totalReviews() == 0 && studyTimeMillis == 0L;
    }

    /**
     * Returns a new {@link DailyStats} incorporating one additional review attempt,
     * its active study time, and the updated daily streak qualification flag.
     *
     * @param rating          rating assigned by the user (must not be {@code null})
     * @param elapsedMillis   active study time in milliseconds (must be
     *                        {@code >= 0})
     * @param streakQualified whether daily streak criteria are satisfied after this
     *                        review
     * @return updated immutable {@link DailyStats}
     * @throws IllegalArgumentException if {@code elapsedMillis} is negative
     * @throws ArithmeticException      if incrementing counters or accumulating
     *                                  study time overflows
     * @throws NullPointerException     if {@code rating} is {@code null}
     */
    public DailyStats recordReview(ReviewRating rating, long elapsedMillis, boolean streakQualified) {
        Objects.requireNonNull(rating, "rating must not be null");
        if (elapsedMillis < 0L) {
            throw new IllegalArgumentException("elapsedMillis must not be negative, got: " + elapsedMillis);
        }
        long nextTime = Math.addExact(studyTimeMillis, elapsedMillis);
        return switch (rating) {
        case AGAIN ->
            new DailyStats(Math.incrementExact(againCount), hardCount, goodCount, easyCount, nextTime, streakQualified);
        case HARD ->
            new DailyStats(againCount, Math.incrementExact(hardCount), goodCount, easyCount, nextTime, streakQualified);
        case GOOD ->
            new DailyStats(againCount, hardCount, Math.incrementExact(goodCount), easyCount, nextTime, streakQualified);
        case EASY ->
            new DailyStats(againCount, hardCount, goodCount, Math.incrementExact(easyCount), nextTime, streakQualified);
        };
    }

    /**
     * Returns a {@link DailyStats} instance with the specified streak qualification
     * flag, returning {@code this} unchanged when the flag already matches.
     *
     * <p>
     * Requirements: REQ-22.
     * </p>
     *
     * @param newStreakQualified updated streak qualification flag
     * @return updated immutable {@link DailyStats}
     * @throws IllegalArgumentException if {@code newStreakQualified} is
     *                                  {@code true} while {@link #totalReviews()}
     *                                  is zero
     */
    public DailyStats withStreakQualified(boolean newStreakQualified) {
        if (this.streakQualified == newStreakQualified) {
            return this;
        }
        return new DailyStats(againCount, hardCount, goodCount, easyCount, studyTimeMillis, newStreakQualified);
    }

    /**
     * Merges this record with another snapshot of the same logical day using an
     * associative, commutative, and idempotent rule (component-wise maximum for
     * counters and study time, logical OR for streak qualification).
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     *
     * @param other other daily stats snapshot to merge (must not be {@code null})
     * @return merged immutable {@link DailyStats}
     * @throws NullPointerException if {@code other} is {@code null}
     */
    public DailyStats merge(DailyStats other) {
        Objects.requireNonNull(other, "other must not be null");
        return new DailyStats(Math.max(this.againCount, other.againCount), Math.max(this.hardCount, other.hardCount),
                Math.max(this.goodCount, other.goodCount), Math.max(this.easyCount, other.easyCount),
                Math.max(this.studyTimeMillis, other.studyTimeMillis), this.streakQualified || other.streakQualified);
    }

    /**
     * Validates that an integer counter value is non-negative.
     *
     * @param value     counter value to check
     * @param fieldName descriptive field name for error reporting
     */
    private static void requireNonNegative(int value, String fieldName) {
        if (value < 0) {
            throw new IllegalArgumentException(fieldName + " must not be negative, got: " + value);
        }
    }
}
