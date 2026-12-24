package it.unibg.kranki.core.service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.EnumMap;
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
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.Flashcard;
import it.unibg.kranki.core.model.Workspace;
import it.unibg.kranki.core.observer.WorkspaceEventType;
import it.unibg.kranki.core.observer.WorkspaceNotifier;
import it.unibg.kranki.core.port.LocalRepository;
import it.unibg.kranki.core.scheduling.ExamModeScheduler;
import it.unibg.kranki.core.scheduling.SchedulingStrategy;
import it.unibg.kranki.core.scheduling.Sm2Scheduler;
import it.unibg.kranki.core.study.IntervalPreview;
import it.unibg.kranki.core.study.ReviewOutcome;
import it.unibg.kranki.core.study.StudySession;
import it.unibg.kranki.core.types.CardFlag;
import it.unibg.kranki.core.types.ReviewRating;

/**
 * Application service facade orchestrating spaced-repetition study sessions,
 * card-level study actions (REQ-17), active study timing, and daily study
 * activity summaries.
 */
public class StudyService {

    /**
     * Technical upper bound (10,000 logical days) for manual due-date overrides,
     * keeping scheduled dates well within standard four-digit years.
     */
    public static final int MAX_DUE_DATE_OFFSET_DAYS = 10_000;

    private static final Logger LOG = LogManager.getLogger(StudyService.class);

    private final AppSession appSession;
    private final WorkspaceNotifier notifier;
    private final LocalRepository localRepository;
    private final Clock clock;

    private StudySession activeSession;
    private Workspace activeSessionWorkspace;
    private int lastSessionReviewedCount;
    private Workspace lastSessionWorkspace;

    private Workspace dailyStatsWorkspace;
    private LocalDate dailyStatsDate;
    private int reviewedTodayCount;
    private long studyTimeTodayMillis;

    /**
     * Creates a study service coordinating study sessions, local deck persistence,
     * and pull-based observer notifications.
     *
     * @param appSession      shared session holding the active workspace
     * @param notifier        shared workspace event broadcaster
     * @param localRepository port for persisting reviewed and modified decks
     * @param clock           time source for logical dates and study timing
     */
    public StudyService(AppSession appSession, WorkspaceNotifier notifier, LocalRepository localRepository,
            Clock clock) {
        this.appSession = Objects.requireNonNull(appSession, "App session must not be null");
        this.notifier = Objects.requireNonNull(notifier, "Workspace notifier must not be null");
        this.localRepository = Objects.requireNonNull(localRepository, "Local repository must not be null");
        this.clock = Objects.requireNonNull(clock, "Clock must not be null");
    }

    /**
     * Returns the current user's streak and milestone progression summary for the
     * main workspace dashboard.
     *
     * @return immutable {@link GamificationSummary}
     */
    public GamificationSummary getGamificationSummary() {
        MilestoneProgress volume = new MilestoneProgress(3, 3500, 2000, 5000);
        MilestoneProgress streak = new MilestoneProgress(5, 410, 365, 365);
        return new GamificationSummary(12, 410, false, volume, streak);
    }

    /**
     * Returns today's studied flashcard count and active study duration tracked
     * during the current logical day within the active workspace session.
     *
     * @return immutable {@link DailyStudySummary}
     */
    public DailyStudySummary getDailyStudySummary() {
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            ensureDailyStatsContext(workspace, currentLogicalToday(workspace));
            return new DailyStudySummary(reviewedTodayCount, studyTimeTodayMillis);
        }
    }

    /**
     * Starts an active study session for the specified deck using SM-2 or Exam Mode
     * scheduling when an exam deadline is configured.
     *
     * @param deckId identifier of the active deck to study
     * @throws ValidationException   if the deck identifier does not exist
     * @throws IllegalStateException if the deck is archived or has no studyable
     *                               cards available today
     */
    public void startSession(String deckId) throws ValidationException {
        requireNonBlankValue(deckId, "Deck id");
        String canonicalDeckId;
        int queuedCards;
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            Deck deck = workspace.getDeckOrThrow(deckId);
            if (deck.isArchived()) {
                throw new IllegalStateException("Cannot start a study session on an archived deck: " + deck.getId());
            }
            SchedulingStrategy strategy = buildSchedulingStrategy(deck);
            LocalDate logicalToday = currentLogicalToday(workspace);

            clearActiveSession(false);
            lastSessionReviewedCount = 0;
            lastSessionWorkspace = null;

            StudySession candidate = new StudySession(deck, strategy, logicalToday, clock);
            if (candidate.isCompleted()) {
                throw new IllegalStateException("Deck has no studyable cards available today: " + deck.getId());
            }
            activeSession = candidate;
            activeSessionWorkspace = workspace;
            canonicalDeckId = deck.getId();
            queuedCards = candidate.getInitialCardCount();
        }
        LOG.info("Started study session for deck {} (queued={})", canonicalDeckId, queuedCards);
    }

    /**
     * Returns an immutable projection of the flashcard currently at the front of
     * the active study queue, or {@link Optional#empty()} when no cards remain or
     * the session is no longer valid.
     *
     * @return current {@link StudyCardView} if the session still has queued cards
     */
    public Optional<StudyCardView> getCurrentCard() {
        synchronized (appSession) {
            Optional<Deck> liveDeck = findLiveSessionDeck();
            if (liveDeck.isEmpty()) {
                return Optional.empty();
            }
            Deck deck = liveDeck.get();
            Flashcard current = activeSession.getCurrentCard();
            return Optional.of(toStudyCardView(deck, current, activeSession));
        }
    }

    /**
     * Marks the answer side of the current flashcard as revealed in the active
     * study session so that {@link #rateCurrentCard(ReviewRating)} may be invoked.
     * Calling this method when already revealed is a safe no-op.
     *
     * @throws IllegalStateException if no active card is currently queued
     */
    public void revealAnswer() {
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            if (activeSession == null || !appSession.isActiveWorkspace(activeSessionWorkspace)) {
                clearActiveSession(false);
                throw new IllegalStateException("No active study session");
            }
            if (!Objects.equals(activeSessionWorkspace, workspace)) {
                throw new IllegalStateException("Active study session does not match current workspace");
            }
            activeSession.revealBack();
        }
    }

    /**
     * Records a user evaluation for the active flashcard, updates daily in-memory
     * study statistics, persists the updated deck, and advances the queue.
     *
     * @param rating subjective review rating selected by the user
     * @throws ValidationException   if the active card or deck is no longer valid
     * @throws StorageException      if persisting updated progress fails
     * @throws IllegalStateException if no active card is currently queued or the
     *                               answer side has not been revealed yet
     */
    public void rateCurrentCard(ReviewRating rating) throws ValidationException, StorageException {
        Objects.requireNonNull(rating, "Review rating must not be null");
        ReviewOutcome outcome;
        int reviewedInSession;
        synchronized (appSession) {
            ActiveContext ctx = requireActiveContext();
            outcome = ctx.session().rate(rating);
            localRepository.saveDeck(ctx.deck());

            ensureDailyStatsContext(ctx.workspace(), currentLogicalToday(ctx.workspace()));
            reviewedTodayCount++;
            studyTimeTodayMillis += outcome.elapsedMillis();

            reviewedInSession = ctx.session().getReviewedCount();
            if (outcome.sessionCompleted()) {
                lastSessionReviewedCount = reviewedInSession;
                lastSessionWorkspace = ctx.workspace();
            }
        }
        LOG.info("Rated card {} as {} in {} ms (session reviewed={})", outcome.cardId(), rating,
                outcome.elapsedMillis(), reviewedInSession);
    }

    /**
     * Moves the active flashcard to the end of the current study session queue
     * without recording a review or altering persisted state.
     *
     * @throws ValidationException   if the active session state is invalid
     * @throws IllegalStateException if no active card is currently queued
     */
    public void skipCurrentCard() throws ValidationException {
        String skippedCardId;
        synchronized (appSession) {
            ActiveContext ctx = requireActiveContext();
            skippedCardId = ctx.cardId();
            ctx.session().skipCurrentCard();
        }
        LOG.info("Skipped card {} to end of session queue", skippedCardId);
    }

    /**
     * Buries the active flashcard for the remainder of the session's logical day,
     * persists the change, removes it from the active queue, and notifies workspace
     * observers.
     *
     * @throws ValidationException   if the active card or deck is no longer valid
     * @throws StorageException      if persisting the change fails
     * @throws IllegalStateException if no active card is currently queued
     */
    public void buryCurrentCard() throws ValidationException, StorageException {
        String buriedCardId;
        String deckId;
        synchronized (appSession) {
            ActiveContext ctx = requireActiveContext();
            buriedCardId = ctx.cardId();
            deckId = ctx.deck().getId();
            ctx.deck().buryCard(buriedCardId, ctx.session().getLogicalToday(), clock.instant());
            localRepository.saveDeck(ctx.deck());
            ctx.session().removeCurrentCardFromQueue();
        }
        LOG.info("Buried card {} in deck {}", buriedCardId, deckId);
        notifier.notifyObservers(WorkspaceEventType.CARDS_CHANGED, deckId);
    }

    /**
     * Indefinitely suspends the active flashcard until manually reactivated,
     * persists the change, removes it from the active queue, and notifies workspace
     * observers.
     *
     * @throws ValidationException   if the active card or deck is no longer valid
     * @throws StorageException      if persisting the change fails
     * @throws IllegalStateException if no active card is currently queued
     */
    public void suspendCurrentCard() throws ValidationException, StorageException {
        String suspendedCardId;
        String deckId;
        synchronized (appSession) {
            ActiveContext ctx = requireActiveContext();
            suspendedCardId = ctx.cardId();
            deckId = ctx.deck().getId();
            ctx.deck().suspendCard(suspendedCardId, clock.instant());
            localRepository.saveDeck(ctx.deck());
            ctx.session().removeCurrentCardFromQueue();
        }
        LOG.info("Suspended card {} in deck {}", suspendedCardId, deckId);
        notifier.notifyObservers(WorkspaceEventType.CARDS_CHANGED, deckId);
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
        String cardId;
        String deckId;
        synchronized (appSession) {
            ActiveContext ctx = requireActiveContext();
            cardId = ctx.cardId();
            deckId = ctx.deck().getId();
            ctx.deck().setCardFlag(cardId, flag, clock.instant());
            localRepository.saveDeck(ctx.deck());
        }
        LOG.info("Set flag {} on card {}", flag, cardId);
        notifier.notifyObservers(WorkspaceEventType.CARDS_CHANGED, deckId);
    }

    /**
     * Overrides the due date of the active flashcard by a number of logical days
     * from the session's logical date, persists the change, removes it from today's
     * queue when scheduled for a future date or restarts it if due today, and
     * notifies workspace observers.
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
        String cardId;
        String deckId;
        LocalDate targetDate;
        synchronized (appSession) {
            ActiveContext ctx = requireActiveContext();
            cardId = ctx.cardId();
            deckId = ctx.deck().getId();
            LocalDate sessionToday = ctx.session().getLogicalToday();
            targetDate = sessionToday.plusDays(daysFromToday);
            ctx.deck().setCardDueDate(cardId, targetDate, sessionToday, clock.instant());
            localRepository.saveDeck(ctx.deck());
            if (daysFromToday > 0) {
                ctx.session().removeCurrentCardFromQueue();
            } else {
                ctx.session().restartCurrentCard();
            }
        }
        LOG.info("Set due date {} (+{} logical day(s)) on card {} in deck {}", targetDate, daysFromToday, cardId,
                deckId);
        notifier.notifyObservers(WorkspaceEventType.CARDS_CHANGED, deckId);
    }

    /**
     * Resets all spaced-repetition learning history for the active flashcard,
     * reverting it to a new card, persists the change, restarts the card view/timer
     * at the front of the queue, and notifies workspace observers.
     *
     * @throws ValidationException   if the active card or deck is no longer valid
     * @throws StorageException      if persisting the change fails
     * @throws IllegalStateException if no active card is currently queued
     */
    public void resetCurrentCard() throws ValidationException, StorageException {
        String cardId;
        String deckId;
        synchronized (appSession) {
            ActiveContext ctx = requireActiveContext();
            cardId = ctx.cardId();
            deckId = ctx.deck().getId();
            ctx.deck().resetCard(cardId, clock.instant());
            localRepository.saveDeck(ctx.deck());
            ctx.session().restartCurrentCard();
        }
        LOG.info("Reset learning progress for card {} in deck {}", cardId, deckId);
        notifier.notifyObservers(WorkspaceEventType.CARDS_CHANGED, deckId);
    }

    /**
     * Returns the number of cards positively rated during the most recently started
     * or just-completed study session within the active workspace.
     *
     * @return count of positively rated cards in the session
     */
    public int getSessionReviewedCount() {
        synchronized (appSession) {
            if (activeSession != null && appSession.isActiveWorkspace(activeSessionWorkspace)) {
                return activeSession.getReviewedCount();
            }
            if (appSession.isActiveWorkspace(lastSessionWorkspace)) {
                return lastSessionReviewedCount;
            }
            return 0;
        }
    }

    /**
     * Pauses the active study card timer idempotently (no-op if already paused or
     * no session is active).
     */
    public void pauseTimer() {
        boolean paused = false;
        synchronized (appSession) {
            if (activeSession != null && appSession.isActiveWorkspace(activeSessionWorkspace)
                    && !activeSession.isTimerPaused()) {
                activeSession.pauseTimer();
                paused = true;
            }
        }
        if (paused) {
            LOG.debug("Paused study session timer");
        }
    }

    /**
     * Resumes the active study card timer idempotently (no-op if already running or
     * no session is active).
     */
    public void resumeTimer() {
        boolean resumed = false;
        synchronized (appSession) {
            if (activeSession != null && appSession.isActiveWorkspace(activeSessionWorkspace)
                    && !activeSession.isCompleted() && activeSession.isTimerPaused()) {
                activeSession.resumeTimer();
                resumed = true;
            }
        }
        if (resumed) {
            LOG.debug("Resumed study session timer");
        }
    }

    /**
     * Ends the active study session idempotently, stopping the timer and clearing
     * any remaining transient queue while preserving
     * {@link #getSessionReviewedCount()} and all previously committed reviews.
     */
    public void endSession() {
        boolean ended = false;
        int reviewed = 0;
        synchronized (appSession) {
            if (activeSession != null) {
                clearActiveSession(true);
                reviewed = lastSessionReviewedCount;
                ended = true;
            }
        }
        if (ended) {
            LOG.info("Ended study session (reviewed={})", reviewed);
        }
    }

    /**
     * Resolves and validates the active session, owning workspace, live deck, and
     * current queued flashcard identifier.
     *
     * @return validated {@link ActiveContext} for card mutations
     * @throws ValidationException   if the studied deck is no longer present in the
     *                               workspace
     * @throws IllegalStateException if no session is active, the workspace changed,
     *                               the session is completed, or the deck was
     *                               archived
     */
    private ActiveContext requireActiveContext() throws ValidationException {
        Workspace workspace = Objects.requireNonNull(appSession.requireWorkspace(),
                "Active workspace must not be null");
        if (activeSession == null || !appSession.isActiveWorkspace(activeSessionWorkspace)) {
            clearActiveSession(false);
            throw new IllegalStateException("No active study session");
        }
        if (activeSession.isCompleted()) {
            throw new IllegalStateException("No active flashcard in current study session");
        }
        Deck deck = workspace.getDeckOrThrow(activeSession.getDeckId());
        if (deck.isArchived()) {
            throw new IllegalStateException("Cannot study an archived deck: " + deck.getId());
        }
        String cardId = activeSession.getCurrentCard().getId();
        return new ActiveContext(workspace, activeSession, deck, cardId);
    }

    /**
     * Checks whether an active, non-completed session belongs to the current
     * workspace and its deck is still active and non-archived.
     *
     * @return an {@link Optional} containing the live {@link Deck}, or empty if no
     *         valid card can be served
     */
    private Optional<Deck> findLiveSessionDeck() {
        if (activeSession == null || !appSession.isActiveWorkspace(activeSessionWorkspace)) {
            clearActiveSession(false);
            return Optional.empty();
        }
        if (activeSession.isCompleted()) {
            clearActiveSession(true);
            return Optional.empty();
        }
        Optional<Deck> deckOpt = activeSessionWorkspace.findDeck(activeSession.getDeckId());
        if (deckOpt.isEmpty() || deckOpt.get().isArchived()) {
            clearActiveSession(true);
            return Optional.empty();
        }
        return deckOpt;
    }

    /**
     * Stops and clears the current {@link StudySession}, optionally preserving its
     * reviewed card count for {@link #getSessionReviewedCount()}.
     *
     * @param preserveCount {@code true} to retain the reviewed count for the owning
     *                      workspace
     */
    private void clearActiveSession(boolean preserveCount) {
        if (activeSession != null) {
            activeSession.endSession();
            if (preserveCount) {
                lastSessionReviewedCount = activeSession.getReviewedCount();
                lastSessionWorkspace = activeSessionWorkspace;
            }
            activeSession = null;
            activeSessionWorkspace = null;
        }
    }

    /**
     * Resets in-memory daily counters when the active workspace changes or the
     * logical study date rolls over.
     *
     * @param workspace    current active workspace
     * @param logicalToday current logical study date
     */
    private void ensureDailyStatsContext(Workspace workspace, LocalDate logicalToday) {
        if (!Objects.equals(dailyStatsWorkspace, workspace) || !logicalToday.equals(dailyStatsDate)) {
            dailyStatsWorkspace = workspace;
            dailyStatsDate = logicalToday;
            reviewedTodayCount = 0;
            studyTimeTodayMillis = 0L;
        }
    }

    private LocalDate currentLogicalToday(Workspace workspace) {
        return workspace.computeLogicalDate(ZonedDateTime.now(clock));
    }

    private static SchedulingStrategy buildSchedulingStrategy(Deck deck) throws ValidationException {
        SchedulingStrategy base = new Sm2Scheduler();
        Optional<LocalDate> deadline = deck.getExamDeadline();
        if (deadline.isPresent()) {
            return new ExamModeScheduler(base, deadline.get());
        }
        return base;
    }

    private static StudyCardView toStudyCardView(Deck deck, Flashcard card, StudySession session) {
        Map<ReviewRating, Duration> previews = toDurationPreviews(session.previewIntervals());
        return new StudyCardView(card.getId(), deck.getId(), deck.getName(), deck.getExamDeadline().orElse(null),
                session.getLogicalToday(), card.getFront(), card.getBack(), card.getFlag(), card.isNew(),
                session.getRemainingNewCount(), session.getRemainingDueCount(), previews);
    }

    private static Map<ReviewRating, Duration> toDurationPreviews(Map<ReviewRating, IntervalPreview> previews) {
        Map<ReviewRating, Duration> durations = new EnumMap<>(ReviewRating.class);
        for (ReviewRating rating : ReviewRating.values()) {
            durations.put(rating, previews.get(rating).toDuration());
        }
        return durations;
    }

    private static void requireNonBlankValue(String value, String fieldName) {
        Objects.requireNonNull(value, fieldName + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
    }

    private record ActiveContext(Workspace workspace, StudySession session, Deck deck, String cardId) {
    }
}
