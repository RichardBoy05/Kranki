package it.unibg.kranki.core.dto;

/**
 * Immutable summary of today's study activity displayed in workspace overviews
 * and statistics.
 *
 * <p>
 * Requirements: REQ-21.
 * </p>
 *
 * @param reviewedToday        total review attempts recorded during the current
 *                             logical day
 * @param studyTimeTodayMillis active study time accumulated during the current
 *                             logical day in milliseconds
 */
public record DailyStudySummary(int reviewedToday, long studyTimeTodayMillis) {

    /**
     * Validates daily study summary invariants upon construction.
     */
    public DailyStudySummary {
        if (reviewedToday < 0) {
            throw new IllegalArgumentException("Reviewed count must not be negative");
        }
        if (studyTimeTodayMillis < 0) {
            throw new IllegalArgumentException("Study time must not be negative");
        }
    }
}
