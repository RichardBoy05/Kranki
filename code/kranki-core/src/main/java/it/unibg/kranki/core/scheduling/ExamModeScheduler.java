package it.unibg.kranki.core.scheduling;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.model.ReviewProgress;
import it.unibg.kranki.core.types.ReviewRating;

/**
 * Deterministic {@link SchedulingStrategy} implementation for exam-constrained
 * study, applying the Delegation pattern over an underlying base scheduler.
 *
 * <p>
 * Every scheduling calculation first delegates to the underlying strategy to
 * obtain updated repetitions, lapses, ease factor, and natural interval, then
 * progressively compresses positive intervals using the harmonic saturation
 * formula {@code (I * D) / (I + D)}, where {@code D} is the number of days
 * remaining until the day before {@code examDeadline} (so all scheduled reviews
 * land strictly before the exam date).
 * </p>
 *
 * <p>
 * Boundary handling rules (with {@code daysUntilExam} as days from
 * {@code logicalToday} to {@code examDeadline} and
 * {@code D = daysUntilExam - 1}):
 * </p>
 * <ul>
 * <li>When {@code daysUntilExam < 0} (exam date already passed), falls back
 * transparently to the delegate's uncompressed result.</li>
 * <li>When {@code daysUntilExam == 0} or {@code daysUntilExam == 1} (exam day or
 * exam eve, {@code D <= 0}), forces {@code intervalDays = 0} and
 * {@code dueDate = logicalToday} while preserving updated metadata.</li>
 * <li>When {@code daysUntilExam >= 2} ({@code D >= 1}) and the delegate
 * schedules {@code 0} days ({@link ReviewRating#AGAIN}), keeps the card due
 * today ({@code 0} days).</li>
 * <li>When {@code daysUntilExam >= 2} ({@code D >= 1}) and the delegate
 * schedules at least {@code 1} day, compresses the interval into {@code [1, D]}
 * so positive ratings always advance by at least one day while landing at most
 * on {@code examDeadline.minusDays(1)}.</li>
 * </ul>
 */
public final class ExamModeScheduler implements SchedulingStrategy {

    private static final int SAME_DAY_INTERVAL_DAYS = 0;
    private static final int MIN_POSITIVE_INTERVAL_DAYS = 1;

    private final SchedulingStrategy delegate;
    private final LocalDate examDeadline;

    /**
     * Creates an exam-mode scheduler wrapping the given base strategy for a fixed
     * exam deadline.
     *
     * @param delegate     underlying base scheduler (must not be {@code null})
     * @param examDeadline target exam date (must not be {@code null})
     * @throws NullPointerException if {@code delegate} is {@code null}
     * @throws ValidationException  if {@code examDeadline} is {@code null}
     */
    public ExamModeScheduler(SchedulingStrategy delegate, LocalDate examDeadline) throws ValidationException {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
        if (examDeadline == null) {
            throw new ValidationException(ErrorCode.DECK_INVALID_EXAM_DEADLINE, "Exam deadline must not be null");
        }
        this.examDeadline = examDeadline;
    }

    /** {@inheritDoc} */
    @Override
    public ReviewProgress schedule(ReviewProgress current, ReviewRating rating, LocalDate logicalToday) {
        Objects.requireNonNull(current, "current must not be null");
        Objects.requireNonNull(rating, "rating must not be null");
        Objects.requireNonNull(logicalToday, "logicalToday must not be null");

        ReviewProgress baseResult = delegate.schedule(current, rating, logicalToday);
        long daysUntilExam = ChronoUnit.DAYS.between(logicalToday, examDeadline);

        if (daysUntilExam < 0) {
            return baseResult;
        }

        long remainingPrepDays = daysUntilExam - 1;
        if (remainingPrepDays <= 0) {
            return withInterval(baseResult, SAME_DAY_INTERVAL_DAYS, logicalToday);
        }
        if (baseResult.getIntervalDays() == 0) {
            return baseResult;
        }

        int compressedInterval = compressIntervalDays(baseResult.getIntervalDays(), remainingPrepDays);
        return withInterval(baseResult, compressedInterval, logicalToday);
    }

    private static int compressIntervalDays(int baseInterval, long remainingPrepDays) {
        double rawCompressed = ((double) baseInterval * remainingPrepDays)
                / ((double) baseInterval + remainingPrepDays);
        long rounded = Math.round(rawCompressed);
        int maxAllowedDays = (int) Math.min(remainingPrepDays, Integer.MAX_VALUE);
        return Math.clamp(rounded, MIN_POSITIVE_INTERVAL_DAYS, maxAllowedDays);
    }

    private static ReviewProgress withInterval(ReviewProgress baseResult, int intervalDays, LocalDate logicalToday) {
        LocalDate nextDueDate = logicalToday.plusDays(intervalDays);
        return new ReviewProgress(baseResult.getRepetitions(), intervalDays, baseResult.getEaseFactor(), nextDueDate,
                baseResult.getLapses());
    }
}