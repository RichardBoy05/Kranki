package it.unibg.kranki.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.Collections;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.types.CardFlag;
import it.unibg.kranki.core.types.CardScheduleState;
import it.unibg.kranki.core.types.CardStatus;
import it.unibg.kranki.core.types.CardType;

/**
 * Unit tests for {@link Flashcard} creation, invariants, search/scheduling
 * classification, reversed twin linking, and REQ-17 lifecycle controls.
 *
 * <p>
 * Requirements: REQ-07, REQ-08, REQ-11, REQ-13, REQ-17.
 * </p>
 */
class FlashcardTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 15);

    /**
     * Verifies valid creation of {@link CardType#BASIC} and
     * {@link CardType#REVERSED} cards and rejection of blank front or blank
     * reversed back text.
     *
     * <p>
     * Requirements: REQ-07, REQ-11.
     * </p>
     */
    @Test
    @DisplayName("REQ-07, REQ-11: Constructor normalizes valid BASIC/REVERSED cards and rejects blank required sides")
    void constructorCreatesBasicAndReversedCardsAndValidatesContent() throws ValidationException {
        Flashcard basic = new Flashcard("  Question  ", null, CardType.BASIC);
        assertEquals("Question", basic.getFront());
        assertEquals("", basic.getBack());
        assertEquals(CardType.BASIC, basic.getType());
        assertEquals(CardStatus.ACTIVE, basic.getStatus());
        assertEquals(CardFlag.NONE, basic.getFlag());
        assertTrue(basic.isNew());
        assertTrue(basic.getTags().isEmpty());
        assertEquals(Optional.empty(), basic.getLinkedCardId());

        Flashcard reversed = new Flashcard("  Term  ", "  Definition  ", CardType.REVERSED);
        assertEquals("Term", reversed.getFront());
        assertEquals("Definition", reversed.getBack());

        ValidationException emptyFront = assertThrows(ValidationException.class,
                () -> new Flashcard("   ", "Answer", CardType.BASIC));
        assertEquals(ErrorCode.CARD_FRONT_EMPTY, emptyFront.getErrorCode());

        ValidationException emptyReversedBack = assertThrows(ValidationException.class,
                () -> new Flashcard("Term", "   ", CardType.REVERSED));
        assertEquals(ErrorCode.REVERSED_CARD_BACK_EMPTY, emptyReversedBack.getErrorCode());

        assertThrows(NullPointerException.class, () -> new Flashcard("Q", "A", null));
    }

    /**
     * Verifies that {@link Flashcard#restore} enforces ID, buried-date, twin-link,
     * and tag consistency invariants.
     *
     * <p>
     * Requirements: REQ-07, REQ-11, REQ-17.
     * </p>
     */
    @Test
    @DisplayName("REQ-07, REQ-11, REQ-17: restore enforces buried-date, twin-link, ID, and tag invariants")
    void restoreEnforcesInvariants() throws ValidationException {
        ReviewProgress initial = ReviewProgress.initial();
        Set<String> noTags = Set.of();
        Set<String> blankTags = Set.of("  ");

        Flashcard buried = Flashcard.restore(" card-1 ", "Q", "A", initial, CardType.REVERSED, CardStatus.BURIED, TODAY,
                CardFlag.BLUE, Set.of(" math "), " card-2 ");
        assertEquals("card-1", buried.getId());
        assertEquals(Optional.of(TODAY), buried.getBuriedLogicalDate());
        assertEquals(Optional.of("card-2"), buried.getLinkedCardId());
        assertEquals(Set.of("math"), buried.getTags());

        assertThrows(IllegalArgumentException.class, () -> Flashcard.restore(" ", "Q", "A", initial, CardType.BASIC,
                CardStatus.ACTIVE, null, CardFlag.NONE, noTags, null));
        assertThrows(IllegalArgumentException.class, () -> Flashcard.restore("c1", "Q", "A", initial, CardType.BASIC,
                CardStatus.BURIED, null, CardFlag.NONE, noTags, null));
        assertThrows(IllegalArgumentException.class, () -> Flashcard.restore("c1", "Q", "A", initial, CardType.BASIC,
                CardStatus.ACTIVE, TODAY, CardFlag.NONE, noTags, null));
        assertThrows(IllegalArgumentException.class, () -> Flashcard.restore("c1", "Q", "A", initial, CardType.BASIC,
                CardStatus.ACTIVE, null, CardFlag.NONE, noTags, "c2"));
        assertThrows(IllegalArgumentException.class, () -> Flashcard.restore("c1", "Q", "A", initial, CardType.REVERSED,
                CardStatus.ACTIVE, null, CardFlag.NONE, noTags, "c1"));
        assertThrows(IllegalArgumentException.class, () -> Flashcard.restore("c1", "Q", "A", initial, CardType.BASIC,
                CardStatus.ACTIVE, null, CardFlag.NONE, blankTags, null));
    }

    /**
     * Verifies case-insensitive free-text search across front and back content.
     *
     * <p>
     * Requirements: REQ-08.
     * </p>
     */
    @Test
    @DisplayName("REQ-08: matchesSearch performs case-insensitive substring matching on front and back")
    void matchesSearchPerformsCaseInsensitiveLookup() throws ValidationException {
        Flashcard card = new Flashcard("QuickSort Complexity", "Average O(n log n)", CardType.BASIC);

        assertTrue(card.matchesSearch(null));
        assertTrue(card.matchesSearch("   "));
        assertTrue(card.matchesSearch("  quicksort "));
        assertTrue(card.matchesSearch("LOG N"));
        assertFalse(card.matchesSearch("MergeSort"));
    }

    /**
     * Verifies effective status evaluation for active, suspended, buried-today, and
     * expired-buried flashcards.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @Test
    @DisplayName("REQ-17: Expired buried cards become effectively active on the following logical day")
    void getEffectiveStatusUnburiesOnNextLogicalDay() throws ValidationException {
        Flashcard card = new Flashcard("Q", "A", CardType.BASIC);
        card.bury(TODAY);

        assertEquals(CardStatus.BURIED, card.getEffectiveStatus(TODAY));
        assertFalse(card.isAvailableForStudy(TODAY));
        assertEquals(CardStatus.ACTIVE, card.getEffectiveStatus(TODAY.plusDays(1)));
        assertTrue(card.isAvailableForStudy(TODAY.plusDays(1)));
        assertEquals(CardStatus.BURIED, card.getStatus());

        card.suspend();
        assertEquals(CardStatus.SUSPENDED, card.getEffectiveStatus(TODAY.plusDays(10)));
        assertFalse(card.isAvailableForStudy(TODAY.plusDays(10)));
    }

    /**
     * Verifies classification of flashcards into disjoint {@link CardScheduleState}
     * buckets independent of lifecycle status.
     *
     * <p>
     * Requirements: REQ-08, REQ-13.
     * </p>
     */
    @Test
    @DisplayName("REQ-08, REQ-13: getScheduleState classifies NEW, OVERDUE, DUE_TODAY, and SCHEDULED cards")
    void getScheduleStateClassifiesSchedulingPhases() throws ValidationException {
        Flashcard newCard = new Flashcard("Q", "A", CardType.BASIC);
        assertEquals(CardScheduleState.NEW, newCard.getScheduleState(TODAY));

        Flashcard overdue = Flashcard.restore("c1", "Q", "A", new ReviewProgress(2, 4, 2.5, TODAY.minusDays(2), 0),
                CardType.BASIC, CardStatus.SUSPENDED, null, CardFlag.NONE, Set.of(), null);
        assertEquals(CardScheduleState.OVERDUE, overdue.getScheduleState(TODAY));
        assertFalse(overdue.isDue(TODAY));

        Flashcard dueToday = Flashcard.restore("c2", "Q", "A", new ReviewProgress(1, 2, 2.5, TODAY, 0), CardType.BASIC,
                CardStatus.ACTIVE, null, CardFlag.NONE, Set.of(), null);
        assertEquals(CardScheduleState.DUE_TODAY, dueToday.getScheduleState(TODAY));
        assertTrue(dueToday.isDue(TODAY));

        Flashcard scheduled = Flashcard.restore("c3", "Q", "A", new ReviewProgress(3, 7, 2.5, TODAY.plusDays(5), 0),
                CardType.BASIC, CardStatus.ACTIVE, null, CardFlag.NONE, Set.of(), null);
        assertEquals(CardScheduleState.SCHEDULED, scheduled.getScheduleState(TODAY));
        assertFalse(scheduled.isDue(TODAY));
    }

    /**
     * Verifies content updates, change detection, and validation constraints.
     *
     * <p>
     * Requirements: REQ-07, REQ-11.
     * </p>
     */
    @Test
    @DisplayName("REQ-07, REQ-11: updateContent trims, detects no-op edits, and enforces card type rules")
    void updateContentValidatesAndReportsChanges() throws ValidationException {
        Flashcard reversed = new Flashcard("Front", "Back", CardType.REVERSED);

        assertFalse(reversed.updateContent(" Front ", " Back "));
        assertTrue(reversed.updateContent("New Front", "New Back"));
        assertEquals("New Front", reversed.getFront());
        assertEquals("New Back", reversed.getBack());

        assertThrows(ValidationException.class, () -> reversed.updateContent(" ", "Back"));
        assertThrows(ValidationException.class, () -> reversed.updateContent("Front", " "));
    }

    /**
     * Verifies progress updates via {@code applyProgress} (including clearing
     * expired buried state and rejecting unavailable cards) and
     * {@code rescheduleProgress} (preserving suspended status).
     *
     * <p>
     * Requirements: REQ-13, REQ-17.
     * </p>
     */
    @Test
    @DisplayName("REQ-13, REQ-17: applyProgress clears expired bury and guards availability; reschedule preserves status")
    void applyProgressAndRescheduleProgressEnforceStateRules() throws ValidationException {
        ReviewProgress nextProgress = new ReviewProgress(1, 2, 2.5, TODAY.plusDays(2), 0);
        ReviewProgress initial = ReviewProgress.initial();

        Flashcard buriedEarlier = new Flashcard("Q", "A", CardType.BASIC);
        buriedEarlier.bury(TODAY.minusDays(1));
        buriedEarlier.applyProgress(nextProgress, TODAY);
        assertEquals(CardStatus.ACTIVE, buriedEarlier.getStatus());
        assertEquals(Optional.empty(), buriedEarlier.getBuriedLogicalDate());
        assertEquals(nextProgress, buriedEarlier.getProgress());

        Flashcard suspended = new Flashcard("Q2", "A2", CardType.BASIC);
        suspended.suspend();
        assertThrows(IllegalStateException.class, () -> suspended.applyProgress(nextProgress, TODAY));
        assertThrows(IllegalArgumentException.class, () -> suspended.applyProgress(initial, TODAY));

        suspended.rescheduleProgress(nextProgress);
        assertEquals(CardStatus.SUSPENDED, suspended.getStatus());
        assertEquals(nextProgress, suspended.getProgress());
        assertThrows(IllegalArgumentException.class, () -> suspended.rescheduleProgress(initial));
    }

    /**
     * Verifies twin-card linking rules for {@link CardType#REVERSED} cards and
     * rejection on {@link CardType#BASIC} or self-references.
     *
     * <p>
     * Requirements: REQ-11.
     * </p>
     */
    @Test
    @DisplayName("REQ-11: linkTwinCard works only for REVERSED cards with a distinct non-blank ID")
    void linkAndUnlinkTwinCardEnforceConstraints() throws ValidationException {
        Flashcard basic = new Flashcard("Q", "A", CardType.BASIC);
        assertThrows(IllegalStateException.class, () -> basic.linkTwinCard("twin-1"));

        Flashcard reversed = new Flashcard("Q", "A", CardType.REVERSED);
        String selfId = reversed.getId();
        assertThrows(IllegalArgumentException.class, () -> reversed.linkTwinCard(selfId));
        assertThrows(IllegalArgumentException.class, () -> reversed.linkTwinCard("  "));

        reversed.linkTwinCard(" twin-2 ");
        assertEquals(Optional.of("twin-2"), reversed.getLinkedCardId());
        reversed.unlinkTwinCard();
        assertEquals(Optional.empty(), reversed.getLinkedCardId());
    }

    /**
     * Verifies {@code suspend}, {@code bury}, and {@code activate} transitions,
     * including keeping suspended cards protected against accidental burying.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @Test
    @DisplayName("REQ-17: suspend, bury, and activate enforce idempotent transitions and protect suspended cards")
    void suspendBuryAndActivateEnforceLifecycleTransitions() throws ValidationException {
        Flashcard card = new Flashcard("Q", "A", CardType.BASIC);

        assertFalse(card.activate());
        assertTrue(card.bury(TODAY));
        assertFalse(card.bury(TODAY));
        assertTrue(card.bury(TODAY.plusDays(1)));

        assertTrue(card.suspend());
        assertFalse(card.suspend());
        assertEquals(Optional.empty(), card.getBuriedLogicalDate());
        assertFalse(card.bury(TODAY));
        assertEquals(CardStatus.SUSPENDED, card.getStatus());

        assertTrue(card.activate());
        assertEquals(CardStatus.ACTIVE, card.getStatus());
    }

    /**
     * Verifies manual due-date override validation and progress reset preserving
     * content, flag, tags, and twin link.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @Test
    @DisplayName("REQ-17: setDueDate validates dates and reset restores initial progress while keeping metadata")
    void setDueDateAndResetPreserveCardMetadata() throws ValidationException {
        Flashcard card = new Flashcard("Q", "A", CardType.REVERSED);
        card.linkTwinCard("twin-1");
        card.setFlag(CardFlag.RED);
        card.addTag("exam");

        LocalDate yesterday = TODAY.minusDays(1);
        ValidationException pastDate = assertThrows(ValidationException.class, () -> card.setDueDate(yesterday, TODAY));
        assertEquals(ErrorCode.CARD_INVALID_DUE_DATE, pastDate.getErrorCode());
        assertThrows(ValidationException.class, () -> card.setDueDate(null, TODAY));

        LocalDate target = TODAY.plusDays(5);
        assertTrue(card.setDueDate(target, TODAY));
        assertFalse(card.setDueDate(target, TODAY));
        assertEquals(Optional.of(target), card.getProgress().getDueDate());

        card.suspend();
        assertTrue(card.reset());
        assertFalse(card.reset());
        assertTrue(card.isNew());
        assertEquals(CardStatus.ACTIVE, card.getStatus());
        assertEquals(CardFlag.RED, card.getFlag());
        assertEquals(Set.of("exam"), card.getTags());
        assertEquals(Optional.of("twin-1"), card.getLinkedCardId());
    }

    /**
     * Verifies visual flag updates and case-sensitive tag add/remove/replace
     * operations.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @Test
    @DisplayName("REQ-17: Flag and tag operations normalize, deduplicate, and reject invalid tag inputs")
    void flagAndTagOperationsWorkCorrectly() throws ValidationException {
        Flashcard card = new Flashcard("Q", "A", CardType.BASIC);

        assertFalse(card.setFlag(CardFlag.NONE));
        assertTrue(card.setFlag(CardFlag.GREEN));
        assertFalse(card.setFlag(CardFlag.GREEN));
        assertThrows(NullPointerException.class, () -> card.setFlag(null));

        assertTrue(card.addTag("  java  "));
        assertFalse(card.addTag("java"));
        assertTrue(card.hasTag("java"));
        assertFalse(card.hasTag("JAVA"));
        assertFalse(card.hasTag("  "));
        assertFalse(card.hasTag(null));

        assertFalse(card.removeTag(null));
        assertFalse(card.removeTag("missing"));
        assertTrue(card.removeTag(" java "));
        assertTrue(card.getTags().isEmpty());

        assertTrue(card.setTags(Set.of("algo", "graphs")));
        assertFalse(card.setTags(Set.of("algo", "graphs")));
        assertThrows(IllegalArgumentException.class, () -> card.addTag(" "));

        Set<String> nullTagSet = Collections.singleton(null);
        assertThrows(IllegalArgumentException.class, () -> card.setTags(nullTagSet));
    }
}