package it.unibg.kranki.core.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unibg.kranki.core.dto.CollectionStatsSnapshot;
import it.unibg.kranki.core.dto.DailyStudySummary;
import it.unibg.kranki.core.dto.GamificationSummary;
import it.unibg.kranki.core.dto.StatsOverview;
import it.unibg.kranki.core.dto.StudyCardView;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.fake.FakeLocalRepository;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.Flashcard;
import it.unibg.kranki.core.model.ReviewProgress;
import it.unibg.kranki.core.model.StudyStats;
import it.unibg.kranki.core.model.Workspace;
import it.unibg.kranki.core.observer.WorkspaceEvent;
import it.unibg.kranki.core.observer.WorkspaceEventType;
import it.unibg.kranki.core.observer.WorkspaceNotifier;
import it.unibg.kranki.core.types.CardFlag;
import it.unibg.kranki.core.types.CardStatus;
import it.unibg.kranki.core.types.CardType;
import it.unibg.kranki.core.types.ReviewRating;

/**
 * Orchestration unit tests for {@link StudyService} covering strategy wiring,
 * active-timer pause handling, persistence-before-notify ordering, streak
 * reconciliation, statistics overview scoping, and stale session detection.
 *
 * <p>
 * Requirements: REQ-13, REQ-14, REQ-16, REQ-17, REQ-21, REQ-22.
 * </p>
 */
class StudyServiceTest {

    private static final Instant INITIAL_INSTANT = Instant.parse("2026-10-15T10:00:00Z");
    private static final LocalDate LOGICAL_TODAY = LocalDate.of(2026, 10, 15);

    private MutableClock clock;
    private AppSession appSession;
    private WorkspaceNotifier notifier;
    private FakeLocalRepository localRepository;
    private Workspace workspace;
    private StudyStats studyStats;
    private StudyService studyService;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(INITIAL_INSTANT, ZoneOffset.UTC);
        appSession = new AppSession();
        notifier = new WorkspaceNotifier();
        localRepository = new FakeLocalRepository();
        workspace = new Workspace();
        studyStats = StudyStats.empty();
        appSession.open("user@unibg.it", workspace, studyStats);
        studyService = new StudyService(appSession, notifier, localRepository, clock);
    }

    /**
     * Ensures starting a study session fails for archived decks and decks with no
     * studyable flashcards today.
     *
     * <p>
     * Requirements: REQ-16.
     * </p>
     */
    @Test
    @DisplayName("REQ-16: startSession rejects archived and empty decks")
    void startSessionRejectsArchivedOrEmptyDecks() throws Exception {
        Deck empty = workspace.createDeck("Empty", INITIAL_INSTANT);
        Deck archived = workspace.createDeck("Archived", INITIAL_INSTANT);
        archived.addCard("Q", "A", CardType.BASIC, INITIAL_INSTANT);
        archived.archive(INITIAL_INSTANT);

        assertThrows(IllegalStateException.class, () -> studyService.startSession(empty.getId()));
        assertThrows(IllegalStateException.class, () -> studyService.startSession(archived.getId()));
        assertTrue(studyService.getCurrentCard().isEmpty());
    }

    /**
     * Verifies that {@link StudyService} wires {@code ExamModeScheduler} when a
     * deck has an exam deadline so projected review intervals never exceed the day
     * before the exam.
     *
     * <p>
     * Requirements: REQ-14, REQ-16.
     * </p>
     */
    @Test
    @DisplayName("REQ-14, REQ-16: startSession applies Exam Mode strategy when deadline is set")
    void startSessionAppliesExamModeStrategyWhenDeadlineIsSet() throws Exception {
        LocalDate deadline = LOGICAL_TODAY.plusDays(5);
        // Under standard SM-2, intervalDays=10 rated EASY yields ~33 days; Exam Mode
        // must cap at <= 4 days.
        Flashcard reviewCard = Flashcard.restore("exam-card", "Q", "A",
                new ReviewProgress(2, 10, 2.5, LOGICAL_TODAY, 0), CardType.BASIC, CardStatus.ACTIVE, null,
                CardFlag.NONE, Set.of(), null);
        Deck deck = Deck.restore("exam-deck", "Exam", List.of(reviewCard), INITIAL_INSTANT, null, deadline, false, 20,
                0, null);
        workspace.addImportedDeck(deck);

        studyService.startSession("exam-deck");

        StudyCardView view = studyService.getCurrentCard().orElseThrow();
        assertEquals(LOGICAL_TODAY, view.logicalToday());
        assertEquals(deadline, view.examDeadline());
        assertTrue(view.intervalPreviews().get(ReviewRating.EASY).toDays() <= 4L);
    }

    /**
     * Verifies that rating requires revealing the answer first, excludes paused
     * time from recorded duration, persists both deck and monthly statistics,
     * updates streak summaries, and keeps session review count after session end.
     *
     * <p>
     * Requirements: REQ-13, REQ-16, REQ-21, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-13, REQ-16, REQ-21, REQ-22: rate persists deck/stats and excludes pause time")
    void rateCurrentCardRequiresRevealPersistsDeckStatsStreakAndExcludesPausedTime() throws Exception {
        Flashcard dueCard = createDueCard("c1", "Q", "A");
        Deck deck = createDeckWithCards("study-deck", "Study", List.of(dueCard));
        workspace.addImportedDeck(deck);

        studyService.startSession("study-deck");
        assertThrows(IllegalStateException.class, () -> studyService.rateCurrentCard(ReviewRating.GOOD));
        assertEquals(0, localRepository.getSaveDeckCalls());
        assertEquals(0, localRepository.getSaveStatsCalls());

        studyService.revealAnswer();
        clock.advanceMillis(4_000L);
        studyService.pauseTimer();
        clock.advanceMillis(10_000L);
        studyService.resumeTimer();

        studyService.rateCurrentCard(ReviewRating.GOOD);

        assertEquals(1, localRepository.getSaveDeckCalls());
        Deck savedDeck = localRepository.getSavedDeck("study-deck").orElseThrow();
        assertTrue(savedDeck.getCardOrThrow("c1").getProgress().getDueDate().orElseThrow().isAfter(LOGICAL_TODAY));

        assertEquals(1, localRepository.getSaveStatsCalls());
        var savedToday = localRepository.getSavedStatsPartition(YearMonth.from(LOGICAL_TODAY)).get(LOGICAL_TODAY);
        assertEquals(1, savedToday.totalReviews());
        assertEquals(4_000L, savedToday.studyTimeMillis());
        assertTrue(savedToday.streakQualified());

        DailyStudySummary dailySummary = studyService.getDailyStudySummary();
        assertEquals(1, dailySummary.reviewedToday());
        assertEquals(4_000L, dailySummary.studyTimeTodayMillis());

        GamificationSummary gamification = studyService.getGamificationSummary();
        assertEquals(1, gamification.currentStreak());
        assertEquals(1, gamification.bestStreak());
        assertTrue(gamification.completedToday());

        assertTrue(studyService.getCurrentCard().isEmpty());
        studyService.endSession();
        assertEquals(1, studyService.getSessionReviewedCount());
    }

    /**
     * Ensures skipping a card advances the queue without persisting changes or
     * recording study statistics.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @Test
    @DisplayName("REQ-17: skipCurrentCard rotates queue without saving or recording stats")
    void skipCurrentCardAdvancesQueueWithoutPersistingOrRecordingStats() throws Exception {
        Deck deck = createDeckWithCards("skip-deck", "Skip",
                List.of(createDueCard("c1", "Q1", "A1"), createDueCard("c2", "Q2", "A2")));
        workspace.addImportedDeck(deck);

        studyService.startSession("skip-deck");
        studyService.skipCurrentCard();

        assertEquals("c2", studyService.getCurrentCard().orElseThrow().cardId());
        assertEquals(0, localRepository.getSaveDeckCalls());
        assertEquals(0, localRepository.getSaveStatsCalls());
        assertEquals(0, studyService.getDailyStudySummary().reviewedToday());
    }

    /**
     * Verifies that burying and suspending during a study session save the deck
     * before notifying observers and reconcile today's streak only once all active
     * due cards are cleared.
     *
     * <p>
     * Requirements: REQ-17, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-17, REQ-22: bury and suspend save before notify and reconcile streak")
    void buryAndSuspendPersistReconcileStreakAndNotifyAfterSave() throws Exception {
        Deck deck = createDeckWithCards("actions-deck", "Actions",
                List.of(createDueCard("c1", "Q1", "A1"), createDueCard("c2", "Q2", "A2")));
        workspace.addImportedDeck(deck);
        studyStats.recordReview(LOGICAL_TODAY, ReviewRating.GOOD, 1_500L, false);

        AtomicInteger verifiedNotifications = new AtomicInteger();
        notifier.addObserver(event -> {
            assertEquals(WorkspaceEventType.CARDS_CHANGED, event.type());
            assertEquals("actions-deck", event.deckId());
            // Saved deck must already reflect the mutation when the Pull observer fires.
            Deck saved = localRepository.getSavedDeck("actions-deck").orElseThrow();
            assertFalse(saved.getCards().isEmpty());
            verifiedNotifications.incrementAndGet();
        });

        studyService.startSession("actions-deck");
        studyService.buryCurrentCard();

        assertEquals(CardStatus.BURIED,
                localRepository.getSavedDeck("actions-deck").orElseThrow().getCardOrThrow("c1").getStatus());
        assertFalse(studyStats.isStreakCompletedOn(LOGICAL_TODAY));

        studyService.suspendCurrentCard();

        assertEquals(CardStatus.SUSPENDED,
                localRepository.getSavedDeck("actions-deck").orElseThrow().getCardOrThrow("c2").getStatus());
        assertTrue(studyStats.isStreakCompletedOn(LOGICAL_TODAY));
        assertTrue(localRepository.getSavedStatsPartition(YearMonth.from(LOGICAL_TODAY)).get(LOGICAL_TODAY)
                .streakQualified());
        assertEquals(2, verifiedNotifications.get());
        assertTrue(studyService.getCurrentCard().isEmpty());
    }

    /**
     * Verifies that assigning a flag persists the change and notifies observers
     * while keeping the current card at the front of the queue.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @Test
    @DisplayName("REQ-17: setCurrentCardFlag persists and notifies without advancing queue")
    void setCurrentCardFlagPersistsAndNotifiesWithoutAdvancingQueue() throws Exception {
        Deck deck = createDeckWithCards("flag-deck", "Flag", List.of(createDueCard("c1", "Q1", "A1")));
        workspace.addImportedDeck(deck);
        List<WorkspaceEvent> events = new ArrayList<>();
        notifier.addObserver(events::add);

        studyService.startSession("flag-deck");
        studyService.setCurrentCardFlag(CardFlag.RED);

        assertEquals("c1", studyService.getCurrentCard().orElseThrow().cardId());
        assertEquals(CardFlag.RED, studyService.getCurrentCard().orElseThrow().flag());
        assertEquals(CardFlag.RED,
                localRepository.getSavedDeck("flag-deck").orElseThrow().getCardOrThrow("c1").getFlag());
        assertEquals(1, events.size());
        assertEquals(WorkspaceEventType.CARDS_CHANGED, events.getFirst().type());
    }

    /**
     * Verifies due-date offset validation, queue retention for offset {@code 0},
     * queue removal and streak qualification for future offsets.
     *
     * <p>
     * Requirements: REQ-17, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-17, REQ-22: setCurrentCardDueDate validates bounds, updates queue and streak")
    void setCurrentCardDueDateHandlesBoundsQueueAndStreak() throws Exception {
        Deck deck = createDeckWithCards("due-deck", "Due", List.of(createDueCard("c1", "Q1", "A1")));
        workspace.addImportedDeck(deck);
        studyStats.recordReview(LOGICAL_TODAY, ReviewRating.GOOD, 1_000L, false);
        List<WorkspaceEvent> events = new ArrayList<>();
        notifier.addObserver(events::add);

        studyService.startSession("due-deck");

        ValidationException negativeError = assertThrows(ValidationException.class,
                () -> studyService.setCurrentCardDueDate(-1));
        assertEquals(ErrorCode.CARD_INVALID_DUE_DATE, negativeError.getErrorCode());

        ValidationException overflowError = assertThrows(ValidationException.class,
                () -> studyService.setCurrentCardDueDate(StudyService.MAX_DUE_DATE_OFFSET_DAYS + 1));
        assertEquals(ErrorCode.CARD_INVALID_DUE_DATE, overflowError.getErrorCode());

        studyService.setCurrentCardDueDate(0);
        assertEquals("c1", studyService.getCurrentCard().orElseThrow().cardId());
        assertFalse(studyStats.isStreakCompletedOn(LOGICAL_TODAY));

        studyService.setCurrentCardDueDate(5);
        assertTrue(studyService.getCurrentCard().isEmpty());
        assertEquals(LOGICAL_TODAY.plusDays(5), localRepository.getSavedDeck("due-deck").orElseThrow()
                .getCardOrThrow("c1").getProgress().getDueDate().orElseThrow());
        assertTrue(studyStats.isStreakCompletedOn(LOGICAL_TODAY));
        assertEquals(2, events.size());
    }

    /**
     * Verifies that resetting the active card reverts it to a new card, persists
     * the deck, notifies observers, and reconciles today's streak qualification.
     *
     * <p>
     * Requirements: REQ-17, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-17, REQ-22: resetCurrentCard reverts to new and reconciles streak")
    void resetCurrentCardRevertsToNewAndReconcilesStreak() throws Exception {
        Deck deck = createDeckWithCards("reset-deck", "Reset", List.of(createDueCard("c1", "Q1", "A1")));
        workspace.addImportedDeck(deck);
        studyStats.recordReview(LOGICAL_TODAY, ReviewRating.GOOD, 1_000L, false);
        List<WorkspaceEvent> events = new ArrayList<>();
        notifier.addObserver(events::add);

        studyService.startSession("reset-deck");
        studyService.resetCurrentCard();

        assertTrue(studyService.getCurrentCard().orElseThrow().newCard());
        assertTrue(localRepository.getSavedDeck("reset-deck").orElseThrow().getCardOrThrow("c1").isNew());
        assertTrue(studyStats.isStreakCompletedOn(LOGICAL_TODAY));
        assertEquals(1, events.size());
    }

    /**
     * Verifies that {@link StudyService#getStatsOverview(int)} filters only the
     * daily history series while preserving lifetime totals and computing a live
     * collection breakdown across active and archived decks.
     *
     * <p>
     * Requirements: REQ-21, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-21, REQ-22: getStatsOverview scopes history window and keeps lifetime totals")
    void getStatsOverviewScopesHistoryAndComputesLiveCollection() throws Exception {
        studyStats.recordReview(LOGICAL_TODAY.minusDays(10), ReviewRating.AGAIN, 3_000L, true);
        studyStats.recordReview(LOGICAL_TODAY, ReviewRating.GOOD, 2_000L, true);

        Flashcard newCard = Flashcard.restore("n1", "Q", "A", ReviewProgress.initial(), CardType.BASIC,
                CardStatus.ACTIVE, null, CardFlag.NONE, Set.of(), null);
        Flashcard suspended = Flashcard.restore("s1", "Q", "A", ReviewProgress.initial(), CardType.BASIC,
                CardStatus.SUSPENDED, null, CardFlag.NONE, Set.of(), null);
        Deck active = createDeckWithCards("active-deck", "Active", List.of(newCard, suspended));

        Flashcard reviewedInArchive = Flashcard.restore("r1", "Q", "A",
                new ReviewProgress(2, 6, 2.5, LOGICAL_TODAY.plusDays(3), 0), CardType.BASIC, CardStatus.ACTIVE, null,
                CardFlag.NONE, Set.of(), null);
        Deck archived = Deck.restore("archived-deck", "Archived", List.of(reviewedInArchive), INITIAL_INSTANT, null,
                null, true, 20, 0, null);
        workspace.addImportedDeck(active);
        workspace.addImportedDeck(archived);

        assertThrows(IllegalArgumentException.class, () -> studyService.getStatsOverview(0));

        StatsOverview overview = studyService.getStatsOverview(7);
        assertEquals(1, overview.dailyHistory().size());
        assertEquals(LOGICAL_TODAY, overview.dailyHistory().getFirst().date());
        assertEquals(2, overview.totalReviews());
        assertEquals(5_000L, overview.totalStudyTimeMillis());
        assertEquals(2, overview.activeStudyDays());

        CollectionStatsSnapshot collection = overview.collection();
        assertEquals(1, collection.activeDecksCount());
        assertEquals(1, collection.archivedDecksCount());
        assertEquals(3, collection.totalCardsCount());
        assertEquals(1, collection.newCardsCount());
        assertEquals(1, collection.reviewCardsCount());
        assertEquals(1, collection.suspendedCardsCount());
        assertEquals(0, collection.buriedCardsCount());
    }

    /**
     * Ensures that closing or replacing the active workspace invalidates any cached
     * study session so stale cards cannot leak across user sessions.
     *
     * <p>
     * Requirements: REQ-16.
     * </p>
     */
    @Test
    @DisplayName("REQ-16: session invalidates automatically when workspace changes")
    void sessionDetectsClosedOrReplacedWorkspace() throws Exception {
        Deck deck = createDeckWithCards("session-deck", "Session", List.of(createDueCard("c1", "Q1", "A1")));
        workspace.addImportedDeck(deck);
        studyService.startSession("session-deck");

        appSession.open("other@unibg.it", new Workspace(), StudyStats.empty());

        assertTrue(studyService.getCurrentCard().isEmpty());
        assertEquals(0, studyService.getSessionReviewedCount());
        assertThrows(IllegalStateException.class, studyService::revealAnswer);
    }

    private static Flashcard createDueCard(String id, String front, String back) throws ValidationException {
        return Flashcard.restore(id, front, back, new ReviewProgress(1, 2, 2.5, LOGICAL_TODAY, 0), CardType.BASIC,
                CardStatus.ACTIVE, null, CardFlag.NONE, Set.of(), null);
    }

    private static Deck createDeckWithCards(String id, String name, List<Flashcard> cards) throws ValidationException {
        return Deck.restore(id, name, cards, INITIAL_INSTANT, null, null, false, 20, 0, null);
    }

    /**
     * Simple mutable clock enabling deterministic timer assertions without sleeps.
     */
    private static final class MutableClock extends Clock {
        private Instant currentInstant;
        private final ZoneId zone;

        private MutableClock(Instant initialInstant, ZoneId zone) {
            this.currentInstant = initialInstant;
            this.zone = zone;
        }

        private void advanceMillis(long millis) {
            this.currentInstant = this.currentInstant.plusMillis(millis);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId newZone) {
            return new MutableClock(currentInstant, newZone);
        }

        @Override
        public Instant instant() {
            return currentInstant;
        }
    }
}
