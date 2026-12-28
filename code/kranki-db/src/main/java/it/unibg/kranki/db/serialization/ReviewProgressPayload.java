package it.unibg.kranki.db.serialization;

import java.time.LocalDate;

/**
 * JSON serialization schema for
 * {@link it.unibg.kranki.core.model.ReviewProgress}.
 *
 * <p>
 * Requirements: REQ-02, REQ-04.
 * </p>
 */
record ReviewProgressPayload(int repetitions, int intervalDays, double easeFactor, LocalDate dueDate, int lapses) {
}
