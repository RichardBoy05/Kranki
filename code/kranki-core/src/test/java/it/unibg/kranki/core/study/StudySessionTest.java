package it.unibg.kranki.core.study;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.Flashcard;
import it.unibg.kranki.core.model.ReviewProgress;
import it.unibg.kranki.core.model.Workspace;
import it.unibg.kranki.core.scheduling.SchedulingStrategy;
import it.unibg.kranki.core.types.CardType;
import it.unibg.kranki.core.types.ReviewRating;

/**
 * Unit tests for {@link StudySession}, {@link IntervalPreview}, and
 * {@link ReviewOutcome} covering queue ordering, interval previews, rating
 * transitions, REQ-17 queue operations, and active timing.
 *
 * <p>
 * Requirements: REQ-13, REQ-16, REQ-17, REQ-21.
 * </p>
 */
class StudySessionTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 15);
    private static final Instant T0 = Instant.parse("2026-10-15T10:00:00Z");

    private static final SchedulingStrategy FIXED_STRATEGY = (current, rating, logicalToday) -> {
        int days = switch (rating) {
        case AGAIN -> 0;
        case HARD -> 1;
        case GOOD -> 2;
        case EASY -> 4;
        };
        int nextReps = rating == ReviewRating.AGAIN ? 0 : current.getRepetitions() + 1;
        return new ReviewProgress(nextReps, days, current.getEaseFactor(), logicalToday.plusDays(days),
                current.getLapses());
    };

    /**
     * Verifies queue startup ordering (due cards before new cards), archived deck
     * rejection, empty-deck completion state, and {@code null} constructor guards.
     *
     * <p>
     * Requirements: REQ-16.
     * </p>
     */
    @Test
    @DisplayName("REQ-16: Session queues due before new cards, handles empty decks, and rejects archived decks")
    void constructorOrdersDueBeforeNewAndGuardsInvalidDecks() throws ValidationException {
        Workspace workspace = new Workspace();
        Deck emptyDeck = workspace.createDeck("Empty", T0);
        StudySession emptySession = new StudySession(emptyDeck, FIXED_STRATEGY, TODAY);
        assertTrue(emptySession.isCompleted());
        assertTrue(emptySession.isTimerPaused());
        assertEquals(0, emptySession.getInitialCardCount());
        assertEquals(emptyDeck.getId(), emptySession.getDeckId());
        assertEquals(TODAY, emptySession.getLogicalToday());

        Deck archivedDeck = workspace.createDeck("Archived", T0);
        archivedDeck.archive(T0);
        assertThrows(IllegalStateException.class, () -> new StudySession(archivedDeck, FIXED_STRATEGY, TODAY));
        assertThrows(NullPointerException.class, () -> new StudySession(null, FIXED_STRATEGY, TODAY));
        assertThrows(NullPointerException.class, () -> new StudySession(emptyDeck, null, TODAY));
        assertThrows(NullPointerException.class, () -> new StudySession(emptyDeck, FIXED_STRATEGY, null));

        Deck activeDeck = workspace.createDeck("Algorithms", T0);
        Flashcard newCard = activeDeck.addCard("New Q", "New A", CardType.BASIC, T0).getFirst();
        Flashcard dueCard = activeDeck.addCard("Due Q", "Due A", CardType.BASIC, T0).getFirst();
        activeDeck.setCardDueDate(dueCard.getId(), TODAY, TODAY, T0);

        StudySession session = new StudySession(activeDeck, FIXED_STRATEGY, TODAY, new MutableClock(T0));
        assertFalse(session.isCompleted());
        assertFalse(session.isTimerPaused());
        assertEquals(2, session.getInitialCardCount());
        assertEquals(2, session.getRemainingCardCount());
        assertEquals(1, session.getRemainingDueCount());
        assertEquals(1, session.getRemainingNewCount());
        assertEquals(dueCard.getId(), session.getCurrentCard().getId());
        assertFalse(session.isBackRevealed());
        assertFalse(newCard.getId().equals(session.getCurrentCard().getId()));
    }

    /**
     * Verifies scheduling interval previews for all four ratings, duration
     * conversion, invalid strategy guard, and {@link IntervalPreview} validation.
     *
     * <p>
     * Requirements: REQ-13, REQ-16.
     * </p>
     */
    @Test
    @DisplayName("REQ-13, REQ-16: previewIntervals projects all four ratings without mutating progress")
    void previewIntervalsProjectsAllRatingsAndValidatesIntervalPreview() throws ValidationException {
        Deck deck = new Workspace().createDeck("Math", T0);
        deck.addCard("2+2", "4", CardType.BASIC, T0);

        StudySession session = new StudySession(deck, FIXED_STRATEGY, TODAY, new MutableClock(T0));
        Map<ReviewRating, IntervalPreview> previews = session.previewIntervals();

        assertEquals(Duration.ZERO, previews.get(ReviewRating.AGAIN).toDuration());
        assertEquals(Duration.ofDays(1), previews.get(ReviewRating.HARD).toDuration());
        assertEquals(Duration.ofDays(2), previews.get(ReviewRating.GOOD).toDuration());
        assertEquals(Duration.ofDays(4), previews.get(ReviewRating.EASY).toDuration());
        assertEquals(TODAY.plusDays(4), previews.get(ReviewRating.EASY).dueDate());
        assertTrue(session.getCurrentCard().isNew());

        StudySession brokenSession = new StudySession(deck, (_, _, _) -> ReviewProgress.initial(), TODAY);
        assertThrows(IllegalStateException.class, brokenSession::previewIntervals);

        assertThrows(NullPointerException.class, () -> new IntervalPreview(null, 1, TODAY));
        assertThrows(IllegalArgumentException.class, () -> new IntervalPreview(ReviewRating.GOOD, -1, TODAY));
        assertThrows(NullPointerException.class, () -> new IntervalPreview(ReviewRating.GOOD, 1, null));
    }

    /**
     * Verifies that rating requires revealing the back first, {@code AGAIN}
     * re-queues the card without incrementing {@code reviewedCount}, positive
     * ratings complete the session with tracked active time, and
     * {@link ReviewOutcome} rejects invalid fields.
     *
     * <p>
     * Requirements: REQ-16, REQ-21.
     * </p>
     */
    @Test
    @DisplayName("REQ-16, REQ-21: rate enforces reveal, requeues AGAIN, records elapsed time, and completes session")
    void rateEnforcesRevealRequeuesAgainAndTracksTiming() throws ValidationException {
        Deck deck = new Workspace().createDeck("Physics", T0);
        Flashcard c1 = deck.addCard("Q1", "A1", CardType.BASIC, T0).getFirst();
        Flashcard c2 = deck.addCard("Q2", "A2", CardType.BASIC, T0).getFirst();
        MutableClock clock = new MutableClock(T0);

        StudySession session = new StudySession(deck, FIXED_STRATEGY, TODAY, clock);
        assertThrows(IllegalStateException.class, () -> session.rate(ReviewRating.GOOD));

        session.revealBack();
        session.revealBack();
        assertTrue(session.isBackRevealed());

        clock.advanceMillis(3_000L);
        ReviewOutcome againOutcome = session.rate(ReviewRating.AGAIN);
        assertEquals(c1.getId(), againOutcome.cardId());
        assertTrue(againOutcome.wasNew());
        assertTrue(againOutcome.requeued());
        assertEquals(3_000L, againOutcome.elapsedMillis());
        assertFalse(againOutcome.sessionCompleted());
        assertEquals(0, session.getReviewedCount());
        assertEquals(2, session.getRemainingCardCount());
        assertEquals(1, session.getRemainingDueCount());
        assertEquals(1, session.getRemainingNewCount());
        assertEquals(c2.getId(), session.getCurrentCard().getId());

        session.revealBack();
        clock.advanceMillis(2_000L);
        ReviewOutcome goodC2 = session.rate(ReviewRating.GOOD);
        assertFalse(goodC2.requeued());
        assertFalse(goodC2.sessionCompleted());
        assertEquals(1, session.getReviewedCount());
        assertEquals(c1.getId(), session.getCurrentCard().getId());

        session.revealBack();
        clock.advanceMillis(1_500L);
        ReviewOutcome easyC1 = session.rate(ReviewRating.EASY);
        assertFalse(easyC1.wasNew());
        assertTrue(easyC1.sessionCompleted());
        assertEquals(2, session.getReviewedCount());
        assertTrue(session.isCompleted());

        ReviewProgress validProgress = new ReviewProgress(1, 2, 2.5, TODAY.plusDays(2), 0);
        assertThrows(IllegalArgumentException.class,
                () -> new ReviewOutcome(" ", ReviewRating.GOOD, true, false, validProgress, 100L, false));
        assertThrows(NullPointerException.class,
                () -> new ReviewOutcome("c1", null, true, false, validProgress, 100L, false));
        assertThrows(NullPointerException.class,
                () -> new ReviewOutcome("c1", ReviewRating.GOOD, true, false, null, 100L, false));
        assertThrows(IllegalArgumentException.class,
                () -> new ReviewOutcome("c1", ReviewRating.GOOD, true, false, validProgress, -1L, false));
    }

    /**
     * Verifies that skipping moves the current card to the back of the queue
     * without mutating deck state and resets reveal state and active timer.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @Test
    @DisplayName("REQ-17: skipCurrentCard rotates card to back of queue and resets reveal and timer")
    void skipCurrentCardRotatesQueueAndResetsTimer() throws ValidationException {
        Deck deck = new Workspace().createDeck("Chemistry", T0);
        Flashcard c1 = deck.addCard("Q1", "A1", CardType.BASIC, T0).getFirst();
        Flashcard c2 = deck.addCard("Q2", "A2", CardType.BASIC, T0).getFirst();
        MutableClock clock = new MutableClock(T0);

        StudySession session = new StudySession(deck, FIXED_STRATEGY, TODAY, clock);
        session.revealBack();
        clock.advanceMillis(4_000L);

        session.skipCurrentCard();
        assertEquals(c2.getId(), session.getCurrentCard().getId());
        assertFalse(session.isBackRevealed());
        assertEquals(0L, session.getCurrentCardElapsedMillis());
        assertTrue(c1.isNew());

        session.skipCurrentCard();
        assertEquals(c1.getId(), session.getCurrentCard().getId());
    }

    /**
     * Verifies removing both non-head and head flashcards from the session queue
     * for REQ-17 actions such as bury, suspend, or future rescheduling.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @Test
    @DisplayName("REQ-17: Queue removal supports current card, queued twins, and ignores absent IDs")
    void removeCardFromQueueHandlesHeadTailAndInvalidIds() throws ValidationException {
        Deck deck = new Workspace().createDeck("History", T0);
        Flashcard c1 = deck.addCard("Q1", "A1", CardType.BASIC, T0).getFirst();
        Flashcard c2 = deck.addCard("Q2", "A2", CardType.BASIC, T0).getFirst();
        Flashcard c3 = deck.addCard("Q3", "A3", CardType.BASIC, T0).getFirst();
        MutableClock clock = new MutableClock(T0);

        StudySession session = new StudySession(deck, FIXED_STRATEGY, TODAY, clock);
        session.revealBack();
        clock.advanceMillis(2_000L);

        assertFalse(session.removeCardFromQueue(null));
        assertFalse(session.removeCardFromQueue("  "));
        assertFalse(session.removeCardFromQueue("missing"));

        assertTrue(session.removeCardFromQueue(c2.getId()));
        assertEquals(c1.getId(), session.getCurrentCard().getId());
        assertTrue(session.isBackRevealed());
        assertEquals(2_000L, session.getCurrentCardElapsedMillis());

        assertTrue(session.removeCardFromQueue(" " + c1.getId() + " "));
        assertEquals(c3.getId(), session.getCurrentCard().getId());
        assertFalse(session.isBackRevealed());
        assertEquals(0L, session.getCurrentCardElapsedMillis());

        session.removeCurrentCardFromQueue();
        assertTrue(session.isCompleted());
        assertFalse(session.removeCardFromQueue(c3.getId()));
        assertThrows(IllegalStateException.class, session::removeCurrentCardFromQueue);
    }

    /**
     * Verifies that restarting the current card keeps it at the front of the queue
     * while hiding the back and zeroing the active timer.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @Test
    @DisplayName("REQ-17: restartCurrentCard keeps card at front while hiding back and restarting timer")
    void restartCurrentCardResetsPresentationAndTimer() throws ValidationException {
        Deck deck = new Workspace().createDeck("Literature", T0);
        Flashcard c1 = deck.addCard("Q1", "A1", CardType.BASIC, T0).getFirst();
        MutableClock clock = new MutableClock(T0);

        StudySession session = new StudySession(deck, FIXED_STRATEGY, TODAY, clock);
        session.revealBack();
        clock.advanceMillis(5_000L);

        session.restartCurrentCard();
        assertEquals(c1.getId(), session.getCurrentCard().getId());
        assertFalse(session.isBackRevealed());
        assertEquals(0L, session.getCurrentCardElapsedMillis());
    }

    /**
     * Verifies timer pause/resume delegation and idempotent early session
     * termination preserving previously completed review counts.
     *
     * <p>
     * Requirements: REQ-16, REQ-21.
     * </p>
     */
    @Test
    @DisplayName("REQ-16, REQ-21: pauseTimer, resumeTimer, and endSession manage timing and preserve reviewed count")
    void pauseResumeAndEndSessionPreserveReviewedCount() throws ValidationException {
        Deck deck = new Workspace().createDeck("Law", T0);
        deck.addCard("Q1", "A1", CardType.BASIC, T0);
        deck.addCard("Q2", "A2", CardType.BASIC, T0);
        MutableClock clock = new MutableClock(T0);

        StudySession session = new StudySession(deck, FIXED_STRATEGY, TODAY, clock);
        clock.advanceMillis(1_000L);
        session.pauseTimer();
        assertTrue(session.isTimerPaused());
        clock.advanceMillis(9_000L);
        session.resumeTimer();
        assertFalse(session.isTimerPaused());
        clock.advanceMillis(500L);

        session.revealBack();
        ReviewOutcome outcome = session.rate(ReviewRating.HARD);
        assertEquals(1_500L, outcome.elapsedMillis());

        session.endSession();
        session.endSession();
        assertTrue(session.isCompleted());
        assertTrue(session.isTimerPaused());
        assertEquals(1, session.getReviewedCount());
        assertThrows(IllegalStateException.class, session::getCurrentCard);
    }

    /**
     * Verifies dynamic card resolution from the live {@link Deck}, reflecting
     * content edits immediately and failing cleanly if a queued card is removed.
     *
     * <p>
     * Requirements: REQ-16.
     * </p>
     */
    @Test
    @DisplayName("REQ-16: getCurrentCard reflects live deck edits and throws if card was externally removed")
    void getCurrentCardReflectsLiveEditsAndDetectsExternalRemoval() throws ValidationException {
        Deck deck = new Workspace().createDeck("OS", T0);
        Flashcard c1 = deck.addCard("Old Q", "Old A", CardType.BASIC, T0).getFirst();

        StudySession session = new StudySession(deck, FIXED_STRATEGY, TODAY, new MutableClock(T0));
        deck.updateCardContent(c1.getId(), "Updated Q", "Updated A", T0.plusSeconds(60));
        assertEquals("Updated Q", session.getCurrentCard().getFront());

        deck.removeCard(c1.getId(), T0.plusSeconds(120));
        assertThrows(IllegalStateException.class, session::getCurrentCard);
    }

    /**
     * Controllable test {@link Clock} allowing deterministic time progression.
     */
    private static final class MutableClock extends Clock {

        private Instant current;
        private final ZoneId zone;

        private MutableClock(Instant initial) {
            this(initial, ZoneOffset.UTC);
        }

        private MutableClock(Instant initial, ZoneId zone) {
            this.current = initial;
            this.zone = zone;
        }

        private void advanceMillis(long deltaMillis) {
            this.current = this.current.plusMillis(deltaMillis);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId targetZone) {
            return new MutableClock(current, targetZone);
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}