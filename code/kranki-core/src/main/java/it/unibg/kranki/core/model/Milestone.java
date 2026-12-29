package it.unibg.kranki.core.model;

import java.util.List;

/**
 * Defines the permanent gamification milestone tracks and their tier unlock
 * thresholds.
 *
 * <p>
 * Each milestone track exposes five unlockable tiers ({@code 1..5}), with tier
 * {@code 0} representing a locked state prior to reaching the first threshold.
 * </p>
 *
 * <p>
 * Requirements: REQ-22.
 * </p>
 */
public enum Milestone {

    /** Cumulative lifetime flashcard reviews across all study sessions. */
    VOLUME(List.of(100, 500, 2_000, 5_000, 15_000)),

    /** All-time best consecutive daily review streak (in qualified days). */
    STREAK(List.of(7, 21, 50, 100, 365));

    private final List<Integer> thresholds;

    Milestone(List<Integer> thresholds) {
        this.thresholds = thresholds;
    }

    /**
     * Returns the immutable, ascending list of unlock thresholds for tiers
     * {@code 1..N}.
     *
     * @return unmodifiable list of milestone thresholds
     */
    public List<Integer> getThresholds() {
        return thresholds;
    }

    /**
     * Returns the highest unlockable tier index for this milestone track.
     *
     * @return maximum tier index ({@code 5})
     */
    public int getMaxTier() {
        return thresholds.size();
    }

    /**
     * Computes the unlocked progression tier ({@code 0..getMaxTier()}) for the
     * given accumulated metric value.
     *
     * @param value non-negative metric value
     * @return unlocked tier index
     * @throws IllegalArgumentException if {@code value} is negative
     */
    public int tierFor(int value) {
        requireNonNegative(value);
        int tier = 0;
        for (int threshold : thresholds) {
            if (value >= threshold) {
                tier++;
            }
        }
        return tier;
    }

    /**
     * Returns the threshold corresponding to the highest unlocked tier for
     * {@code value}, or {@code 0} when no tier has been unlocked yet.
     *
     * @param value non-negative metric value
     * @return unlocked target threshold ({@code 0} when {@code tier == 0})
     * @throws IllegalArgumentException if {@code value} is negative
     */
    public int unlockedTargetFor(int value) {
        int tier = tierFor(value);
        return tier == 0 ? 0 : thresholds.get(tier - 1);
    }

    /**
     * Returns the threshold of the next tier to reach for {@code value}, or the
     * maximum threshold when the highest tier has already been unlocked.
     *
     * @param value non-negative metric value
     * @return next target threshold (matches {@link #unlockedTargetFor(int)} at max
     *         tier)
     * @throws IllegalArgumentException if {@code value} is negative
     */
    public int nextTargetFor(int value) {
        int tier = tierFor(value);
        return tier >= thresholds.size() ? thresholds.getLast() : thresholds.get(tier);
    }

    /**
     * Validates that a milestone metric value is non-negative.
     *
     * @param value metric value to check
     */
    private static void requireNonNegative(int value) {
        if (value < 0) {
            throw new IllegalArgumentException("Milestone value must not be negative, got: " + value);
        }
    }
}
