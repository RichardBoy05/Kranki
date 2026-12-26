package it.unibg.kranki.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.types.AppLanguage;
import it.unibg.kranki.core.types.CardType;

/**
 * Unit tests for {@link Workspace} deck lifecycle, name uniqueness, deletion
 * tombstones, import/sync reconciliation, preferences delegation, and active
 * due-card counting.
 *
 * <p>
 * Requirements: REQ-02, REQ-04, REQ-06, REQ-19, REQ-20, REQ-22.
 * </p>
 */
class WorkspaceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 15);
    private static final Instant T0 = Instant.parse("2026-10-15T09:00:00Z");
    private static final Instant T1 = Instant.parse("2026-10-15T10:00:00Z");

    /**
     * Verifies deck creation, case-insensitive uniqueness, self-rename case change,
     * deletion tombstone creation, and tombstone acknowledgment.
     *
     * <p>
     * Requirements: REQ-02, REQ-06.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-06: Deck CRUD enforces unique names and tracks deletion tombstones")
    void createRenameAndDeleteDecksEnforceUniquenessAndTombstones() throws ValidationException {
        Workspace workspace = new Workspace();
        Deck math = workspace.createDeck("Math", T0);
        Deck physics = workspace.createDeck("Physics", T0);

        assertTrue(workspace.hasDeckWithName("  math  "));
        assertEquals(2, workspace.getDecks().size());
        assertEquals(Optional.empty(), workspace.findDeck(" "));

        ValidationException duplicateCreate = assertThrows(ValidationException.class,
                () -> workspace.createDeck("MATH", T1));
        assertEquals(ErrorCode.DECK_NAME_DUPLICATE, duplicateCreate.getErrorCode());

        workspace.renameDeck(math.getId(), "MATH", T1);
        assertEquals("MATH", workspace.getDeckOrThrow(math.getId()).getName());

        ValidationException duplicateRename = assertThrows(ValidationException.class,
                () -> workspace.renameDeck(math.getId(), "physics", T1));
        assertEquals(ErrorCode.DECK_NAME_DUPLICATE, duplicateRename.getErrorCode());

        workspace.deleteDeck(physics.getId(), T1);
        assertEquals(Optional.empty(), workspace.findDeck(physics.getId()));
        assertEquals(Map.of(physics.getId(), T1), workspace.getDeletedDeckTombstones());

        workspace.acknowledgeDeletedDecks(Arrays.asList(physics.getId(), " ", null));
        assertTrue(workspace.getDeletedDeckTombstones().isEmpty());

        ValidationException notFound = assertThrows(ValidationException.class,
                () -> workspace.getDeckOrThrow("unknown-id"));
        assertEquals(ErrorCode.DECK_NOT_FOUND, notFound.getErrorCode());
    }

    /**
     * Verifies that {@link Workspace#restore} validates duplicate IDs, duplicate
     * names, tombstone IDs/timestamps, and disjointness between active decks and
     * tombstones.
     *
     * <p>
     * Requirements: REQ-02, REQ-06.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-06: restore validates ID/name uniqueness and active-vs-tombstone disjointness")
    void restoreValidatesIntegrityInvariants() throws ValidationException {
        Deck d1 = Deck.restore("id-1", "Deck One", List.of(), T0, null, null, false, 20, 0, null);
        Deck d1DupId = Deck.restore("id-1", "Different", List.of(), T0, null, null, false, 20, 0, null);
        Deck d2DupName = Deck.restore("id-2", "deck one", List.of(), T0, null, null, false, 20, 0, null);
        UserPreferences prefs = new UserPreferences();

        Workspace restored = Workspace.restore(List.of(d1), Map.of("id-deleted", T1), prefs);
        assertEquals(1, restored.getDecks().size());
        assertEquals(Map.of("id-deleted", T1), restored.getDeletedDeckTombstones());

        assertThrows(IllegalArgumentException.class, () -> Workspace.restore(List.of(d1, d1DupId), Map.of(), prefs));
        assertThrows(ValidationException.class, () -> Workspace.restore(List.of(d1, d2DupName), Map.of(), prefs));
        assertThrows(IllegalArgumentException.class, () -> Workspace.restore(List.of(d1), Map.of("id-1", T1), prefs));

        Map<String, Instant> blankIdTombstone = new HashMap<>();
        blankIdTombstone.put("  ", T1);
        assertThrows(IllegalArgumentException.class, () -> Workspace.restore(List.of(), blankIdTombstone, prefs));

        Map<String, Instant> nullTimeTombstone = new HashMap<>();
        nullTimeTombstone.put("id-3", null);
        assertThrows(NullPointerException.class, () -> Workspace.restore(List.of(), nullTimeTombstone, prefs));
    }

    /**
     * Verifies adding an externally imported deck while rejecting duplicate names,
     * duplicate IDs, and tombstone ID collisions.
     *
     * <p>
     * Requirements: REQ-04.
     * </p>
     */
    @Test
    @DisplayName("REQ-04: addImportedDeck registers valid decks and rejects name, ID, and tombstone collisions")
    void addImportedDeckEnforcesUniquenessAndTombstoneDisjointness() throws ValidationException {
        Workspace workspace = new Workspace();
        Deck existing = workspace.createDeck("Existing", T0);
        Deck deleted = workspace.createDeck("Deleted", T0);
        workspace.deleteDeck(deleted.getId(), T1);

        Deck imported = Deck.restore("imp-1", "Imported Deck", List.of(), T1, null, null, false, 20, 0, null);
        workspace.addImportedDeck(imported);
        assertEquals("Imported Deck", workspace.getDeckOrThrow("imp-1").getName());

        Deck duplicateName = Deck.restore("imp-2", "existing", List.of(), T1, null, null, false, 20, 0, null);
        ValidationException nameEx = assertThrows(ValidationException.class,
                () -> workspace.addImportedDeck(duplicateName));
        assertEquals(ErrorCode.DECK_NAME_DUPLICATE, nameEx.getErrorCode());

        Deck duplicateId = Deck.restore(existing.getId(), "Other", List.of(), T1, null, null, false, 20, 0, null);
        assertThrows(IllegalArgumentException.class, () -> workspace.addImportedDeck(duplicateId));

        Deck tombstoneCollision = Deck.restore(deleted.getId(), "Revived", List.of(), T1, null, null, false, 20, 0,
                null);
        assertThrows(IllegalArgumentException.class, () -> workspace.addImportedDeck(tombstoneCollision));
    }

    /**
     * Verifies that {@link Workspace#applySyncedDeck} inserts new remote decks,
     * replaces existing decks with the same ID, clears stale tombstones, and
     * rejects name collisions against other decks.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: applySyncedDeck inserts/replaces synced decks, clears tombstones, and guards names")
    void applySyncedDeckReconcilesRemoteDecksAndGuardsNames() throws ValidationException {
        Workspace workspace = new Workspace();
        Deck local = workspace.createDeck("Local Deck", T0);
        Deck removed = workspace.createDeck("Removed", T0);
        workspace.deleteDeck(removed.getId(), T0);

        Deck revivedRemote = Deck.restore(removed.getId(), "Revived Remote", List.of(), T1, T1, null, false, 20, 0,
                null);
        workspace.applySyncedDeck(revivedRemote);
        assertEquals("Revived Remote", workspace.getDeckOrThrow(removed.getId()).getName());
        assertFalse(workspace.getDeletedDeckTombstones().containsKey(removed.getId()));

        Deck updatedLocal = Deck.restore(local.getId(), "Local Deck", List.of(), T1, T1, null, false, 15, 0, null);
        workspace.applySyncedDeck(updatedLocal);
        assertEquals(Optional.of(15), workspace.getDeckOrThrow(local.getId()).getDailyNewCardsLimit());

        Deck collidingName = Deck.restore("remote-other", "local deck", List.of(), T1, T1, null, false, 20, 0, null);
        ValidationException ex = assertThrows(ValidationException.class,
                () -> workspace.applySyncedDeck(collidingName));
        assertEquals(ErrorCode.DECK_NAME_DUPLICATE, ex.getErrorCode());
    }

    /**
     * Verifies that {@link Workspace#applyRemoteDeletion} removes active decks or
     * stale tombstones without generating new local tombstones.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: applyRemoteDeletion removes deck or tombstone idempotently without creating a tombstone")
    void applyRemoteDeletionRemovesWithoutCreatingTombstone() throws ValidationException {
        Workspace workspace = new Workspace();
        Deck active = workspace.createDeck("Active", T0);
        Deck tombstoned = workspace.createDeck("Tombstoned", T0);
        workspace.deleteDeck(tombstoned.getId(), T0);

        assertTrue(workspace.applyRemoteDeletion(active.getId()));
        assertEquals(Optional.empty(), workspace.findDeck(active.getId()));
        assertFalse(workspace.getDeletedDeckTombstones().containsKey(active.getId()));

        assertTrue(workspace.applyRemoteDeletion(tombstoned.getId()));
        assertFalse(workspace.getDeletedDeckTombstones().containsKey(tombstoned.getId()));
        assertFalse(workspace.applyRemoteDeletion("already-missing"));

        assertThrows(IllegalArgumentException.class, () -> workspace.applyRemoteDeletion(null));
        assertThrows(IllegalArgumentException.class, () -> workspace.applyRemoteDeletion("  "));
    }

    /**
     * Verifies preference updates and logical date delegation on {@link Workspace}.
     *
     * <p>
     * Requirements: REQ-20.
     * </p>
     */
    @Test
    @DisplayName("REQ-20: Workspace updates preferences and delegates logical date calculation")
    void preferencesAndLogicalDateDelegateCorrectly() {
        Workspace workspace = new Workspace();
        UserPreferences updated = new UserPreferences(LocalTime.of(5, 0), AppLanguage.EN, true);

        workspace.updatePreferences(updated);
        assertEquals(updated, workspace.getPreferences());

        ZonedDateTime beforeRollover = ZonedDateTime.of(2026, 10, 15, 4, 30, 0, 0, ZoneId.of("Europe/Rome"));
        assertEquals(LocalDate.of(2026, 10, 14), workspace.computeLogicalDate(beforeRollover));
        assertThrows(NullPointerException.class, () -> workspace.updatePreferences(null));
    }

    /**
     * Verifies that {@link Workspace#countActiveDueCards(LocalDate)} sums due
     * review cards only across active (non-archived) decks.
     *
     * <p>
     * Requirements: REQ-19, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-19, REQ-22: countActiveDueCards counts only due cards in non-archived decks")
    void countActiveDueCardsExcludesArchivedDecksAndNewCards() throws ValidationException {
        Workspace workspace = new Workspace();
        Deck activeDeck = workspace.createDeck("Active", T0);
        Deck archivedDeck = workspace.createDeck("Archived", T0);

        Flashcard dueCard = activeDeck.addCard("Due", "A", CardType.BASIC, T0).getFirst();
        activeDeck.addCard("New", "A", CardType.BASIC, T0);
        activeDeck.setCardDueDate(dueCard.getId(), TODAY, TODAY, T0);

        Flashcard archivedDue = archivedDeck.addCard("Archived Due", "A", CardType.BASIC, T0).getFirst();
        archivedDeck.setCardDueDate(archivedDue.getId(), TODAY, TODAY, T0);
        archivedDeck.archive(T0);

        assertEquals(1, workspace.countActiveDueCards(TODAY));
        assertThrows(NullPointerException.class, () -> workspace.countActiveDueCards(null));
    }
}