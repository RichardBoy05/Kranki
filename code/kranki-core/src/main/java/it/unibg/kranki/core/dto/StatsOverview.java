package it.unibg.kranki.core.dto;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import it.unibg.kranki.core.types.ReviewRating;

/**
 * Immutable aggregated statistics and gamification projection exposed to the
 * statistics dashboard view.
 *
 * <p>
 * Requirements: REQ-21, REQ-22.
 * </p>
 *
 * @param today                     today's review count and active study time
 * @param gamification              current streak, best streak, and milestone
 *                                  progression summary
 * @param totalReviews              lifetime total number of review attempts
 *                                  ({@code >= 0})
 * @param totalStudyTimeMillis      lifetime accumulated active study time in
 *                                  milliseconds ({@code >= 0})
 * @param activeStudyDays           number of distinct logical days with at
 *                                  least one review ({@code >= 0})
 * @param ratingDistribution        immutable lifetime count for each
 *                                  {@link ReviewRating}
 * @param dailyHistory              immutable chronologically ordered list of
 *                                  daily statistics within the requested window
 * @param collection                live snapshot of current decks and
 *                                  flashcards by status
 * @param volumeMilestoneThresholds immutable ascending unlock thresholds for
 *                                  volume milestones
 * @param streakMilestoneThresholds immutable ascending unlock thresholds for
 *                                  streak milestones
 */
public record StatsOverview(DailyStudySummary today, GamificationSummary gamification, int totalReviews,
        long totalStudyTimeMillis, int activeStudyDays, Map<ReviewRating, Integer> ratingDistribution,
        List<DailyStatPoint> dailyHistory, CollectionStatsSnapshot collection, List<Integer> volumeMilestoneThresholds,
        List<Integer> streakMilestoneThresholds) {

    /**
     * Validates and defensively copies overview components upon construction.
     */
    public StatsOverview {
        Objects.requireNonNull(today, "Today study summary must not be null");
        Objects.requireNonNull(gamification, "Gamification summary must not be null");
        requireNonNegative(totalReviews, "totalReviews");
        if (totalStudyTimeMillis < 0L) {
            throw new IllegalArgumentException(
                    "totalStudyTimeMillis must not be negative, got: " + totalStudyTimeMillis);
        }
        requireNonNegative(activeStudyDays, "activeStudyDays");
        ratingDistribution = validateRatingDistribution(ratingDistribution);
        long ratingSum = (long) ratingDistribution.get(ReviewRating.AGAIN) + ratingDistribution.get(ReviewRating.HARD)
                + ratingDistribution.get(ReviewRating.GOOD) + ratingDistribution.get(ReviewRating.EASY);
        if (totalReviews != ratingSum) {
            throw new IllegalArgumentException(
                    "totalReviews (" + totalReviews + ") must equal ratingDistribution sum (" + ratingSum + ")");
        }
        dailyHistory = dailyHistory == null ? List.of() : List.copyOf(dailyHistory);
        Objects.requireNonNull(collection, "Collection stats snapshot must not be null");
        volumeMilestoneThresholds = validateThresholds(volumeMilestoneThresholds, "volumeMilestoneThresholds");
        streakMilestoneThresholds = validateThresholds(streakMilestoneThresholds, "streakMilestoneThresholds");
    }

    /**
     * Computes the proportion of positive recall evaluations ({@code HARD},
     * {@code GOOD}, and {@code EASY}) over the total counts in
     * {@link #ratingDistribution()}.
     *
     * @return positive rating ratio in {@code [0.0, 1.0]}, or {@code 0.0} when no
     *         reviews exist
     */
    public double positiveRatingRate() {
        long total = (long) ratingDistribution.get(ReviewRating.AGAIN) + ratingDistribution.get(ReviewRating.HARD)
                + ratingDistribution.get(ReviewRating.GOOD) + ratingDistribution.get(ReviewRating.EASY);
        if (total == 0L) {
            return 0.0;
        }
        long positive = (long) ratingDistribution.get(ReviewRating.HARD) + ratingDistribution.get(ReviewRating.GOOD)
                + ratingDistribution.get(ReviewRating.EASY);
        return (double) positive / total;
    }

    /**
     * Computes the average active study duration per flashcard review across all
     * lifetime reviews.
     *
     * @return average duration per card in milliseconds, or {@code 0} when no
     *         reviews exist
     */
    public long averageTimePerCardMillis() {
        return totalReviews == 0 ? 0L : totalStudyTimeMillis / totalReviews;
    }

    /**
     * Computes the average number of reviews performed per active study day.
     *
     * @return average reviews per active day, or {@code 0.0} when no active days
     *         exist
     */
    public double averageReviewsPerActiveDay() {
        return activeStudyDays == 0 ? 0.0 : (double) totalReviews / activeStudyDays;
    }

    /**
     * Validates that all {@link ReviewRating} values are present with non-negative
     * counts and returns an unmodifiable copy.
     *
     * @param source candidate rating distribution map
     * @return immutable map containing all four {@link ReviewRating} keys
     */
    private static Map<ReviewRating, Integer> validateRatingDistribution(Map<ReviewRating, Integer> source) {
        Objects.requireNonNull(source, "Rating distribution must not be null");
        Map<ReviewRating, Integer> copy = new EnumMap<>(ReviewRating.class);
        for (ReviewRating rating : ReviewRating.values()) {
            Integer count = source.get(rating);
            if (count == null || count < 0) {
                throw new IllegalArgumentException("Missing or negative review count for rating " + rating);
            }
            copy.put(rating, count);
        }
        return Map.copyOf(copy);
    }

    /**
     * Validates that a milestone threshold list is non-null, non-empty, and
     * contains strictly ascending positive integers, returning an immutable copy.
     *
     * @param thresholds candidate threshold list
     * @param fieldName  descriptive field name for error messages
     * @return immutable list of thresholds
     */
    private static List<Integer> validateThresholds(List<Integer> thresholds, String fieldName) {
        Objects.requireNonNull(thresholds, fieldName + " must not be null");
        if (thresholds.isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be empty");
        }
        List<Integer> copy = List.copyOf(thresholds);
        int previous = 0;
        for (int threshold : copy) {
            if (threshold <= previous) {
                throw new IllegalArgumentException(
                        fieldName + " entries must be positive and strictly ascending, got: " + threshold);
            }
            previous = threshold;
        }
        return copy;
    }

    /**
     * Validates that an integer aggregate metric is non-negative.
     *
     * @param value     metric value to check
     * @param fieldName descriptive field name for error messages
     */
    private static void requireNonNegative(int value, String fieldName) {
        if (value < 0) {
            throw new IllegalArgumentException(fieldName + " must not be negative, got: " + value);
        }
    }
}
