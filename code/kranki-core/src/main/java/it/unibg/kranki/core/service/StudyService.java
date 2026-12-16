package it.unibg.kranki.core.service;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.dto.DailyStudySummary;
import it.unibg.kranki.core.dto.GamificationSummary;
import it.unibg.kranki.core.dto.MilestoneProgress;
import it.unibg.kranki.core.dto.StudyCardView;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.observer.WorkspaceEventType;
import it.unibg.kranki.core.observer.WorkspaceNotifier;
import it.unibg.kranki.core.types.CardFlag;
import it.unibg.kranki.core.types.ReviewRating;

/**
 * Application service facade managing spaced-repetition study sessions, study
 * statistics, streaks, and milestone progression.
 */
public class StudyService {

    private static final Logger LOG = LogManager.getLogger(StudyService.class);

    private final WorkspaceNotifier notifier;
    private final Deque<StudyCardView> activeQueue = new ArrayDeque<>();
    private int sessionReviewedCount;
    private boolean timerRunning;
    private boolean answerRevealed;
    private int smokeReviewedToday = 12;
    private long smokeStudyTimeTodayMillis = Duration.ofMinutes(9).plusSeconds(45).toMillis();
    /**
     * Technical upper bound (10,000 logical days) for manual due-date overrides,
     * keeping scheduled dates well within standard four-digit years.
     */
    public static final int MAX_DUE_DATE_OFFSET_DAYS = 10_000;

    /**
     * Creates a study service publishing card state mutations through the shared
     * workspace notifier.
     *
     * @param notifier shared workspace event broadcaster
     */
    public StudyService(WorkspaceNotifier notifier) {
        this.notifier = Objects.requireNonNull(notifier, "Workspace notifier must not be null");
    }

    /**
     * Returns the current user's streak and milestone progression summary for the
     * main workspace dashboard.
     *
     * @return immutable {@link GamificationSummary}
     */
    public synchronized GamificationSummary getGamificationSummary() {
        MilestoneProgress volume = new MilestoneProgress(3, 3500 + smokeReviewedToday - 12, 2000, 5000);
        MilestoneProgress streak = new MilestoneProgress(5, 410, 365, 365);
        return new GamificationSummary(12, 410, false, volume, streak);
    }

    /**
     * Returns today's studied flashcard count and active study duration.
     *
     * @return immutable {@link DailyStudySummary}
     */
    public synchronized DailyStudySummary getDailyStudySummary() {
        return new DailyStudySummary(smokeReviewedToday, smokeStudyTimeTodayMillis);
    }

    /**
     * Starts an active study session for the specified deck.
     *
     * @param deckId identifier of the active deck to study
     * @throws ValidationException   if the deck identifier does not exist
     * @throws IllegalStateException if the deck is archived or has no studyable
     *                               cards available today
     */
    public void startSession(String deckId) throws ValidationException {
        requireNonBlankValue(deckId, "Deck id");
        synchronized (this) {
            if ("deck-sistemi".equals(deckId) || "deck-analisi".equals(deckId)) {
                throw new IllegalStateException("Deck is archived or has no studyable cards today: " + deckId);
            }
            activeQueue.clear();
            activeQueue.addAll(buildSmokeCardsForDeck(deckId));
            sessionReviewedCount = 0;
            answerRevealed = false;
            timerRunning = true;
        }
        LOG.info("Started temporary test study session for deck {}", deckId);
    }

    /**
     * Returns an immutable projection of the flashcard currently at the front of
     * the active study queue, or {@link Optional#empty()} when no cards remain.
     *
     * @return current {@link StudyCardView} if the session still has queued cards
     */
    public synchronized Optional<StudyCardView> getCurrentCard() {
        StudyCardView head = activeQueue.peekFirst();
        if (head == null) {
            return Optional.empty();
        }
        int newRemaining = 0;
        int dueRemaining = 0;
        for (StudyCardView card : activeQueue) {
            if (card.newCard()) {
                newRemaining++;
            } else {
                dueRemaining++;
            }
        }
        return Optional.of(new StudyCardView(head.cardId(), head.deckId(), head.deckName(), head.examDeadline(),
                head.question(), head.answer(), head.flag(), head.newCard(), newRemaining, dueRemaining,
                head.intervalPreviews()));
    }

    /**
     * Marks the answer side of the current flashcard as revealed in the active
     * study session so that {@link #rateCurrentCard(ReviewRating)} may be invoked.
     * Calling this method when already revealed is a safe no-op.
     *
     * @throws IllegalStateException if no active card is currently queued
     */
    public synchronized void revealAnswer() {
        requireCurrentCard();
        answerRevealed = true;
    }

    /**
     * Records a user evaluation for the active flashcard, stops and records its
     * effective study duration, persists updated progress, and advances the queue.
     *
     * @param rating subjective review rating selected by the user
     * @throws ValidationException   if the active card or deck is no longer valid
     * @throws StorageException      if persisting updated progress fails
     * @throws IllegalStateException if no active card is currently queued or the
     *                               answer side has not been revealed yet
     */
    public void rateCurrentCard(ReviewRating rating) throws ValidationException, StorageException {
        Objects.requireNonNull(rating, "Review rating must not be null");
        StudyCardView rated;
        synchronized (this) {
            rated = requireCurrentCard();
            if (!answerRevealed) {
                throw new IllegalStateException("Cannot rate flashcard before revealing its back");
            }
            activeQueue.removeFirst();
            answerRevealed = false;
            smokeReviewedToday++;
            smokeStudyTimeTodayMillis += 35_000L;
            if (rating == ReviewRating.AGAIN) {
                StudyCardView requeued = new StudyCardView(rated.cardId(), rated.deckId(), rated.deckName(),
                        rated.examDeadline(), rated.question(), rated.answer(), rated.flag(), false,
                        rated.remainingNewCount(), rated.remainingDueCount(), createDueCardIntervals());
                activeQueue.addLast(requeued);
            } else {
                sessionReviewedCount++;
            }
        }
        LOG.info("Rated card {} as {} (session reviewed={})", rated.cardId(), rating, sessionReviewedCount);
    }

    /**
     * Moves the active flashcard to the end of the current study session queue
     * without recording a review or altering persisted state.
     *
     * @throws ValidationException   if the active session state is invalid
     * @throws IllegalStateException if no active card is currently queued
     */
    public void skipCurrentCard() throws ValidationException {
        StudyCardView skipped;
        synchronized (this) {
            skipped = requireCurrentCard();
            activeQueue.removeFirst();
            activeQueue.addLast(skipped);
            answerRevealed = false;
        }
        LOG.info("Skipped card {} to end of session queue", skipped.cardId());
    }

    /**
     * Buries the active flashcard for the remainder of the current logical day,
     * removes it from the active queue, persists the change, and notifies workspace
     * observers.
     *
     * @throws ValidationException   if the active card or deck is no longer valid
     * @throws StorageException      if persisting the change fails
     * @throws IllegalStateException if no active card is currently queued
     */
    public void buryCurrentCard() throws ValidationException, StorageException {
        StudyCardView buried;
        synchronized (this) {
            buried = requireCurrentCard();
            activeQueue.removeFirst();
            answerRevealed = false;
        }
        LOG.info("Buried card {} in deck {}", buried.cardId(), buried.deckId());
        notifier.notifyObservers(WorkspaceEventType.CARDS_CHANGED, buried.deckId());
    }

    /**
     * Indefinitely suspends the active flashcard until manually reactivated,
     * removes it from the active queue, persists the change, and notifies workspace
     * observers.
     *
     * @throws ValidationException   if the active card or deck is no longer valid
     * @throws StorageException      if persisting the change fails
     * @throws IllegalStateException if no active card is currently queued
     */
    public void suspendCurrentCard() throws ValidationException, StorageException {
        StudyCardView suspended;
        synchronized (this) {
            suspended = requireCurrentCard();
            activeQueue.removeFirst();
            answerRevealed = false;
        }
        LOG.info("Suspended card {} in deck {}", suspended.cardId(), suspended.deckId());
        notifier.notifyObservers(WorkspaceEventType.CARDS_CHANGED, suspended.deckId());
    }

    /**
     * Updates the visual {@link CardFlag} assigned to the active flashcard,
     * persists the change, and notifies workspace observers.
     *
     * @param flag new visual flag (must not be {@code null})
     * @throws ValidationException   if the active card or deck is no longer valid
     * @throws StorageException      if persisting the change fails
     * @throws IllegalStateException if no active card is currently queued
     */
    public void setCurrentCardFlag(CardFlag flag) throws ValidationException, StorageException {
        Objects.requireNonNull(flag, "Card flag must not be null");
        StudyCardView updated;
        synchronized (this) {
            StudyCardView current = requireCurrentCard();
            activeQueue.removeFirst();
            updated = new StudyCardView(current.cardId(), current.deckId(), current.deckName(), current.examDeadline(),
                    current.question(), current.answer(), flag, current.newCard(), current.remainingNewCount(),
                    current.remainingDueCount(), current.intervalPreviews());
            activeQueue.addFirst(updated);
        }
        LOG.info("Set flag {} on card {}", flag, updated.cardId());
        notifier.notifyObservers(WorkspaceEventType.CARDS_CHANGED, updated.deckId());
    }

    /**
     * Overrides the due date of the active flashcard by a number of logical days
     * from today, removing it from today's queue when scheduled for a future date,
     * persists the change, and notifies workspace observers.
     *
     * @param daysFromToday non-negative offset in logical days from today
     *                      ({@code 0} = today, {@code 1} = tomorrow)
     * @throws ValidationException   if {@code daysFromToday} is negative or exceeds
     *                               the technical date ceiling
     *                               ({@link ErrorCode#CARD_INVALID_DUE_DATE}), or
     *                               the card/deck is missing
     * @throws StorageException      if persisting the change fails
     * @throws IllegalStateException if no active card is currently queued
     */
    public void setCurrentCardDueDate(int daysFromToday) throws ValidationException, StorageException {
        if (daysFromToday < 0 || daysFromToday > MAX_DUE_DATE_OFFSET_DAYS) {
            throw new ValidationException(ErrorCode.CARD_INVALID_DUE_DATE,
                    "Due date offset must be between 0 and " + MAX_DUE_DATE_OFFSET_DAYS + " days");
        }
        StudyCardView current;
        synchronized (this) {
            current = requireCurrentCard();
            if (daysFromToday > 0) {
                activeQueue.removeFirst();
            }
            answerRevealed = false;
        }
        LocalDate targetDate = LocalDate.now().plusDays(daysFromToday);
        LOG.info("Set due date {} (+{} logical day(s)) on card {} in deck {}", targetDate, daysFromToday,
                current.cardId(), current.deckId());
        notifier.notifyObservers(WorkspaceEventType.CARDS_CHANGED, current.deckId());
    }

    /**
     * Resets all spaced-repetition learning history for the active flashcard,
     * reverting it to a new card, persists the change, and notifies workspace
     * observers.
     *
     * @throws ValidationException   if the active card or deck is no longer valid
     * @throws StorageException      if persisting the change fails
     * @throws IllegalStateException if no active card is currently queued
     */
    public void resetCurrentCard() throws ValidationException, StorageException {
        StudyCardView resetCard;
        synchronized (this) {
            StudyCardView current = requireCurrentCard();
            activeQueue.removeFirst();
            resetCard = new StudyCardView(current.cardId(), current.deckId(), current.deckName(),
                    current.examDeadline(), current.question(), current.answer(), current.flag(), true,
                    current.remainingNewCount(), current.remainingDueCount(), createNewCardIntervals());
            activeQueue.addFirst(resetCard);
            answerRevealed = false;
        }
        LOG.info("Reset learning progress for card {} in deck {}", resetCard.cardId(), resetCard.deckId());
        notifier.notifyObservers(WorkspaceEventType.CARDS_CHANGED, resetCard.deckId());
    }

    /**
     * Returns the number of cards rated during the most recently started study
     * session.
     *
     * @return count of rated cards in the session
     */
    public synchronized int getSessionReviewedCount() {
        return sessionReviewedCount;
    }

    /**
     * Pauses the active study card timer idempotently (no-op if already paused or
     * no session is active).
     */
    public synchronized void pauseTimer() {
        if (timerRunning) {
            timerRunning = false;
            LOG.debug("Paused study session timer");
        }
    }

    /**
     * Resumes the active study card timer idempotently (no-op if already running or
     * no session is active).
     */
    public synchronized void resumeTimer() {
        if (!activeQueue.isEmpty() && !timerRunning) {
            timerRunning = true;
            LOG.debug("Resumed study session timer");
        }
    }

    /**
     * Ends the active study session idempotently, stopping the timer and clearing
     * any remaining transient queue without discarding completed reviews.
     */
    public synchronized void endSession() {
        if (!activeQueue.isEmpty() || timerRunning) {
            activeQueue.clear();
            answerRevealed = false;
            timerRunning = false;
            LOG.info("Ended study session (reviewed={})", sessionReviewedCount);
        }
    }

    private StudyCardView requireCurrentCard() {
        StudyCardView head = activeQueue.peekFirst();
        if (head == null) {
            throw new IllegalStateException("No active flashcard in current study session");
        }
        return head;
    }

    private static List<StudyCardView> buildSmokeCardsForDeck(String deckId) {
        if ("deck-algoritmi".equals(deckId)) {
            return List.of(new StudyCardView("card-algo-1", deckId, "Algoritmi e Strutture Dati", null,
                    "Qual e' la complessita' nel caso medio di **QuickSort**?",
                    "Caso medio: $O(n \\log n)$, spazio ausiliario $O(\\log n)$.\n\n```java\nint pivot = partition(arr, low, high);\n```",
                    CardFlag.BLUE, false, 2, 2, createDueCardIntervals()),
                    new StudyCardView("card-algo-2", deckId, "Algoritmi e Strutture Dati", null,
                            "Ogni nodo ha chiave $\\le$ di quelle dei suoi figli", "Invariante di un **Min-Heap**",
                            CardFlag.RED, false, 2, 1, createDueCardIntervals()),
                    new StudyCardView("card-algo-3", deckId, "Algoritmi e Strutture Dati", null,
                            "Elenca le principali proprieta' di un grafo aciclico diretto (**DAG**).", "",
                            CardFlag.NONE, true, 2, 0, createNewCardIntervals()),
                    new StudyCardView("card-algo-4", deckId, "Algoritmi e Strutture Dati", null,
                            "Qual e' la complessita' della ricerca binaria su un array ordinato?",
                            "$O(\\log n)$ nel caso peggiore e medio.", CardFlag.ORANGE, true, 1, 0,
                            createNewCardIntervals()));
        }
        if ("deck-ingegneria".equals(deckId)) {
            LocalDate examDate = LocalDate.now().plusDays(5);
            return List.of(new StudyCardView("card-ing-1", deckId, "Ingegneria del Software", examDate,
                    "Che cos'e' la **Legge di Demetra**?",
                    "Un modulo dovrebbe comunicare **solo con i suoi collaboratori diretti**, evitando catene come `a.getB().getC().doX()`.",
                    CardFlag.GREEN, false, 2, 1, createDueCardIntervals()),
                    new StudyCardView("card-ing-2", deckId, "Ingegneria del Software", examDate,
                            "Come si calcola la metrica di instabilita' di Martin $I$ per un package?",
                            "$$I = \\frac{C_e}{C_e + C_a} \\in [0, 1]$$\n\n- $C_e$: accoppiamento efferente\n- $C_a$: accoppiamento afferente",
                            CardFlag.TURQUOISE, true, 2, 0, createNewCardIntervals()),
                    new StudyCardView("card-ing-3", deckId, "Ingegneria del Software", examDate,
                            "Che differenza c'e' tra **coesione** e **accoppiamento**?",
                            "- **Coesione:** forza del legame interno tra elementi dello stesso modulo (da massimizzare).\n- **Accoppiamento:** forza delle dipendenze tra moduli distinti (da minimizzare).",
                            CardFlag.PURPLE, true, 1, 0, createNewCardIntervals()));
        }
        return List.of(new StudyCardView("smoke-card-1", deckId, "Smoke Test Deck", null,
                "Carta di prova per il mazzo `" + deckId + "`", "Risposta di prova con formula $E = mc^2$.",
                CardFlag.NONE, true, 1, 0, createNewCardIntervals()));
    }

    private static Map<ReviewRating, Duration> createNewCardIntervals() {
        Map<ReviewRating, Duration> map = new EnumMap<>(ReviewRating.class);
        map.put(ReviewRating.AGAIN, Duration.ZERO);
        map.put(ReviewRating.HARD, Duration.ofDays(1));
        map.put(ReviewRating.GOOD, Duration.ofDays(2));
        map.put(ReviewRating.EASY, Duration.ofDays(4));
        return Map.copyOf(map);
    }

    private static Map<ReviewRating, Duration> createDueCardIntervals() {
        Map<ReviewRating, Duration> map = new EnumMap<>(ReviewRating.class);
        map.put(ReviewRating.AGAIN, Duration.ZERO);
        map.put(ReviewRating.HARD, Duration.ofDays(2));
        map.put(ReviewRating.GOOD, Duration.ofDays(5));
        map.put(ReviewRating.EASY, Duration.ofDays(12));
        return Map.copyOf(map);
    }

    private static void requireNonBlankValue(String value, String fieldName) {
        Objects.requireNonNull(value, fieldName + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
    }
}
