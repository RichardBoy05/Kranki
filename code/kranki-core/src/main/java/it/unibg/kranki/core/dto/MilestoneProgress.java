package it.unibg.kranki.core.dto;

/**
 * Immutable progress snapshot for a single gamification milestone track.
 *
 * <p>
 * Requirements: REQ-22.
 * </p>
 *
 * @param tier           unlocked progression tier index (e.g., {@code 0..5})
 * @param currentValue   current accumulated metric value
 * @param unlockedTarget threshold of the highest unlocked milestone ({@code 0}
 *                       when {@code tier == 0})
 * @param nextTarget     threshold of the next milestone to reach (matches
 *                       {@code unlockedTarget} when maximum tier is reached)
 */
public record MilestoneProgress(int tier, int currentValue, int unlockedTarget, int nextTarget) {

    /**
     * Validates milestone progress invariants upon construction.
     */
    public MilestoneProgress {
        if (tier < 0 || currentValue < 0 || unlockedTarget < 0 || nextTarget < 0) {
            throw new IllegalArgumentException("Milestone values must not be negative");
        }
    }
}
