package it.unibg.kranki.core.dto;

import java.util.Objects;

/**
 * Immutable summary of the user's daily streak and milestone progression shown
 * on the main workspace dashboard.
 *
 * <p>
 * Requirements: REQ-22.
 * </p>
 *
 * @param currentStreak   consecutive qualified study days up to today
 * @param bestStreak      highest consecutive streak ever achieved
 * @param completedToday  {@code true} if today's streak goal is already met (at
 *                        least one review today and zero remaining active due
 *                        cards)
 * @param volumeMilestone progression snapshot for total reviewed flashcards
 * @param streakMilestone progression snapshot for consecutive streak milestones
 */
public record GamificationSummary(int currentStreak, int bestStreak, boolean completedToday,
        MilestoneProgress volumeMilestone, MilestoneProgress streakMilestone) {

    /**
     * Validates gamification summary invariants upon construction.
     */
    public GamificationSummary {
        if (currentStreak < 0 || bestStreak < 0) {
            throw new IllegalArgumentException("Streak values must not be negative");
        }
        Objects.requireNonNull(volumeMilestone, "Volume milestone must not be null");
        Objects.requireNonNull(streakMilestone, "Streak milestone must not be null");
    }
}
