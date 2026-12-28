package it.unibg.kranki.db.serialization;

/**
 * JSON serialization schema for {@link it.unibg.kranki.core.model.DailyStats}.
 *
 * <p>
 * Requirements: REQ-02, REQ-21, REQ-22.
 * </p>
 */
record DailyStatsPayload(int againCount, int hardCount, int goodCount, int easyCount, long studyTimeMillis,
        boolean streakQualified) {

}
