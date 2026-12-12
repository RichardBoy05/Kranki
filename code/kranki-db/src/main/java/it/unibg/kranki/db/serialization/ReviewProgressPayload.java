package it.unibg.kranki.db.serialization;

import java.time.LocalDate;

/**
 * JSON serialization schema for
 * {@link it.unibg.kranki.core.model.ReviewProgress}.
 */
record ReviewProgressPayload(int repetitions, int intervalDays, double easeFactor, LocalDate dueDate,
        int lapses) {
}
