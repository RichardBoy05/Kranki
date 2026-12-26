package it.unibg.kranki.db.serialization;

/**
 * JSON serialization schema for {@link it.unibg.kranki.core.model.DailyStats}.
 */
public record DailyStatsPayload(int againCount, int hardCount, int goodCount, int easyCount, long studyTimeMillis,
        boolean streakQualified) {

}
