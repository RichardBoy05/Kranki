package it.unibg.kranki.core.model;

import java.util.Objects;

import it.unibg.kranki.core.types.ReviewRating;

/**
 * Immutable value object storing aggregated study statistics and daily streak
 * qualification for a single logical study date (REQ-21 / REQ-22).
 *
 * @param againCount      number of {@link ReviewRating#AGAIN} ratings recorded
 *                        on this day ({@code >= 0})
 * @param hardCount       number of {@link ReviewRating#HARD} ratings recorded
 *                        on this day ({@code >= 0})
 * @param goodCount       number of {@link ReviewRating#GOOD} ratings recorded
 *                        on this day ({@code >= 0})
 * @param easyCount       number of {@link ReviewRating#EASY} ratings recorded
 *                        on this day ({@code >= 0})
 * @param studyTimeMillis total active study time accumulated on this day in
 *                        milliseconds ({@code >= 0})
 * @param streakQualified {@code true} if the user completed at least one review
 *                        and cleared all active due cards on this day
 */
public record DailyStats(int againCount, int hardCount, int goodCount, int easyCount, long studyTimeMillis,
        boolean streakQualified) {
    private static final DailyStats EMPTY = new DailyStats(0, 0, 0, 0, 0L, false);

    /**
     * Validates non-negative counters and streak consistency upon construction.
     */
    public DailyStats {
        requireNonNegative(againCount, "againCount");
        requireNonNegative(hardCount, "hardCount");
        requireNonNegative(goodCount, "goodCount");
        requireNonNegative(easyCount, "easyCount");
        if (studyTimeMillis < 0L) {
            throw new IllegalArgumentException("studyTimeMillis must not be negative, got: " + studyTimeMillis);
        }
        if (streakQualified && (againCount + hardCount + goodCount + easyCount) == 0) {
            throw new IllegalArgumentException("A day cannot be streakQualified without at least one review");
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
     * Returns the total number of review attempts recorded on this day across all
     * ratings.
     *
     * @return total review count ({@code >= 0})
     */
    public int totalReviews() {
        return againCount + hardCount + goodCount + easyCount;
    }

    /**
     * Returns the number of positive reviews ({@link ReviewRating#HARD},
     * {@link ReviewRating#GOOD}, and {@link ReviewRating#EASY}) recorded on this
     * day.
     *
     * @return positive review count ({@code >= 0})
     */
    public int positiveReviews() {
        return hardCount + goodCount + easyCount;
    }

    /**
     * Returns the recorded review count for the specified {@link ReviewRating}.
     *
     * @param rating rating category to inspect (must not be {@code null})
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
     * Returns whether this snapshot holds no recorded activity at all.
     *
     * @return {@code true} if all counts and study time are zero and
     *         {@code streakQualified} is {@code false}
     */
    public boolean isEmpty() {
        return totalReviews() == 0 && studyTimeMillis == 0L && !streakQualified;
    }

    /**
     * Returns a new {@link DailyStats} with one additional review attempt and its
     * active study duration added, preserving {@code streakQualified}.
     *
     * @param rating        subjective rating given by the user (must not be
     *                      {@code null})
     * @param elapsedMillis active study duration in milliseconds ({@code >= 0})
     * @return updated {@link DailyStats}
     * @throws IllegalArgumentException if {@code elapsedMillis} is negative
     * @throws NullPointerException     if {@code rating} is {@code null}
     */
    public DailyStats recordReview(ReviewRating rating, long elapsedMillis) {
        Objects.requireNonNull(rating, "rating must not be null");
        if (elapsedMillis < 0L) {
            throw new IllegalArgumentException("elapsedMillis must not be negative, got: " + elapsedMillis);
        }
        long updatedTime = studyTimeMillis + elapsedMillis;
        return switch (rating) {
        case AGAIN -> new DailyStats(againCount + 1, hardCount, goodCount, easyCount, updatedTime, streakQualified);
        case HARD -> new DailyStats(againCount, hardCount + 1, goodCount, easyCount, updatedTime, streakQualified);
        case GOOD -> new DailyStats(againCount, hardCount, goodCount + 1, easyCount, updatedTime, streakQualified);
        case EASY -> new DailyStats(againCount, hardCount, goodCount, easyCount + 1, updatedTime, streakQualified);
        };
    }

    /**
     * Returns a copy of this snapshot with an updated {@code streakQualified} flag.
     *
     * @param qualified new daily streak qualification value
     * @return this instance if unchanged, or a new {@link DailyStats} instance
     * @throws IllegalArgumentException if {@code qualified} is {@code true} while
     *                                  {@link #totalReviews()} is {@code 0}
     */
    public DailyStats withStreakQualified(boolean qualified) {
        if (this.streakQualified == qualified) {
            return this;
        }
        return new DailyStats(againCount, hardCount, goodCount, easyCount, studyTimeMillis, qualified);
    }

    /**
     * Performs an idempotent, monotonic merge between this snapshot and another
     * snapshot for the same logical date (used during multi-device remote
     * synchronization).
     *
     * @param other remote or peer snapshot to merge (must not be {@code null})
     * @return merged {@link DailyStats} taking the maximum of each counter/duration
     *         and logical OR of {@code streakQualified}
     * @throws NullPointerException if {@code other} is {@code null}
     */
    public DailyStats mergeWith(DailyStats other) {
        Objects.requireNonNull(other, "other must not be null");
        return new DailyStats(Math.max(againCount, other.againCount), Math.max(hardCount, other.hardCount),
                Math.max(goodCount, other.goodCount), Math.max(easyCount, other.easyCount),
                Math.max(studyTimeMillis, other.studyTimeMillis), streakQualified || other.streakQualified);
    }

    private static void requireNonNegative(int value, String fieldName) {
        if (value < 0) {
            throw new IllegalArgumentException(fieldName + " must not be negative, got: " + value);
        }
    }
}
