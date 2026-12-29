package it.unibg.kranki.core.model;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import it.unibg.kranki.core.types.ReviewRating;

/**
 * Domain aggregate storing lifetime daily study statistics partitioned by
 * logical date and computing review aggregates and daily streaks.
 *
 * <p>
 * Entries are maintained in ascending chronological order and empty daily
 * records are omitted. Monthly partitions modified locally are tracked so
 * synchronization can detect unsynchronized changes.
 * </p>
 *
 * <p>
 * Requirements: REQ-02, REQ-21, REQ-22.
 * </p>
 */
public final class StudyStats {

    private static final String LOGICAL_DATE_NOT_NULL_MSG = "logicalDate must not be null";
    private static final String MONTH_NOT_NULL_MSG = "month must not be null";

    private final NavigableMap<LocalDate, DailyStats> dailyStats = new TreeMap<>();
    private final Set<YearMonth> dirtyPartitions = new TreeSet<>();

    private StudyStats() {
        // Use static factory methods empty() or restore().
    }

    /**
     * Creates an empty {@link StudyStats} aggregate with no recorded study days.
     *
     * @return new empty {@link StudyStats}
     */
    public static StudyStats empty() {
        return new StudyStats();
    }

    /**
     * Reconstructs a {@link StudyStats} aggregate from persisted daily records,
     * omitting any empty entries and initializing dirty partition tracking as
     * clean.
     *
     * @param persistedDailyStats map of persisted daily records (may be
     *                            {@code null} or empty)
     * @return restored {@link StudyStats}
     * @throws NullPointerException if {@code persistedDailyStats} contains a
     *                              {@code null} date key or {@code null} value
     */
    public static StudyStats restore(Map<LocalDate, DailyStats> persistedDailyStats) {
        StudyStats restored = new StudyStats();
        if (persistedDailyStats != null) {
            for (Map.Entry<LocalDate, DailyStats> entry : persistedDailyStats.entrySet()) {
                LocalDate date = Objects.requireNonNull(entry.getKey(), "Stats date must not be null");
                DailyStats stats = Objects.requireNonNull(entry.getValue(),
                        "Daily stats must not be null for date: " + date);
                if (!stats.isEmpty()) {
                    restored.dailyStats.put(date, stats);
                }
            }
        }
        return restored;
    }

    /**
     * Records a completed flashcard review on {@code logicalDate}, updating the
     * day's rating counter, active study time, and streak qualification, and
     * marking the corresponding monthly partition as modified locally.
     *
     * @param logicalDate     logical study date (must not be {@code null})
     * @param rating          recall rating assigned by the user (must not be
     *                        {@code null})
     * @param elapsedMillis   active study time in milliseconds ({@code >= 0})
     * @param streakQualified whether daily streak criteria are satisfied after this
     *                        review
     * @return updated immutable {@link DailyStats} for {@code logicalDate}
     * @throws IllegalArgumentException if {@code elapsedMillis} is negative or the
     *                                  updated daily total exceeds
     *                                  {@link Integer#MAX_VALUE}
     * @throws ArithmeticException      if any daily counter or duration overflows
     * @throws NullPointerException     if {@code logicalDate} or {@code rating} is
     *                                  {@code null}
     */
    public DailyStats recordReview(LocalDate logicalDate, ReviewRating rating, long elapsedMillis,
            boolean streakQualified) {
        Objects.requireNonNull(logicalDate, LOGICAL_DATE_NOT_NULL_MSG);
        DailyStats current = dailyStats.getOrDefault(logicalDate, DailyStats.empty());
        DailyStats updated = current.recordReview(rating, elapsedMillis, streakQualified);
        dailyStats.put(logicalDate, updated);
        dirtyPartitions.add(YearMonth.from(logicalDate));
        return updated;
    }

    /**
     * Reconciles the streak qualification flag for {@code logicalDate} when active
     * due-card counts change during the day (e.g., due to bury, suspend, forced due
     * date, or deck archival/deletion). Days with zero recorded reviews are never
     * modified.
     *
     * <p>
     * Requirements: REQ-02, REQ-22.
     * </p>
     *
     * @param logicalDate     logical study date to evaluate (must not be
     *                        {@code null})
     * @param streakQualified {@code true} if zero active due cards remain
     * @return {@code true} if the persisted flag changed and the partition should
     *         be saved, {@code false} otherwise
     * @throws NullPointerException if {@code logicalDate} is {@code null}
     */
    public boolean updateStreakQualification(LocalDate logicalDate, boolean streakQualified) {
        Objects.requireNonNull(logicalDate, LOGICAL_DATE_NOT_NULL_MSG);
        DailyStats existing = dailyStats.get(logicalDate);
        if (existing == null || existing.totalReviews() == 0) {
            return false;
        }
        DailyStats updated = existing.withStreakQualified(streakQualified);
        if (updated.equals(existing)) {
            return false;
        }
        dailyStats.put(logicalDate, updated);
        dirtyPartitions.add(YearMonth.from(logicalDate));
        return true;
    }

    /**
     * Computes the monthly partition that would result from recording the given
     * review on {@code logicalDate}, without mutating this aggregate or its dirty
     * partition tracking.
     *
     * <p>
     * Requirements: REQ-21, REQ-22.
     * </p>
     *
     * @param logicalDate     logical study date (must not be {@code null})
     * @param rating          recall rating assigned by the user (must not be
     *                        {@code null})
     * @param elapsedMillis   active study time in milliseconds ({@code >= 0})
     * @param streakQualified whether daily streak criteria are satisfied after this
     *                        review
     * @return unmodifiable chronologically ordered monthly partition preview
     * @throws IllegalArgumentException if {@code elapsedMillis} is negative or the
     *                                  updated daily total exceeds
     *                                  {@link Integer#MAX_VALUE}
     * @throws ArithmeticException      if any daily counter or duration overflows
     * @throws NullPointerException     if {@code logicalDate} or {@code rating} is
     *                                  {@code null}
     */
    public Map<LocalDate, DailyStats> previewReviewPartition(LocalDate logicalDate, ReviewRating rating,
            long elapsedMillis, boolean streakQualified) {
        Objects.requireNonNull(logicalDate, LOGICAL_DATE_NOT_NULL_MSG);
        DailyStats current = dailyStats.getOrDefault(logicalDate, DailyStats.empty());
        DailyStats updated = current.recordReview(rating, elapsedMillis, streakQualified);
        return copyPartitionWith(logicalDate, updated);
    }

    /**
     * Computes the monthly partition that would result from updating the streak
     * qualification flag on {@code logicalDate}, without mutating this aggregate or
     * its dirty partition tracking.
     *
     * <p>
     * Requirements: REQ-22.
     * </p>
     *
     * @param logicalDate     logical study date to evaluate (must not be
     *                        {@code null})
     * @param streakQualified {@code true} if zero active due cards remain
     * @return an {@link Optional} containing the updated monthly partition, or
     *         empty if the day has no reviews or the flag would remain unchanged
     * @throws NullPointerException if {@code logicalDate} is {@code null}
     */
    public Optional<Map<LocalDate, DailyStats>> previewStreakQualificationPartition(LocalDate logicalDate,
            boolean streakQualified) {
        Objects.requireNonNull(logicalDate, LOGICAL_DATE_NOT_NULL_MSG);
        DailyStats existing = dailyStats.get(logicalDate);
        if (existing == null || existing.totalReviews() == 0) {
            return Optional.empty();
        }
        DailyStats updated = existing.withStreakQualified(streakQualified);
        if (updated.equals(existing)) {
            return Optional.empty();
        }
        return Optional.of(copyPartitionWith(logicalDate, updated));
    }

    /**
     * Atomically validates and merges a monthly partition retrieved from remote
     * storage into this aggregate using {@link DailyStats#merge(DailyStats)}. If
     * any entry is invalid, no in-memory state is modified.
     *
     * @param month         target partition month (must not be {@code null})
     * @param remoteEntries remote daily records belonging to {@code month} (must
     *                      not be {@code null})
     * @return {@code true} if merging altered local statistics for {@code month},
     *         {@code false} if local state already contained all remote data
     * @throws IllegalArgumentException if any date key does not belong to
     *                                  {@code month} or merged totals exceed
     *                                  {@link Integer#MAX_VALUE}
     * @throws NullPointerException     if {@code month}, {@code remoteEntries}, or
     *                                  any key/value is {@code null}
     */
    public boolean mergePartition(YearMonth month, Map<LocalDate, DailyStats> remoteEntries) {
        Objects.requireNonNull(month, MONTH_NOT_NULL_MSG);
        Objects.requireNonNull(remoteEntries, "remoteEntries must not be null");
        Map<LocalDate, DailyStats> validated = validateRemotePartition(month, remoteEntries);
        boolean changed = false;
        for (Map.Entry<LocalDate, DailyStats> entry : validated.entrySet()) {
            if (mergeSingleDay(entry.getKey(), entry.getValue())) {
                changed = true;
            }
        }
        return changed;
    }

    /**
     * Marks a monthly partition as synchronized with remote storage.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     *
     * @param month synchronized partition month (must not be {@code null})
     * @throws NullPointerException if {@code month} is {@code null}
     */
    public void markPartitionSynced(YearMonth month) {
        Objects.requireNonNull(month, MONTH_NOT_NULL_MSG);
        dirtyPartitions.remove(month);
    }

    /**
     * Returns whether any monthly partition has local changes recorded in the
     * current session that have not yet been synchronized remotely.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     *
     * @return {@code true} if at least one partition is dirty
     */
    public boolean hasUnsyncedPartitions() {
        return !dirtyPartitions.isEmpty();
    }

    /**
     * Returns an unmodifiable, chronologically ordered snapshot of monthly
     * partitions modified locally since the last sync.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     *
     * @return unmodifiable set of dirty {@link YearMonth} partitions
     */
    public Set<YearMonth> getDirtyPartitions() {
        return Collections.unmodifiableSet(new TreeSet<>(dirtyPartitions));
    }

    /**
     * Finds the recorded daily statistics for {@code logicalDate}, if any.
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     *
     * @param logicalDate date to look up (must not be {@code null})
     * @return an {@link Optional} containing the {@link DailyStats} for that date
     * @throws NullPointerException if {@code logicalDate} is {@code null}
     */
    public Optional<DailyStats> findDailyStats(LocalDate logicalDate) {
        Objects.requireNonNull(logicalDate, LOGICAL_DATE_NOT_NULL_MSG);
        return Optional.ofNullable(dailyStats.get(logicalDate));
    }

    /**
     * Returns the recorded daily statistics for {@code logicalDate}, or
     * {@link DailyStats#empty()} if no study activity exists for that day.
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     *
     * @param logicalDate date to look up (must not be {@code null})
     * @return {@link DailyStats} for {@code logicalDate} (never {@code null})
     * @throws NullPointerException if {@code logicalDate} is {@code null}
     */
    public DailyStats getDailyStatsOrEmpty(LocalDate logicalDate) {
        return findDailyStats(logicalDate).orElse(DailyStats.empty());
    }

    /**
     * Returns an unmodifiable, chronologically ordered map containing all recorded
     * daily entries falling within {@code month}.
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     *
     * @param month partition month to extract (must not be {@code null})
     * @return unmodifiable map of dates in {@code month} to their
     *         {@link DailyStats}
     * @throws NullPointerException if {@code month} is {@code null}
     */
    public Map<LocalDate, DailyStats> getPartition(YearMonth month) {
        Objects.requireNonNull(month, MONTH_NOT_NULL_MSG);
        return unmodifiableOrderedCopy(dailyStats.subMap(month.atDay(1), true, month.atEndOfMonth(), true));
    }

    /**
     * Returns an unmodifiable, chronologically ordered set of all {@link YearMonth}
     * partitions that contain at least one recorded day.
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     *
     * @return unmodifiable set of available partition months
     */
    public Set<YearMonth> getAvailableMonths() {
        Set<YearMonth> months = new TreeSet<>();
        for (LocalDate date : dailyStats.keySet()) {
            months.add(YearMonth.from(date));
        }
        return Collections.unmodifiableSet(months);
    }

    /**
     * Returns an unmodifiable, chronologically ordered map of recorded daily
     * entries within the closed range {@code [fromInclusive, toInclusive]}.
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     *
     * @param fromInclusive inclusive start date (must not be {@code null})
     * @param toInclusive   inclusive end date (must not be {@code null} or before
     *                      {@code fromInclusive})
     * @return unmodifiable map of matching daily statistics
     * @throws IllegalArgumentException if {@code fromInclusive} is after
     *                                  {@code toInclusive}
     * @throws NullPointerException     if either bound is {@code null}
     */
    public Map<LocalDate, DailyStats> getHistoryRange(LocalDate fromInclusive, LocalDate toInclusive) {
        Objects.requireNonNull(fromInclusive, "fromInclusive must not be null");
        Objects.requireNonNull(toInclusive, "toInclusive must not be null");
        if (fromInclusive.isAfter(toInclusive)) {
            throw new IllegalArgumentException(
                    "Start date " + fromInclusive + " must not be after end date " + toInclusive);
        }
        return unmodifiableOrderedCopy(dailyStats.subMap(fromInclusive, true, toInclusive, true));
    }

    /**
     * Returns an unmodifiable, chronologically ordered snapshot of all recorded
     * daily statistics.
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     *
     * @return unmodifiable map of all daily statistics
     */
    public Map<LocalDate, DailyStats> getAllDailyStats() {
        return unmodifiableOrderedCopy(dailyStats);
    }

    /**
     * Computes the cumulative lifetime count of all flashcard reviews across all
     * recorded days.
     *
     * <p>
     * Requirements: REQ-21, REQ-22.
     * </p>
     *
     * @return total review count ({@code >= 0})
     * @throws ArithmeticException if the cumulative review count overflows
     *                             {@code int}
     */
    public int getTotalReviews() {
        int total = 0;
        for (DailyStats stats : dailyStats.values()) {
            total = Math.addExact(total, stats.totalReviews());
        }
        return total;
    }

    /**
     * Computes the cumulative lifetime active study time in milliseconds across all
     * recorded days.
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     *
     * @return total active study time in milliseconds ({@code >= 0})
     * @throws ArithmeticException if the cumulative duration overflows {@code long}
     */
    public long getTotalStudyTimeMillis() {
        long total = 0L;
        for (DailyStats stats : dailyStats.values()) {
            total = Math.addExact(total, stats.studyTimeMillis());
        }
        return total;
    }

    /**
     * Returns the number of distinct logical days with at least one recorded
     * review.
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     *
     * @return active study day count ({@code >= 0})
     */
    public int getActiveStudyDays() {
        int activeDays = 0;
        for (DailyStats stats : dailyStats.values()) {
            if (stats.totalReviews() > 0) {
                activeDays++;
            }
        }
        return activeDays;
    }

    /**
     * Computes cumulative review totals for every {@link ReviewRating} across all
     * recorded days.
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     *
     * @return unmodifiable map containing all four {@link ReviewRating} keys
     * @throws ArithmeticException if any rating subtotal overflows {@code int}
     */
    public Map<ReviewRating, Integer> getRatingTotals() {
        Map<ReviewRating, Integer> totals = new EnumMap<>(ReviewRating.class);
        for (ReviewRating rating : ReviewRating.values()) {
            totals.put(rating, 0);
        }
        for (DailyStats stats : dailyStats.values()) {
            for (ReviewRating rating : ReviewRating.values()) {
                totals.put(rating, Math.addExact(totals.get(rating), stats.countFor(rating)));
            }
        }
        return Collections.unmodifiableMap(totals);
    }

    /**
     * Checks whether the specified logical date qualified for the daily review
     * streak.
     *
     * <p>
     * Requirements: REQ-22.
     * </p>
     *
     * @param logicalDate logical date to check (must not be {@code null})
     * @return {@code true} if {@code logicalDate} has
     *         {@code streakQualified = true}
     * @throws NullPointerException if {@code logicalDate} is {@code null}
     */
    public boolean isStreakCompletedOn(LocalDate logicalDate) {
        return findDailyStats(logicalDate).map(DailyStats::streakQualified).orElse(false);
    }

    /**
     * Computes the all-time longest consecutive sequence of streak-qualified
     * logical days in the recorded history.
     *
     * <p>
     * Requirements: REQ-22.
     * </p>
     *
     * @return best historical streak in days ({@code >= 0})
     */
    public int computeBestStreak() {
        int bestStreak = 0;
        int runningStreak = 0;
        LocalDate previousQualifiedDate = null;
        for (Map.Entry<LocalDate, DailyStats> entry : dailyStats.entrySet()) {
            if (!entry.getValue().streakQualified()) {
                continue;
            }
            LocalDate currentDate = entry.getKey();
            runningStreak = (previousQualifiedDate != null && currentDate.equals(previousQualifiedDate.plusDays(1)))
                    ? runningStreak + 1
                    : 1;
            previousQualifiedDate = currentDate;
            if (runningStreak > bestStreak) {
                bestStreak = runningStreak;
            }
        }
        return bestStreak;
    }

    /**
     * Computes the active consecutive daily streak as of {@code logicalToday}. If
     * {@code logicalToday} is already qualified, counting starts from today;
     * otherwise, counting starts from {@code logicalToday.minusDays(1)} so an
     * ongoing streak remains alive while today's reviews are still pending.
     *
     * <p>
     * Requirements: REQ-22.
     * </p>
     *
     * @param logicalToday current logical study date (must not be {@code null})
     * @return active consecutive streak in days ({@code >= 0})
     * @throws NullPointerException if {@code logicalToday} is {@code null}
     */
    public int computeCurrentStreak(LocalDate logicalToday) {
        Objects.requireNonNull(logicalToday, "logicalToday must not be null");
        LocalDate cursor;
        if (isStreakCompletedOn(logicalToday)) {
            cursor = logicalToday;
        } else if (isStreakCompletedOn(logicalToday.minusDays(1))) {
            cursor = logicalToday.minusDays(1);
        } else {
            return 0;
        }
        int streak = 0;
        while (isStreakCompletedOn(cursor)) {
            streak++;
            cursor = cursor.minusDays(1);
        }
        return streak;
    }

    /**
     * Validates all entries in a remote partition upfront before mutating
     * {@link #dailyStats}, preserving failure atomicity.
     *
     * @param month         expected partition month
     * @param remoteEntries raw remote entries to validate
     * @return ordered map of valid non-empty remote daily records
     */
    private static Map<LocalDate, DailyStats> validateRemotePartition(YearMonth month,
            Map<LocalDate, DailyStats> remoteEntries) {
        Map<LocalDate, DailyStats> validated = new TreeMap<>();
        for (Map.Entry<LocalDate, DailyStats> entry : remoteEntries.entrySet()) {
            LocalDate date = Objects.requireNonNull(entry.getKey(), "Stats date must not be null");
            DailyStats remoteStats = Objects.requireNonNull(entry.getValue(),
                    "Remote daily stats must not be null for date: " + date);
            if (!YearMonth.from(date).equals(month)) {
                throw new IllegalArgumentException("Date " + date + " does not belong to partition " + month);
            }
            if (!remoteStats.isEmpty()) {
                validated.put(date, remoteStats);
            }
        }
        return validated;
    }

    /**
     * Merges a single non-empty remote day entry into {@link #dailyStats}.
     *
     * @param date        logical date key
     * @param remoteStats remote daily snapshot
     * @return {@code true} if local state changed
     */
    private boolean mergeSingleDay(LocalDate date, DailyStats remoteStats) {
        DailyStats existing = dailyStats.get(date);
        DailyStats merged = existing == null ? remoteStats : existing.merge(remoteStats);
        if (merged.equals(existing)) {
            return false;
        }
        dailyStats.put(date, merged);
        return true;
    }

    /**
     * Builds an unmodifiable chronologically ordered copy of the monthly partition
     * containing {@code logicalDate} with {@code updated} applied, without mutating
     * {@link #dailyStats}.
     *
     * @param logicalDate target logical date
     * @param updated     replacement {@link DailyStats} for {@code logicalDate}
     * @return unmodifiable preview of the resulting monthly partition
     */
    private Map<LocalDate, DailyStats> copyPartitionWith(LocalDate logicalDate, DailyStats updated) {
        YearMonth month = YearMonth.from(logicalDate);
        Map<LocalDate, DailyStats> copy = new TreeMap<>(
                dailyStats.subMap(month.atDay(1), true, month.atEndOfMonth(), true));
        copy.put(logicalDate, updated);
        return Collections.unmodifiableMap(copy);
    }

    /**
     * Creates an unmodifiable insertion-ordered snapshot copy of {@code source}.
     *
     * @param source ordered map to copy
     * @return unmodifiable copy preserving entry order
     */
    private static Map<LocalDate, DailyStats> unmodifiableOrderedCopy(Map<LocalDate, DailyStats> source) {
        if (source.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }
}
