package it.unibg.kranki.core.study;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.Flashcard;
import it.unibg.kranki.core.model.ReviewProgress;
import it.unibg.kranki.core.scheduling.SchedulingStrategy;
import it.unibg.kranki.core.types.ReviewRating;

/**
 * Pure, synchronous, in-memory runtime controller for a single study session on
 * a {@link Deck}.
 *
 * <p>
 * The session orders eligible cards at startup (due review cards followed by
 * new cards within the deck's remaining daily quota), maintains front/back
 * reveal state, delegates scheduling calculations to an injected
 * {@link SchedulingStrategy}, and tracks active per-card study time through a
 * clock-driven {@link StudyTimer}. Cards are resolved dynamically by identifier
 * from the underlying {@link Deck} so live content edits remain immediately
 * visible.
 * </p>
 *
 * <p>
 * Requirements: REQ-13, REQ-16, REQ-17, REQ-21.
 * </p>
 */
public final class StudySession {

    private final Deck deck;
    private final SchedulingStrategy strategy;
    private final LocalDate logicalToday;
    private final Clock clock;
    private final StudyTimer timer;
    private final Deque<String> cardQueue = new ArrayDeque<>();
    private final int initialCardCount;
    private int reviewedCount;
    private boolean backRevealed;

    /**
     * Starts a study session for {@code deck} on {@code logicalToday} using the
     * system UTC clock.
     *
     * @param deck         deck to study (must not be {@code null} or archived)
     * @param strategy     spaced-repetition scheduling strategy (must not be
     *                     {@code null})
     * @param logicalToday current logical study date adjusted for day rollover
     *                     (must not be {@code null})
     * @throws IllegalStateException if {@code deck} is archived
     * @throws NullPointerException  if any argument is {@code null}
     */
    public StudySession(Deck deck, SchedulingStrategy strategy, LocalDate logicalToday) {
        this(deck, strategy, logicalToday, Clock.systemUTC());
    }

    /**
     * Starts a study session for {@code deck} on {@code logicalToday} using an
     * explicit {@link Clock} for timestamps and active study timing.
     *
     * @param deck         deck to study (must not be {@code null} or archived)
     * @param strategy     spaced-repetition scheduling strategy (must not be
     *                     {@code null})
     * @param logicalToday current logical study date adjusted for day rollover
     *                     (must not be {@code null})
     * @param clock        clock used for review instants and the internal
     *                     {@link StudyTimer} (must not be {@code null})
     * @throws IllegalStateException if {@code deck} is archived
     * @throws NullPointerException  if any argument is {@code null}
     */
    public StudySession(Deck deck, SchedulingStrategy strategy, LocalDate logicalToday, Clock clock) {
        this.deck = Objects.requireNonNull(deck, "deck must not be null");
        this.strategy = Objects.requireNonNull(strategy, "strategy must not be null");
        this.logicalToday = Objects.requireNonNull(logicalToday, "logicalToday must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        if (deck.isArchived()) {
            throw new IllegalStateException("Cannot start a study session on an archived deck: " + deck.getId());
        }
        this.timer = new StudyTimer(this.clock);
        List<Flashcard> selectedCards = deck.selectCardsForStudy(logicalToday);
        for (Flashcard card : selectedCards) {
            cardQueue.addLast(card.getId());
        }
        this.initialCardCount = cardQueue.size();
        this.reviewedCount = 0;
        this.backRevealed = false;
        if (!cardQueue.isEmpty()) {
            this.timer.startCard();
        }
    }

    /**
     * Returns the identifier of the deck associated with this session.
     *
     * @return the deck UUID string
     */
    public String getDeckId() {
        return deck.getId();
    }

    /**
     * Returns the logical study date for which this session was created.
     *
     * @return the logical {@link LocalDate}
     */
    public LocalDate getLogicalToday() {
        return logicalToday;
    }

    /**
     * Returns whether no cards remain in the session queue (either all cards were
     * completed/removed or {@link #endSession()} was called).
     *
     * @return {@code true} if the session queue is empty, {@code false} otherwise
     */
    public boolean isCompleted() {
        return cardQueue.isEmpty();
    }

    /**
     * Returns the number of cards currently remaining in the session queue.
     *
     * @return remaining card count ({@code >= 0})
     */
    public int getRemainingCardCount() {
        return cardQueue.size();
    }

    /**
     * Returns how many cards currently remaining in the session queue are still in
     * the new (never-studied) state.
     *
     * @return remaining new card count in the queue ({@code >= 0})
     */
    public int getRemainingNewCount() {
        return countRemainingMatching(Flashcard::isNew);
    }

    /**
     * Returns how many cards currently remaining in the session queue are in the
     * due state (including new cards re-queued after {@link ReviewRating#AGAIN}).
     *
     * @return remaining due card count in the queue ({@code >= 0})
     */
    public int getRemainingDueCount() {
        return countRemainingMatching(card -> !card.isNew());
    }

    /**
     * Returns the total number of cards initially queued when this session started.
     *
     * @return initial card count ({@code >= 0})
     */
    public int getInitialCardCount() {
        return initialCardCount;
    }

    /**
     * Returns the number of cards positively completed during this session (rated
     * {@link ReviewRating#HARD}, {@link ReviewRating#GOOD}, or
     * {@link ReviewRating#EASY}). This count remains readable after
     * {@link #endSession()}.
     *
     * @return positively reviewed card count ({@code >= 0})
     */
    public int getReviewedCount() {
        return reviewedCount;
    }

    /**
     * Returns whether the answer side of the current flashcard has been revealed.
     *
     * @return {@code true} if revealed, {@code false} otherwise
     */
    public boolean isBackRevealed() {
        return backRevealed;
    }

    /**
     * Resolves and returns the live {@link Flashcard} currently at the front of the
     * session queue.
     *
     * @return the current {@link Flashcard}
     * @throws IllegalStateException if the session is completed or the queued card
     *                               is no longer present in the deck
     */
    public Flashcard getCurrentCard() {
        ensureActiveSession();
        String currentCardId = cardQueue.peekFirst();
        return deck.findCard(currentCardId).orElseThrow(
                () -> new IllegalStateException("Current flashcard no longer exists in deck: " + currentCardId));
    }

    /**
     * Reveals the answer side of the current flashcard so it can be rated. Calling
     * this method when the back is already revealed is a safe no-op.
     *
     * @throws IllegalStateException if the session is already completed
     */
    public void revealBack() {
        ensureActiveSession();
        backRevealed = true;
    }

    /**
     * Computes non-mutating scheduling previews for all four {@link ReviewRating}
     * options on the current flashcard using the injected
     * {@link SchedulingStrategy}.
     *
     * <p>
     * Requirements: REQ-13, REQ-16.
     * </p>
     *
     * @return unmodifiable map ordered by {@link ReviewRating} enum declaration
     * @throws IllegalStateException if the session is completed or the strategy
     *                               produces a progress without a due date
     */
    public Map<ReviewRating, IntervalPreview> previewIntervals() {
        Flashcard current = getCurrentCard();
        ReviewProgress currentProgress = current.getProgress();
        Map<ReviewRating, IntervalPreview> previews = new EnumMap<>(ReviewRating.class);
        for (ReviewRating rating : ReviewRating.values()) {
            ReviewProgress projected = strategy.schedule(currentProgress, rating, logicalToday);
            LocalDate nextDueDate = projected.getDueDate().orElseThrow(
                    () -> new IllegalStateException("Scheduled progress must define a due date for rating: " + rating));
            previews.put(rating, new IntervalPreview(rating, projected.getIntervalDays(), nextDueDate));
        }
        return Collections.unmodifiableMap(previews);
    }

    /**
     * Applies a user recall rating to the current flashcard, updates the underlying
     * {@link Deck}, consumes active study time from the timer, and advances the
     * session queue.
     *
     * <p>
     * Rating {@link ReviewRating#AGAIN} re-queues the card at the back of the
     * current session without incrementing {@link #getReviewedCount()}, while still
     * recording active study time in the returned {@link ReviewOutcome}. Any other
     * rating removes the card from the session queue and increments
     * {@link #getReviewedCount()}.
     * </p>
     *
     * <p>
     * Requirements: REQ-16, REQ-21.
     * </p>
     *
     * @param rating recall rating assigned by the user (must not be {@code null})
     * @return immutable {@link ReviewOutcome} describing the completed review step
     * @throws ValidationException   if the card is no longer found in the deck
     * @throws IllegalStateException if the session is completed, the back has not
     *                               been revealed yet, or the deck became archived
     * @throws NullPointerException  if {@code rating} is {@code null}
     */
    public ReviewOutcome rate(ReviewRating rating) throws ValidationException {
        Objects.requireNonNull(rating, "rating must not be null");
        ensureActiveSession();
        if (!backRevealed) {
            throw new IllegalStateException("Cannot rate flashcard before revealing its back");
        }
        Flashcard current = getCurrentCard();
        boolean wasNew = current.isNew();
        ReviewProgress nextProgress = strategy.schedule(current.getProgress(), rating, logicalToday);
        Instant now = clock.instant();

        deck.recordCardReview(current.getId(), nextProgress, logicalToday, now);

        long elapsedMillis = timer.consumeElapsedMillis();
        String currentCardId = cardQueue.removeFirst();
        boolean requeued = rating == ReviewRating.AGAIN;
        if (requeued) {
            cardQueue.addLast(currentCardId);
        } else {
            reviewedCount++;
        }
        backRevealed = false;
        if (!cardQueue.isEmpty()) {
            timer.startCard();
        }
        return new ReviewOutcome(currentCardId, rating, wasNew, requeued, nextProgress, elapsedMillis,
                cardQueue.isEmpty());
    }

    /**
     * Moves the current flashcard to the back of the session queue without mutating
     * deck or card progress, discards its partial timer count, hides the back, and
     * restarts the timer for the next card.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     *
     * @throws IllegalStateException if the session is already completed
     */
    public void skipCurrentCard() {
        ensureActiveSession();
        String skippedCardId = cardQueue.removeFirst();
        cardQueue.addLast(skippedCardId);
        backRevealed = false;
        timer.consumeElapsedMillis();
        timer.startCard();
    }

    /**
     * Removes the current flashcard from the session queue without mutating deck or
     * card state, discards its partial timer count, and starts timing the next card
     * if any remain. Intended for service-level actions such as bury, suspend, or
     * rescheduling to a future date.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     *
     * @throws IllegalStateException if the session is already completed
     */
    public void removeCurrentCardFromQueue() {
        ensureActiveSession();
        cardQueue.removeFirst();
        backRevealed = false;
        timer.consumeElapsedMillis();
        if (!cardQueue.isEmpty()) {
            timer.startCard();
        }
    }

    /**
     * Removes a specific flashcard from the session queue if present (for example,
     * a linked {@code REVERSED} twin affected by a card control action). If the
     * removed card is currently at the front of the queue, delegates to
     * {@link #removeCurrentCardFromQueue()}.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     *
     * @param cardId identifier of the flashcard to remove from the queue
     * @return {@code true} if the card was present and removed, {@code false}
     *         otherwise
     */
    public boolean removeCardFromQueue(String cardId) {
        if (cardId == null || cardId.isBlank() || cardQueue.isEmpty()) {
            return false;
        }
        String normalizedId = cardId.strip();
        if (normalizedId.equals(cardQueue.peekFirst())) {
            removeCurrentCardFromQueue();
            return true;
        }
        return cardQueue.remove(normalizedId);
    }

    /**
     * Resets the current card's front/back presentation and restarts its active
     * timer from zero without moving it from the front of the queue (useful after a
     * reset or same-day due-date override).
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     *
     * @throws IllegalStateException if the session is already completed
     */
    public void restartCurrentCard() {
        ensureActiveSession();
        backRevealed = false;
        timer.consumeElapsedMillis();
        timer.startCard();
    }

    /**
     * Gracefully ends the session early, clearing any remaining queued cards and
     * discarding partial timer state while preserving {@link #getReviewedCount()}
     * and all previously committed reviews.
     *
     * <p>
     * This operation is idempotent.
     * </p>
     */
    public void endSession() {
        cardQueue.clear();
        backRevealed = false;
        timer.consumeElapsedMillis();
    }

    /**
     * Pauses the internal {@link StudyTimer} (idempotent).
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     */
    public void pauseTimer() {
        timer.pause();
    }

    /**
     * Resumes the internal {@link StudyTimer} (idempotent).
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     */
    public void resumeTimer() {
        timer.resume();
    }

    /**
     * Returns whether the internal {@link StudyTimer} is currently paused or idle.
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     *
     * @return {@code true} if stopped, {@code false} if actively running
     */
    public boolean isTimerPaused() {
        return timer.isPaused();
    }

    /**
     * Returns the active elapsed study time recorded so far for the current card,
     * capped according to {@link StudyTimer#MAX_CARD_MILLIS}.
     *
     * <p>
     * Requirements: REQ-21.
     * </p>
     *
     * @return active elapsed milliseconds for the current card
     */
    public long getCurrentCardElapsedMillis() {
        return timer.getCurrentElapsedMillis();
    }

    private int countRemainingMatching(Predicate<Flashcard> predicate) {
        return (int) cardQueue.stream().map(deck::findCard).flatMap(Optional::stream).filter(predicate).count();
    }

    private void ensureActiveSession() {
        if (cardQueue.isEmpty()) {
            throw new IllegalStateException("Study session is already completed");
        }
    }
}
