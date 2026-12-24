package it.unibg.kranki.core.model;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import it.unibg.kranki.core.types.ReviewRating;

/**
 * Domain aggregate storing historical {@link DailyStats} partitioned by
 * {@link YearMonth} for incremental persistence, multi-device synchronization,
 * statistics reporting (REQ-21), and streak/milestone computation (REQ-22).
 */
public final class StudyStats {
    private final Map<YearMonth, Map<LocalDate, DailyStats>> partitions = new TreeMap<>();
    private final Set<YearMonth> dirtyMonths = new TreeSet<>();

    /**
     * Creates an empty {@link StudyStats} history with no recorded days.
     */
    public StudyStats() {
        // Starts with empty partitions
    }

    /**
     * Reconstructs a persisted {@link StudyStats} aggregate from monthly
     * partitions, validating that every date belongs to its enclosing
     * {@link YearMonth} partition.
     *
     * @param persistedPartitions map of monthly partitions (may be {@code null} or
     *                            empty)
     * @return reconstructed {@link StudyStats}
     * @throws IllegalArgumentException if any date does not belong to its
     *                                  partition's {@link YearMonth}
     * @throws NullPointerException     if any month key, date key, or
     *                                  {@link DailyStats} value is {@code null}
     */
    public static StudyStats restore(Map<YearMonth, Map<LocalDate, DailyStats>> persistedPartitions) {
        StudyStats stats = new StudyStats();
        if (persistedPartitions == null || persistedPartitions.isEmpty()) {
            return stats;
        }
        for (Map.Entry<YearMonth, Map<LocalDate, DailyStats>> monthEntry : persistedPartitions.entrySet()) {
            YearMonth month = Objects.requireNonNull(monthEntry.getKey(), "Partition month must not be null");
            Map<LocalDate, DailyStats> days = monthEntry.getValue();
            if (days == null || days.isEmpty()) {
                continue;
            }
            for (Map.Entry<LocalDate, DailyStats> dayEntry : days.entrySet()) {
                stats.putValidatedDay(month, dayEntry.getKey(), dayEntry.getValue());
            }
        }
        return stats;
    }

    /**
     * Returns the {@link DailyStats} recorded for {@code logicalDate}, or
     * {@link DailyStats#empty()} if no activity was recorded on that date.
     *
     * @param logicalDate logical study date to look up (must not be {@code null})
     * @return stored {@link DailyStats} or {@link DailyStats#empty()}
     * @throws NullPointerException if {@code logicalDate} is {@code null}
     */
    public DailyStats getDay(LocalDate logicalDate) {
        Objects.requireNonNull(logicalDate, "logicalDate must not be null");
        Map<LocalDate, DailyStats> monthDays = partitions.get(YearMonth.from(logicalDate));
        if (monthDays == null) {
            return DailyStats.empty();
        }
        return monthDays.getOrDefault(logicalDate, DailyStats.empty());
    }

    /**
     * Returns an unmodifiable chronologically ordered snapshot of the specified
     * monthly partition, or an empty map if no activity exists in that month.
     *
     * @param month target {@link YearMonth} partition (must not be {@code null})
     * @return unmodifiable sorted map of daily statistics for {@code month}
     * @throws NullPointerException if {@code month} is {@code null}
     */
    public Map<LocalDate, DailyStats> getPartition(YearMonth month) {
        Objects.requireNonNull(month, "month must not be null");
        Map<LocalDate, DailyStats> monthDays = partitions.get(month);
        if (monthDays == null || monthDays.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new TreeMap<>(monthDays));
    }

    /**
     * Returns an unmodifiable chronologically ordered set of months that contain at
     * least one recorded day.
     *
     * @return unmodifiable sorted set of {@link YearMonth} keys
     */
    public Set<YearMonth> getMonths() {
        return Collections.unmodifiableSet(new TreeSet<>(partitions.keySet()));
    }

    /**
     * Returns a deep unmodifiable snapshot of all non-empty monthly partitions,
     * preserving chronological ordering of months and dates.
     *
     * @return unmodifiable map of monthly partitions
     */
    public Map<YearMonth, Map<LocalDate, DailyStats>> getPartitionsSnapshot() {
        Map<YearMonth, Map<LocalDate, DailyStats>> copy = new TreeMap<>();
        for (Map.Entry<YearMonth, Map<LocalDate, DailyStats>> entry : partitions.entrySet()) {
            copy.put(entry.getKey(), Collections.unmodifiableMap(new TreeMap<>(entry.getValue())));
        }
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Returns an unmodifiable chronologically ordered map of all recorded days
     * across all months.
     *
     * @return unmodifiable sorted map of all recorded {@link DailyStats}
     */
    public Map<LocalDate, DailyStats> getAllDays() {
        Map<LocalDate, DailyStats> all = new TreeMap<>();
        for (Map<LocalDate, DailyStats> monthDays : partitions.values()) {
            all.putAll(monthDays);
        }
        return Collections.unmodifiableMap(all);
    }

    /**
     * Returns the cumulative number of reviews recorded across the entire study
     * history.
     *
     * @return total historical review count ({@code >= 0})
     */
    public int getTotalReviews() {
        int total = 0;
        for (Map<LocalDate, DailyStats> monthDays : partitions.values()) {
            for (DailyStats daily : monthDays.values()) {
                total += daily.totalReviews();
            }
        }
        return total;
    }

    /**
     * Returns the cumulative active study duration recorded across the entire study
     * history in milliseconds.
     *
     * @return total historical study time in milliseconds ({@code >= 0})
     */
    public long getTotalStudyTimeMillis() {
        long total = 0L;
        for (Map<LocalDate, DailyStats> monthDays : partitions.values()) {
            for (DailyStats daily : monthDays.values()) {
                total += daily.studyTimeMillis();
            }
        }
        return total;
    }

    /**
     * Computes the current active daily review streak up to {@code logicalToday}.
     * If {@code logicalToday} is not yet qualified, counts backward from
     * {@code logicalToday.minusDays(1)} so yesterday's ongoing streak remains
     * visible while today is still in progress.
     *
     * @param logicalToday current logical study date (must not be {@code null})
     * @return number of consecutive streak-qualified days ({@code >= 0})
     * @throws NullPointerException if {@code logicalToday} is {@code null}
     */
    public int computeCurrentStreak(LocalDate logicalToday) {
        Objects.requireNonNull(logicalToday, "logicalToday must not be null");
        LocalDate cursor = getDay(logicalToday).streakQualified() ? logicalToday : logicalToday.minusDays(1);
        int streak = 0;
        while (getDay(cursor).streakQualified()) {
            streak++;
            cursor = cursor.minusDays(1);
        }
        return streak;
    }

    /**
     * Computes the highest consecutive daily streak ever achieved across all
     * recorded history.
     *
     * @return longest consecutive streak in days ({@code >= 0})
     */
    public int computeBestStreak() {
        int best = 0;
        int running = 0;
        LocalDate previousQualified = null;
        for (Map<LocalDate, DailyStats> monthDays : partitions.values()) {
            for (Map.Entry<LocalDate, DailyStats> entry : monthDays.entrySet()) {
                if (!entry.getValue().streakQualified()) {
                    continue;
                }
                LocalDate currentDate = entry.getKey();
                running = (previousQualified != null && currentDate.equals(previousQualified.plusDays(1))) ? running + 1
                        : 1;
                previousQualified = currentDate;
                if (running > best) {
                    best = running;
                }
            }
        }
        return best;
    }

    /**
     * Records a single flashcard review attempt on {@code logicalDate}, marks its
     * monthly partition as modified, and returns the affected {@link YearMonth}.
     *
     * @param logicalDate   logical study date (must not be {@code null})
     * @param rating        rating assigned by the user (must not be {@code null})
     * @param elapsedMillis active study duration in milliseconds ({@code >= 0})
     * @return the modified {@link YearMonth} partition
     * @throws IllegalArgumentException if {@code elapsedMillis} is negative
     * @throws NullPointerException     if {@code logicalDate} or {@code rating} is
     *                                  {@code null}
     */
    public YearMonth recordReview(LocalDate logicalDate, ReviewRating rating, long elapsedMillis) {
        Objects.requireNonNull(logicalDate, "logicalDate must not be null");
        YearMonth month = YearMonth.from(logicalDate);
        DailyStats updated = getDay(logicalDate).recordReview(rating, elapsedMillis);
        partitions.computeIfAbsent(month, _ -> new TreeMap<>()).put(logicalDate, updated);
        dirtyMonths.add(month);
        return month;
    }

    /**
     * Updates the {@code streakQualified} flag for {@code logicalDate} if needed.
     * Qualification requires at least one recorded review on {@code logicalDate};
     * passing {@code true} on a day with zero reviews has no effect.
     *
     * @param logicalDate logical study date (must not be {@code null})
     * @param qualified   whether all active due cards are cleared on
     *                    {@code logicalDate}
     * @return an {@link Optional} containing the modified {@link YearMonth} if the
     *         stored flag changed, or empty if unchanged
     * @throws NullPointerException if {@code logicalDate} is {@code null}
     */
    public Optional<YearMonth> updateStreakQualified(LocalDate logicalDate, boolean qualified) {
        Objects.requireNonNull(logicalDate, "logicalDate must not be null");
        DailyStats current = getDay(logicalDate);
        boolean effectiveQualified = qualified && current.totalReviews() > 0;
        if (current.streakQualified() == effectiveQualified) {
            return Optional.empty();
        }
        YearMonth month = YearMonth.from(logicalDate);
        DailyStats updated = current.withStreakQualified(effectiveQualified);
        partitions.computeIfAbsent(month, _ -> new TreeMap<>()).put(logicalDate, updated);
        dirtyMonths.add(month);
        return Optional.of(month);
    }

    /**
     * Merges remote monthly partitions into this local aggregate using
     * {@link DailyStats#mergeWith(DailyStats)} and returns the set of months whose
     * local data changed and must be persisted.
     *
     * @param remotePartitions remote monthly partitions downloaded from cloud
     *                         storage (may be {@code null} or empty)
     * @return unmodifiable sorted set of locally changed {@link YearMonth} keys
     * @throws IllegalArgumentException if any remote date does not match its
     *                                  partition's {@link YearMonth}
     * @throws NullPointerException     if any month key, date key, or
     *                                  {@link DailyStats} entry is {@code null}
     */
    public Set<YearMonth> mergeRemotePartitions(Map<YearMonth, Map<LocalDate, DailyStats>> remotePartitions) {
        if (remotePartitions == null || remotePartitions.isEmpty()) {
            return Set.of();
        }
        Set<YearMonth> changedMonths = new TreeSet<>();
        for (Map.Entry<YearMonth, Map<LocalDate, DailyStats>> monthEntry : remotePartitions.entrySet()) {
            YearMonth month = Objects.requireNonNull(monthEntry.getKey(), "Partition month must not be null");
            if (mergeMonthPartition(month, monthEntry.getValue())) {
                changedMonths.add(month);
            }
        }
        return Collections.unmodifiableSet(changedMonths);
    }

    /**
     * Returns whether at least one monthly partition was modified in memory since
     * the last load or synchronization confirmation.
     *
     * @return {@code true} if unsynchronized in-memory changes exist
     */
    public boolean hasUnsyncedChanges() {
        return !dirtyMonths.isEmpty();
    }

    /**
     * Clears in-memory unsynchronized flags after remote synchronization succeeds.
     */
    public void markAllSynced() {
        dirtyMonths.clear();
    }

    /**
     * Merges a single remote monthly map into the local partition.
     *
     * @param month      target month key
     * @param remoteDays remote daily entries for {@code month}
     * @return {@code true} if at least one day changed locally
     */
    private boolean mergeMonthPartition(YearMonth month, Map<LocalDate, DailyStats> remoteDays) {
        if (remoteDays == null || remoteDays.isEmpty()) {
            return false;
        }
        boolean monthChanged = false;
        for (Map.Entry<LocalDate, DailyStats> dayEntry : remoteDays.entrySet()) {
            LocalDate date = validateDateInMonth(month, dayEntry.getKey());
            DailyStats remoteDaily = Objects.requireNonNull(dayEntry.getValue(),
                    "DailyStats must not be null for date: " + date);
            if (remoteDaily.isEmpty()) {
                continue;
            }
            DailyStats localDaily = getDay(date);
            DailyStats merged = localDaily.mergeWith(remoteDaily);
            if (!merged.equals(localDaily)) {
                partitions.computeIfAbsent(month, _ -> new TreeMap<>()).put(date, merged);
                monthChanged = true;
            }
        }
        return monthChanged;
    }

    private void putValidatedDay(YearMonth month, LocalDate rawDate, DailyStats rawStats) {
        LocalDate date = validateDateInMonth(month, rawDate);
        DailyStats daily = Objects.requireNonNull(rawStats, "DailyStats must not be null for date: " + date);
        if (!daily.isEmpty()) {
            partitions.computeIfAbsent(month, _ -> new TreeMap<>()).put(date, daily);
        }
    }

    private static LocalDate validateDateInMonth(YearMonth expectedMonth, LocalDate date) {
        Objects.requireNonNull(date, "Date key must not be null");
        if (!YearMonth.from(date).equals(expectedMonth)) {
            throw new IllegalArgumentException("Date " + date + " does not belong to stats partition " + expectedMonth);
        }
        return date;
    }
}
