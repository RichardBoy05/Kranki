package it.unibg.kranki.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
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
 * Unit tests for {@link Deck} invariants, card management, twin propagation,
 * study selection, exam-mode realignment, filtering, and REQ-17 actions.
 *
 * <p>
 * Requirements: REQ-02, REQ-06, REQ-07, REQ-08, REQ-11, REQ-13, REQ-14, REQ-17,
 * REQ-19.
 * </p>
 */
class DeckTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 15);
    private static final Instant T0 = Instant.parse("2026-10-15T09:00:00Z");
    private static final Instant T1 = Instant.parse("2026-10-15T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-10-15T11:00:00Z");

    /**
     * Verifies deck creation defaults, trimming, and package-private rename
     * behavior.
     *
     * <p>
     * Requirements: REQ-06, REQ-19.
     * </p>
     */
    @Test
    @DisplayName("REQ-06, REQ-19: Deck creation and rename enforce defaults and non-blank names")
    void constructorAndRenameEnforceDefaultsAndNameValidation() throws ValidationException {
        Deck deck = new Deck("  Algorithms  ", T0);
        assertEquals("Algorithms", deck.getName());
        assertEquals(T0, deck.getUpdatedAt());
        assertFalse(deck.isArchived());
        assertEquals(Optional.of(Deck.DEFAULT_DAILY_NEW_CARDS_LIMIT), deck.getDailyNewCardsLimit());
        assertTrue(deck.hasUnsyncedChanges());

        deck.rename("  Algorithms  ", T1);
        assertEquals(T0, deck.getUpdatedAt());
        deck.rename("Data Structures", T1);
        assertEquals("Data Structures", deck.getName());
        assertEquals(T1, deck.getUpdatedAt());

        ValidationException blankName = assertThrows(ValidationException.class, () -> new Deck("  ", T0));
        assertEquals(ErrorCode.DECK_NAME_EMPTY, blankName.getErrorCode());
    }

    /**
     * Verifies that {@link Deck#restore} rejects blank deck IDs, duplicate card
     * IDs, negative limits, and inconsistent daily counter dates.
     *
     * <p>
     * Requirements: REQ-02, REQ-19.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-19: Deck restore rejects invalid IDs, duplicates, and inconsistent counters")
    void restoreRejectsInvalidIdsDuplicatesAndNegativeLimits() throws ValidationException {
        Flashcard duplicateCard = Flashcard.restore("c1", "Q", "A", ReviewProgress.initial(), CardType.BASIC,
                CardStatus.ACTIVE, null, CardFlag.NONE, Set.of(), null);
        List<Flashcard> noCards = List.of();
        List<Flashcard> duplicatedCards = List.of(duplicateCard, duplicateCard);

        assertThrows(IllegalArgumentException.class,
                () -> Deck.restore(" ", "Name", noCards, T0, null, null, false, null, 0, null));
        assertThrows(IllegalArgumentException.class,
                () -> Deck.restore("d1", "Name", duplicatedCards, T0, null, null, false, null, 0, null));
        assertThrows(IllegalArgumentException.class,
                () -> Deck.restore("d1", "Name", noCards, T0, null, null, false, -1, 0, null));
        assertThrows(IllegalArgumentException.class,
                () -> Deck.restore("d1", "Name", noCards, T0, null, null, false, 10, -1, TODAY));
        assertThrows(IllegalArgumentException.class,
                () -> Deck.restore("d1", "Name", noCards, T0, null, null, false, 10, 2, null));
    }

    /**
     * Verifies synchronization timestamp tracking and isolation of
     * {@link Deck#copySnapshot()}.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: copySnapshot creates an isolated deep copy and markSynced tracks sync status")
    void copySnapshotProducesIndependentCopyAndTracksSyncState() throws ValidationException {
        Deck deck = new Deck("Networks", T0);
        Flashcard card = deck.addCard("TCP", "Reliable", CardType.BASIC, T0).getFirst();
        deck.markSynced(T0);
        assertFalse(deck.hasUnsyncedChanges());

        Deck snapshot = deck.copySnapshot();
        assertNotSame(deck, snapshot);
        assertEquals(deck.getId(), snapshot.getId());
        assertEquals(deck.getLastSyncedAt(), snapshot.getLastSyncedAt());
        assertEquals(1, snapshot.getTotalCardCount());

        deck.updateCardContent(card.getId(), "UDP", "Best effort", T1);
        assertTrue(deck.hasUnsyncedChanges());
        assertEquals("TCP", snapshot.getCardOrThrow(card.getId()).getFront());
    }

    /**
     * Verifies creation, symmetric content update, and unlinking on removal for
     * {@link CardType#REVERSED} twin cards alongside {@link CardType#BASIC} cards.
     *
     * <p>
     * Requirements: REQ-07, REQ-11.
     * </p>
     */
    @Test
    @DisplayName("REQ-07, REQ-11: Reversed cards stay symmetrically linked on add, update, and remove")
    void addUpdateAndRemoveCardsMaintainReversedTwinSymmetry() throws ValidationException {
        Deck deck = new Deck("Languages", T0);

        List<Flashcard> basic = deck.addCard("Hello", "Ciao", CardType.BASIC, T0);
        assertEquals(1, basic.size());

        List<Flashcard> twins = deck.addCard("Dog", "Cane", CardType.REVERSED, T0);
        assertEquals(2, twins.size());
        Flashcard primary = twins.get(0);
        Flashcard reversed = twins.get(1);
        assertEquals("Dog", primary.getFront());
        assertEquals("Cane", primary.getBack());
        assertEquals("Cane", reversed.getFront());
        assertEquals("Dog", reversed.getBack());
        assertEquals(Optional.of(reversed.getId()), primary.getLinkedCardId());
        assertEquals(Optional.of(primary.getId()), reversed.getLinkedCardId());

        deck.updateCardContent(primary.getId(), "Cat", "Gatto", T1);
        assertEquals("Gatto", reversed.getFront());
        assertEquals("Cat", reversed.getBack());
        assertEquals(T1, deck.getUpdatedAt());

        deck.removeCard(primary.getId(), T2);
        assertEquals(Optional.empty(), deck.findCard(primary.getId()));
        assertEquals(Optional.empty(), deck.getCardOrThrow(reversed.getId()).getLinkedCardId());
    }

    /**
     * Verifies study selection ordering (due cards before new cards), daily
     * new-card quota enforcement, exclusion of suspended/buried cards, and archive
     * behavior.
     *
     * <p>
     * Requirements: REQ-13, REQ-19.
     * </p>
     */
    @Test
    @DisplayName("REQ-13, REQ-19: selectCardsForStudy orders due before new and respects limits and archive state")
    void selectCardsForStudyOrdersDueBeforeNewAndRespectsLimitsAndArchive() throws ValidationException {
        Deck deck = new Deck("Biology", T0);
        deck.setDailyNewCardsLimit(1, T0);

        Flashcard new1 = deck.addCard("New 1", "A", CardType.BASIC, T0).getFirst();
        Flashcard new2 = deck.addCard("New 2", "A", CardType.BASIC, T0).getFirst();
        Flashcard dueCard = deck.addCard("Due 1", "A", CardType.BASIC, T0).getFirst();
        Flashcard suspended = deck.addCard("Suspended", "A", CardType.BASIC, T0).getFirst();
        Flashcard buried = deck.addCard("Buried", "A", CardType.BASIC, T0).getFirst();

        deck.setCardDueDate(dueCard.getId(), TODAY, TODAY, T0);
        deck.suspendCard(suspended.getId(), T0);
        deck.buryCard(buried.getId(), TODAY, T0);

        assertEquals(1, deck.countDueCards(TODAY));
        assertEquals(1, deck.countNewCards(TODAY));
        List<Flashcard> selected = deck.selectCardsForStudy(TODAY);
        assertEquals(List.of(dueCard.getId(), new1.getId()), selected.stream().map(Flashcard::getId).toList());
        assertFalse(selected.contains(new2));

        deck.clearDailyNewCardsLimit(T1);
        assertEquals(Optional.empty(), deck.getRemainingNewCardsLimit(TODAY));
        assertEquals(2, deck.countNewCards(TODAY));

        deck.archive(T1);
        assertTrue(deck.isArchived());
        assertEquals(0, deck.countDueCards(TODAY));
        assertEquals(0, deck.countNewCards(TODAY));
        assertTrue(deck.selectCardsForStudy(TODAY).isEmpty());

        deck.unarchive(T2);
        assertFalse(deck.isArchived());
        assertEquals(2, deck.countNewCards(TODAY));
    }

    /**
     * Verifies that {@link Deck#recordCardReview} updates card progress, increments
     * the daily new-card counter only for previously new cards, resets the counter
     * on a new logical day, and rejects archived decks.
     *
     * <p>
     * Requirements: REQ-13, REQ-19.
     * </p>
     */
    @Test
    @DisplayName("REQ-13, REQ-19: recordCardReview updates daily new-card counter, rolls over date, and blocks archived decks")
    void recordCardReviewUpdatesDailyCounterAndGuardsArchivedDeck() throws ValidationException {
        Deck deck = new Deck("Chemistry", T0);
        deck.setDailyNewCardsLimit(2, T0);
        Flashcard card1 = deck.addCard("H2O", "Water", CardType.BASIC, T0).getFirst();
        Flashcard card2 = deck.addCard("NaCl", "Salt", CardType.BASIC, T0).getFirst();

        ReviewProgress sameDay = new ReviewProgress(0, 0, 2.5, TODAY, 0);
        ReviewProgress nextDay = new ReviewProgress(1, 1, 2.5, TODAY.plusDays(1), 0);

        String card1Id = card1.getId();
        deck.recordCardReview(card1Id, sameDay, TODAY, T1);
        assertEquals(1, deck.getNewCardsStudiedToday(TODAY));
        assertEquals(Optional.of(1), deck.getRemainingNewCardsLimit(TODAY));

        deck.recordCardReview(card1Id, nextDay, TODAY, T1);
        assertEquals(1, deck.getNewCardsStudiedToday(TODAY));
        assertEquals(0, deck.getNewCardsStudiedToday(TODAY.plusDays(1)));

        deck.recordCardReview(card2.getId(), new ReviewProgress(1, 2, 2.5, TODAY.plusDays(3), 0), TODAY.plusDays(1),
                T2);
        assertEquals(1, deck.getNewCardsStudiedToday(TODAY.plusDays(1)));
        assertEquals(Optional.of(TODAY.plusDays(1)), deck.getNewCardsCounterDate());

        deck.archive(T2);
        assertThrows(IllegalStateException.class, () -> deck.recordCardReview(card1Id, nextDay, TODAY, T2));
    }

    /**
     * Verifies Exam Mode deadline validation, pre-existing card compression to
     * {@code examDeadline.minusDays(1)}, exam-eve pullback to today, and deadline
     * clearing.
     *
     * <p>
     * Requirements: REQ-14, REQ-19.
     * </p>
     */
    @Test
    @DisplayName("REQ-14, REQ-19: setExamDeadline validates date and compresses cards scheduled past exam eve")
    void setExamDeadlineRealignsCardsAndValidatesDate() throws ValidationException {
        Deck deck = new Deck("Physics", T0);
        Flashcard newCard = deck.addCard("New", "A", CardType.BASIC, T0).getFirst();
        Flashcard nearCard = deck.addCard("Near", "A", CardType.BASIC, T0).getFirst();
        Flashcard farCard = deck.addCard("Far", "A", CardType.BASIC, T0).getFirst();

        deck.setCardDueDate(nearCard.getId(), TODAY.plusDays(2), TODAY, T0);
        deck.setCardDueDate(farCard.getId(), TODAY.plusDays(30), TODAY, T0);

        ValidationException invalidDeadline = assertThrows(ValidationException.class,
                () -> deck.setExamDeadline(TODAY, TODAY, T1));
        assertEquals(ErrorCode.DECK_INVALID_EXAM_DEADLINE, invalidDeadline.getErrorCode());

        LocalDate examInSixDays = TODAY.plusDays(6);
        deck.setExamDeadline(examInSixDays, TODAY, T1);
        assertEquals(Optional.of(examInSixDays), deck.getExamDeadline());
        assertTrue(deck.getCardOrThrow(newCard.getId()).isNew());
        assertEquals(Optional.of(TODAY.plusDays(2)), deck.getCardOrThrow(nearCard.getId()).getProgress().getDueDate());

        LocalDate compressedDue = deck.getCardOrThrow(farCard.getId()).getProgress().getDueDate().orElseThrow();
        assertTrue(compressedDue.isAfter(TODAY));
        assertFalse(compressedDue.isAfter(examInSixDays.minusDays(1)));

        deck.setExamDeadline(TODAY.plusDays(1), TODAY, T2);
        assertEquals(Optional.of(TODAY), deck.getCardOrThrow(nearCard.getId()).getProgress().getDueDate());
        assertEquals(Optional.of(TODAY), deck.getCardOrThrow(farCard.getId()).getProgress().getDueDate());

        deck.clearExamDeadline(T2);
        assertEquals(Optional.empty(), deck.getExamDeadline());
    }

    /**
     * Verifies multi-criteria flashcard filtering across free-text query, effective
     * status, schedule state, flag, tags, and untagged inclusion, plus distinct tag
     * discovery.
     *
     * <p>
     * Requirements: REQ-08, REQ-17.
     * </p>
     */
    @Test
    @DisplayName("REQ-08, REQ-17: filterCards combines query, status, schedule state, flag, and tags")
    void filterCardsCombinesCriteriaAndExposesAvailableTags() throws ValidationException {
        Deck deck = new Deck("Software Eng", T0);
        Flashcard c1 = deck.addCard("Observer Pattern", "Pub-Sub notifications", CardType.BASIC, T0).getFirst();
        Flashcard c2 = deck.addCard("Strategy Pattern", "Interchangeable algorithms", CardType.BASIC, T0).getFirst();
        Flashcard c3 = deck.addCard("Facade Pattern", "Unified interface", CardType.BASIC, T0).getFirst();

        deck.addCardTag(c1.getId(), "patterns", T0);
        deck.setCardFlag(c1.getId(), CardFlag.BLUE, T0);
        deck.setCardDueDate(c1.getId(), TODAY, TODAY, T0);

        deck.addCardTag(c2.getId(), "patterns", T0);
        deck.addCardTag(c2.getId(), "behavioral", T0);
        deck.suspendCard(c2.getId(), T0);

        deck.setCardDueDate(c3.getId(), TODAY.plusDays(5), TODAY, T0);

        assertEquals(Set.of("patterns", "behavioral"), deck.getAvailableTags());
        assertEquals(3, deck.filterCards(null, null, null, null, null, false, TODAY).size());

        List<Flashcard> byQueryAndSchedule = deck.filterCards("pattern", Set.of(CardStatus.ACTIVE),
                Set.of(CardScheduleState.DUE_TODAY), Set.of(CardFlag.BLUE), Set.of(" patterns ", " "), false, TODAY);
        assertEquals(List.of(c1.getId()), byQueryAndSchedule.stream().map(Flashcard::getId).toList());

        List<Flashcard> untaggedOrBehavioral = deck.filterCards("", null, null, null, Set.of("behavioral"), true,
                TODAY);
        assertEquals(List.of(c2.getId(), c3.getId()), untaggedOrBehavioral.stream().map(Flashcard::getId).toList());
    }

    /**
     * Verifies REQ-17 card actions on {@link Deck}, including boolean change
     * reporting, missing-card errors, and tag propagation to reversed twins.
     *
     * <p>
     * Requirements: REQ-11, REQ-17.
     * </p>
     */
    @Test
    @DisplayName("REQ-11, REQ-17: Deck card actions report changes, guard missing IDs, and propagate tags to twins")
    void cardActionsReturnChangeFlagsAndPropagateTagsToTwins() throws ValidationException {
        Deck deck = new Deck("History", T0);
        List<Flashcard> twins = deck.addCard("1789", "French Revolution", CardType.REVERSED, T0);
        String firstId = twins.get(0).getId();
        String secondId = twins.get(1).getId();

        assertTrue(deck.setCardFlag(firstId, CardFlag.ORANGE, T1));
        assertFalse(deck.setCardFlag(firstId, CardFlag.ORANGE, T1));

        assertTrue(deck.buryCard(firstId, TODAY, T1));
        assertFalse(deck.buryCard(firstId, TODAY, T1));
        assertTrue(deck.suspendCard(firstId, T1));
        assertFalse(deck.suspendCard(firstId, T1));
        assertFalse(deck.buryCard(firstId, TODAY, T1));
        assertTrue(deck.activateCard(firstId, T1));
        assertFalse(deck.activateCard(firstId, T1));

        assertTrue(deck.setCardDueDate(firstId, TODAY.plusDays(3), TODAY, T1));
        assertFalse(deck.setCardDueDate(firstId, TODAY.plusDays(3), TODAY, T1));
        assertTrue(deck.resetCard(firstId, T2));
        assertFalse(deck.resetCard(firstId, T2));

        deck.addCardTag(firstId, "modern", T2);
        assertTrue(deck.getCardOrThrow(secondId).hasTag("modern"));
        deck.removeCardTag(firstId, "modern", T2);
        assertFalse(deck.getCardOrThrow(secondId).hasTag("modern"));
        deck.setCardTags(firstId, Set.of("europe", "century-18"), T2);
        assertEquals(Set.of("europe", "century-18"), deck.getCardOrThrow(secondId).getTags());

        ValidationException missing = assertThrows(ValidationException.class,
                () -> deck.getCardOrThrow("missing-card"));
        assertEquals(ErrorCode.CARD_NOT_FOUND, missing.getErrorCode());
    }
}