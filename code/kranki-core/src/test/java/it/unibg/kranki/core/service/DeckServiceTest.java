package it.unibg.kranki.core.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import it.unibg.kranki.core.dto.BrowserCardView;
import it.unibg.kranki.core.dto.CardQuery;
import it.unibg.kranki.core.dto.CardRef;
import it.unibg.kranki.core.dto.DeckSettingsView;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.fake.FakeDeckExchangePort;
import it.unibg.kranki.core.fake.FakeLocalRepository;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.Flashcard;
import it.unibg.kranki.core.model.ReviewProgress;
import it.unibg.kranki.core.model.StudyStats;
import it.unibg.kranki.core.model.UserPreferences;
import it.unibg.kranki.core.model.Workspace;
import it.unibg.kranki.core.observer.WorkspaceEvent;
import it.unibg.kranki.core.observer.WorkspaceEventType;
import it.unibg.kranki.core.observer.WorkspaceNotifier;
import it.unibg.kranki.core.types.AppLanguage;
import it.unibg.kranki.core.types.CardFlag;
import it.unibg.kranki.core.types.CardStatus;
import it.unibg.kranki.core.types.CardType;
import it.unibg.kranki.core.types.ReviewRating;

/**
 * Orchestration unit tests for {@link DeckService} covering deck/card
 * persistence-before-notify ordering, rollback on storage failure, clean export
 * and ID-remapped import, browser query scoping, auto-bury rollover handling,
 * and batch card mutations.
 *
 * <p>
 * Requirements: REQ-04, REQ-06, REQ-07, REQ-08, REQ-11, REQ-14, REQ-17, REQ-19,
 * REQ-20, REQ-22.
 * </p>
 */
class DeckServiceTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-10-15T10:00:00Z");
    private static final LocalDate LOGICAL_TODAY = LocalDate.of(2026, 10, 15);
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);

    private AppSession appSession;
    private WorkspaceNotifier notifier;
    private FakeLocalRepository localRepository;
    private FakeDeckExchangePort deckExchangePort;
    private Workspace workspace;
    private StudyStats studyStats;
    private DeckService deckService;

    @BeforeEach
    void setUp() {
        appSession = new AppSession();
        notifier = new WorkspaceNotifier();
        localRepository = new FakeLocalRepository();
        deckExchangePort = new FakeDeckExchangePort();
        workspace = new Workspace();
        studyStats = StudyStats.empty();
        appSession.open("user@unibg.it", workspace, studyStats);
        deckService = new DeckService(appSession, notifier, localRepository, deckExchangePort, FIXED_CLOCK);
    }

    /**
     * Verifies that deck creation validates the exam deadline before mutating the
     * workspace and persists the new deck before notifying observers.
     *
     * <p>
     * Requirements: REQ-06, REQ-14, REQ-19.
     * </p>
     */
    @Test
    @DisplayName("REQ-06, REQ-14, REQ-19: createDeck validates deadline and saves before notifying")
    void createDeckPersistsBeforeNotifyingAndValidatesExamDeadline() throws Exception {
        List<WorkspaceEvent> events = new ArrayList<>();
        AtomicBoolean verifiedInsideObserver = new AtomicBoolean(false);
        notifier.addObserver(event -> {
            events.add(event);
            assertEquals(WorkspaceEventType.DECKS_CHANGED, event.type());
            Deck saved = localRepository.getSavedDeck(event.deckId()).orElseThrow();
            assertEquals("Algorithms", saved.getName());
            assertEquals(LOGICAL_TODAY.plusDays(5), saved.getExamDeadline().orElseThrow());
            verifiedInsideObserver.set(true);
        });

        ValidationException invalidDeadline = assertThrows(ValidationException.class,
                () -> deckService.createDeck("Invalid", LOGICAL_TODAY));
        assertEquals(ErrorCode.DECK_INVALID_EXAM_DEADLINE, invalidDeadline.getErrorCode());
        assertEquals(0, localRepository.getSaveDeckCalls());
        assertTrue(deckService.getDecks(true).isEmpty());
        assertTrue(events.isEmpty());

        deckService.createDeck("Algorithms", LOGICAL_TODAY.plusDays(5));

        assertTrue(verifiedInsideObserver.get());
        assertEquals(1, events.size());
    }

    /**
     * Ensures a storage failure during deck creation rolls back the in-memory deck
     * without leaving a deletion tombstone or emitting notifications.
     *
     * <p>
     * Requirements: REQ-06.
     * </p>
     */
    @Test
    @DisplayName("REQ-06: createDeck rolls back workspace on storage failure")
    void createDeckRollsBackInMemoryWhenSaveFails() {
        List<WorkspaceEvent> events = new ArrayList<>();
        notifier.addObserver(events::add);
        localRepository.setSaveDeckFailure(new StorageException(ErrorCode.STORAGE_WRITE_FAILED, "Disk full"));

        StorageException failure = assertThrows(StorageException.class,
                () -> deckService.createDeck("Algorithms", null));

        assertEquals(ErrorCode.STORAGE_WRITE_FAILED, failure.getErrorCode());
        assertTrue(deckService.getDecks(true).isEmpty());
        assertTrue(workspace.getDeletedDeckTombstones().isEmpty());
        assertTrue(events.isEmpty());
    }

    /**
     * Verifies that updating deck settings persists once, preserves an unchanged
     * overdue deadline, suppresses no-op updates, and rolls back in-memory state if
     * persistence fails.
     *
     * <p>
     * Requirements: REQ-06, REQ-14, REQ-19, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-06, REQ-14, REQ-19, REQ-22: updateDeckSettings saves once and rolls back on failure")
    void updateDeckSettingsSavesOncePreservesUnchangedDeadlineAndRollsBackOnFailure() throws Exception {
        LocalDate overdueDeadline = LOGICAL_TODAY.minusDays(2);
        Deck deck = Deck.restore("deck-1", "Original", List.of(), FIXED_INSTANT, null, overdueDeadline, false, 20, 0,
                null);
        workspace.addImportedDeck(deck);

        List<WorkspaceEvent> events = new ArrayList<>();
        notifier.addObserver(events::add);

        deckService.updateDeckSettings("deck-1", "Renamed", 5, overdueDeadline, false);
        assertEquals(1, localRepository.getSaveDeckCalls());
        assertEquals(1, events.size());
        DeckSettingsView updated = deckService.getDeckSettings("deck-1");
        assertEquals("Renamed", updated.deck().name());
        assertEquals(5, updated.dailyNewCardsLimit());
        assertEquals(overdueDeadline, updated.deck().examDeadline());

        // Repeating the exact same settings must be a no-op.
        deckService.updateDeckSettings("deck-1", "Renamed", 5, overdueDeadline, false);
        assertEquals(1, localRepository.getSaveDeckCalls());
        assertEquals(1, events.size());

        // A failing save must restore the previous in-memory snapshot without
        // notifying.
        localRepository.setSaveDeckFailure(new StorageException(ErrorCode.STORAGE_WRITE_FAILED, "Disk full"));
        assertThrows(StorageException.class,
                () -> deckService.updateDeckSettings("deck-1", "Broken", 12, LOGICAL_TODAY.plusDays(4), true));

        DeckSettingsView afterRollback = deckService.getDeckSettings("deck-1");
        assertEquals("Renamed", afterRollback.deck().name());
        assertEquals(5, afterRollback.dailyNewCardsLimit());
        assertEquals(overdueDeadline, afterRollback.deck().examDeadline());
        assertFalse(afterRollback.deck().archived());
        assertEquals(1, events.size());
    }

    /**
     * Verifies that deck deletion preserves the workspace when storage deletion
     * fails, and otherwise removes the deck, notifies observers, and reconciles
     * today's streak qualification when the last blocking due card disappears.
     *
     * <p>
     * Requirements: REQ-02, REQ-06, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-06, REQ-22: deleteDeck persists deletion and reconciles streak")
    void deleteDeckPersistsBeforeRemovingFromWorkspaceAndReconcilesStreak() throws Exception {
        Flashcard dueCard = Flashcard.restore("card-1", "Q", "A", new ReviewProgress(1, 2, 2.5, LOGICAL_TODAY, 0),
                CardType.BASIC, CardStatus.ACTIVE, null, CardFlag.NONE, Set.of(), null);
        Deck deck = Deck.restore("deck-due", "Blocking", List.of(dueCard), FIXED_INSTANT, null, null, false, 20, 0,
                null);
        workspace.addImportedDeck(deck);
        studyStats.recordReview(LOGICAL_TODAY, ReviewRating.GOOD, 2_000L, false);

        List<WorkspaceEvent> events = new ArrayList<>();
        notifier.addObserver(events::add);

        localRepository.setDeleteDeckFailure(new StorageException(ErrorCode.STORAGE_WRITE_FAILED, "Cannot delete"));
        assertThrows(StorageException.class, () -> deckService.deleteDeck("deck-due"));
        assertTrue(workspace.findDeck("deck-due").isPresent());
        assertTrue(events.isEmpty());

        localRepository.setDeleteDeckFailure(null);
        deckService.deleteDeck("deck-due");

        assertTrue(workspace.findDeck("deck-due").isEmpty());
        assertTrue(localRepository.getDeletedDecks().containsKey("deck-due"));
        assertEquals(1, events.size());
        assertEquals(WorkspaceEventType.DECKS_CHANGED, events.getFirst().type());
        assertTrue(studyStats.isStreakCompletedOn(LOGICAL_TODAY));
        assertTrue(localRepository.getSavedStatsPartition(YearMonth.from(LOGICAL_TODAY)).get(LOGICAL_TODAY)
                .streakQualified());
    }

    /**
     * Verifies that creating and updating a reversed flashcard coordinates both
     * linked twin cards, deduplicates tags, persists changes, and emits scoped card
     * change events.
     *
     * <p>
     * Requirements: REQ-07, REQ-11, REQ-17.
     * </p>
     */
    @Test
    @DisplayName("REQ-07, REQ-11, REQ-17: reversed cards coordinate twins and normalized tags")
    void createAndUpdateReversedCardCoordinatesTwinsAndTags() throws Exception {
        Deck deck = workspace.createDeck("Languages", FIXED_INSTANT);
        List<WorkspaceEvent> events = new ArrayList<>();
        notifier.addObserver(events::add);

        deckService.createCard(deck.getId(), CardType.REVERSED, "Hello", "Ciao",
                List.of("  greetings ", "greetings", "   "));

        Deck savedAfterCreate = localRepository.getSavedDeck(deck.getId()).orElseThrow();
        assertEquals(2, savedAfterCreate.getTotalCardCount());
        Flashcard first = savedAfterCreate.getCards().get(0);
        Flashcard second = savedAfterCreate.getCards().get(1);
        assertEquals(second.getId(), first.getLinkedCardId().orElseThrow());
        assertEquals(first.getId(), second.getLinkedCardId().orElseThrow());
        assertEquals(Set.of("greetings"), first.getTags());
        assertEquals(Set.of("greetings"), second.getTags());
        assertEquals(WorkspaceEventType.CARDS_CHANGED, events.getLast().type());
        assertEquals(deck.getId(), events.getLast().deckId());

        deckService.updateCard(deck.getId(), first.getId(), "Hi", "Salve", List.of("informal"));

        Deck savedAfterUpdate = localRepository.getSavedDeck(deck.getId()).orElseThrow();
        Flashcard updatedFirst = savedAfterUpdate.getCardOrThrow(first.getId());
        Flashcard updatedSecond = savedAfterUpdate.getCardOrThrow(second.getId());
        assertEquals("Hi", updatedFirst.getFront());
        assertEquals("Salve", updatedFirst.getBack());
        assertEquals("Salve", updatedSecond.getFront());
        assertEquals("Hi", updatedSecond.getBack());
        assertEquals(Set.of("informal"), updatedFirst.getTags());
        assertEquals(Set.of("informal"), updatedSecond.getTags());
        assertEquals(2, events.size());
    }

    /**
     * Verifies that newly created cards are automatically buried using the logical
     * study date computed from the rollover preference rather than raw calendar
     * date.
     *
     * <p>
     * Requirements: REQ-07, REQ-20.
     * </p>
     */
    @Test
    @DisplayName("REQ-07, REQ-20: createCard applies auto-bury using logical rollover date")
    void createCardAppliesAutoBuryUsingLogicalToday() throws Exception {
        Clock preRolloverClock = Clock.fixed(Instant.parse("2026-10-15T02:00:00Z"), ZoneOffset.UTC);
        LocalDate expectedLogicalDate = LocalDate.of(2026, 10, 14);
        Workspace autoBuryWorkspace = new Workspace(new UserPreferences(LocalTime.of(4, 0), AppLanguage.IT, true));
        appSession.open("user@unibg.it", autoBuryWorkspace, StudyStats.empty());
        DeckService nightDeckService = new DeckService(appSession, notifier, localRepository, deckExchangePort,
                preRolloverClock);

        Deck deck = autoBuryWorkspace.createDeck("Night Study", preRolloverClock.instant());
        nightDeckService.createCard(deck.getId(), CardType.BASIC, "Question", "Answer", List.of());

        Deck saved = localRepository.getSavedDeck(deck.getId()).orElseThrow();
        Flashcard created = saved.getCards().getFirst();
        assertEquals(CardStatus.BURIED, created.getStatus());
        assertEquals(expectedLogicalDate, created.getBuriedLogicalDate().orElseThrow());
    }

    /**
     * Verifies that exporting a deck writes a clean, shareable copy with reset
     * progress, remapped reversed twin identifiers, default daily limit, and no
     * sync metadata while leaving the source deck unchanged.
     *
     * <p>
     * Requirements: REQ-04.
     * </p>
     */
    @Test
    @DisplayName("REQ-04: exportDeck produces clean shareable copy without mutating source")
    void exportDeckWritesCleanShareableCopyWithoutMutatingSource() throws Exception {
        Flashcard basic = Flashcard.restore("src-basic", "Front", "Back",
                new ReviewProgress(3, 12, 2.3, LOGICAL_TODAY.plusDays(5), 1), CardType.BASIC, CardStatus.SUSPENDED,
                null, CardFlag.RED, Set.of("basic"), null);
        Flashcard rev1 = Flashcard.restore("src-rev-1", "One", "Uno",
                new ReviewProgress(2, 6, 2.5, LOGICAL_TODAY.plusDays(2), 0), CardType.REVERSED, CardStatus.BURIED,
                LOGICAL_TODAY, CardFlag.BLUE, Set.of("pair"), "src-rev-2");
        Flashcard rev2 = Flashcard.restore("src-rev-2", "Uno", "One",
                new ReviewProgress(1, 2, 2.5, LOGICAL_TODAY.plusDays(1), 0), CardType.REVERSED, CardStatus.ACTIVE, null,
                CardFlag.GREEN, Set.of("pair"), "src-rev-1");
        Deck source = Deck.restore("src-deck", "ExportMe", List.of(basic, rev1, rev2), FIXED_INSTANT, FIXED_INSTANT,
                LOGICAL_TODAY.plusDays(10), true, 5, 2, LOGICAL_TODAY);
        workspace.addImportedDeck(source);

        deckService.exportDeck("src-deck", Path.of("export.kranki"));

        Deck exported = deckExchangePort.getLastExportedDeck().orElseThrow();
        assertFalse(exported.getId().equals("src-deck"));
        assertEquals("ExportMe", exported.getName());
        assertTrue(exported.getLastSyncedAt().isEmpty());
        assertTrue(exported.getExamDeadline().isEmpty());
        assertFalse(exported.isArchived());
        assertEquals(Deck.DEFAULT_DAILY_NEW_CARDS_LIMIT, exported.getDailyNewCardsLimit().orElseThrow());

        Set<String> sourceIds = Set.of("src-basic", "src-rev-1", "src-rev-2");
        for (Flashcard card : exported.getCards()) {
            assertFalse(sourceIds.contains(card.getId()));
            assertEquals(ReviewProgress.initial(), card.getProgress());
            assertEquals(CardStatus.ACTIVE, card.getStatus());
            assertEquals(CardFlag.NONE, card.getFlag());
        }
        List<Flashcard> exportedReversed = exported.getCards().stream().filter(c -> c.getType() == CardType.REVERSED)
                .toList();
        assertEquals(2, exportedReversed.size());
        assertEquals(exportedReversed.get(1).getId(), exportedReversed.get(0).getLinkedCardId().orElseThrow());
        assertEquals(exportedReversed.get(0).getId(), exportedReversed.get(1).getLinkedCardId().orElseThrow());
        assertEquals(Set.of("pair"), exportedReversed.get(0).getTags());

        // Original deck in workspace must remain intact.
        assertTrue(source.isArchived());
        assertTrue(source.getExamDeadline().isPresent());
        assertEquals(CardStatus.SUSPENDED, source.getCardOrThrow("src-basic").getStatus());
    }

    /**
     * Verifies that importing a deck regenerates deck and card identifiers while
     * preserving twin links, rejects duplicate deck names, and rolls back when
     * local persistence fails.
     *
     * <p>
     * Requirements: REQ-04, REQ-06.
     * </p>
     */
    @Test
    @DisplayName("REQ-04, REQ-06: importDeck remaps IDs, rejects duplicates, and rolls back")
    void importDeckRegeneratesIdsRejectsDuplicatesAndRollsBackOnSaveFailure() throws Exception {
        Flashcard rev1 = Flashcard.restore("imp-1", "A", "B", ReviewProgress.initial(), CardType.REVERSED,
                CardStatus.ACTIVE, null, CardFlag.NONE, Set.of(), "imp-2");
        Flashcard rev2 = Flashcard.restore("imp-2", "B", "A", ReviewProgress.initial(), CardType.REVERSED,
                CardStatus.ACTIVE, null, CardFlag.NONE, Set.of(), "imp-1");
        Deck rawDeck = Deck.restore("imp-deck", "Imported", List.of(rev1, rev2), FIXED_INSTANT, FIXED_INSTANT, null,
                false, 15, 0, null);
        Path importPath = Path.of("imported.kranki");
        deckExchangePort.seedFile(importPath, rawDeck);

        List<WorkspaceEvent> events = new ArrayList<>();
        notifier.addObserver(events::add);

        deckService.importDeck(importPath);

        assertEquals(1, workspace.getDecks().size());
        Deck imported = workspace.getDecks().getFirst();
        assertFalse(imported.getId().equals("imp-deck"));
        assertTrue(imported.getLastSyncedAt().isEmpty());
        assertEquals(imported.getCards().get(1).getId(), imported.getCards().get(0).getLinkedCardId().orElseThrow());
        assertEquals(1, localRepository.getSaveDeckCalls());
        assertEquals(WorkspaceEventType.DECKS_CHANGED, events.getFirst().type());

        ValidationException duplicate = assertThrows(ValidationException.class,
                () -> deckService.importDeck(importPath));
        assertEquals(ErrorCode.DECK_NAME_DUPLICATE, duplicate.getErrorCode());
        assertEquals(1, localRepository.getSaveDeckCalls());
        assertEquals(1, events.size());

        Path secondPath = Path.of("second.kranki");
        deckExchangePort.seedFile(secondPath,
                Deck.restore("imp-2-deck", "Second", List.of(), FIXED_INSTANT, null, null, false, 20, 0, null));
        localRepository.setSaveDeckFailure(new StorageException(ErrorCode.STORAGE_WRITE_FAILED, "Disk full"));

        assertThrows(StorageException.class, () -> deckService.importDeck(secondPath));
        assertEquals(1, workspace.getDecks().size());
        assertTrue(workspace.getDeletedDeckTombstones().isEmpty());
        assertEquals(1, events.size());
    }

    /**
     * Verifies browser queries, card counts, tag listing, and logical date
     * calculation across active and archived decks when the clock is before the
     * daily rollover hour.
     *
     * <p>
     * Requirements: REQ-08, REQ-17, REQ-20.
     * </p>
     */
    @Test
    @DisplayName("REQ-08, REQ-17, REQ-20: browser queries include archived decks and respect rollover")
    void searchCardsAndQueriesRespectScopeArchivedDecksAndRollover() throws Exception {
        Clock preRolloverClock = Clock.fixed(Instant.parse("2026-10-15T02:00:00Z"), ZoneOffset.UTC);
        DeckService nightDeckService = new DeckService(appSession, notifier, localRepository, deckExchangePort,
                preRolloverClock);

        Deck active = workspace.createDeck("Active", FIXED_INSTANT);
        active.addCard("Java", "JVM", CardType.BASIC, FIXED_INSTANT);
        active.addCardTag(active.getCards().getFirst().getId(), "java", FIXED_INSTANT);

        Deck archived = workspace.createDeck("Archive", FIXED_INSTANT);
        archived.addCard("Heap", "Tree", CardType.BASIC, FIXED_INSTANT);
        archived.addCardTag(archived.getCards().getFirst().getId(), "algorithms", FIXED_INSTANT);
        archived.archive(FIXED_INSTANT);

        assertEquals(LocalDate.of(2026, 10, 14), nightDeckService.getCurrentLogicalDate());

        List<BrowserCardView> allCards = nightDeckService.searchCards(CardQuery.all());
        assertEquals(2, allCards.size());
        assertTrue(allCards.stream().anyMatch(BrowserCardView::deckArchived));
        assertEquals(1, nightDeckService.searchCards(CardQuery.forDeck(active.getId())).size());
        assertEquals(2, nightDeckService.countCards(null));
        assertEquals(1, nightDeckService.countCards(active.getId()));
        assertEquals(List.of("algorithms", "java"), nightDeckService.getAvailableTags(null));
        assertEquals(List.of("java"), nightDeckService.getAvailableTags(active.getId()));

        ValidationException missingDeck = assertThrows(ValidationException.class,
                () -> nightDeckService.searchCards(CardQuery.forDeck("missing-deck")));
        assertEquals(ErrorCode.DECK_NOT_FOUND, missingDeck.getErrorCode());
    }

    /**
     * Verifies that batch card mutations reject invalid references upfront without
     * mutating any card, deduplicate repeated references to save each deck once,
     * emit a single scoped event, and reconcile today's streak qualification.
     *
     * <p>
     * Requirements: REQ-08, REQ-17, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-08, REQ-17, REQ-22: batch validates upfront, saves once, and reconciles streak")
    void batchMutationValidatesUpfrontSavesOnceAndReconcilesStreak() throws Exception {
        Flashcard c1 = Flashcard.restore("c1", "Q1", "A1", new ReviewProgress(1, 2, 2.5, LOGICAL_TODAY, 0),
                CardType.BASIC, CardStatus.ACTIVE, null, CardFlag.NONE, Set.of(), null);
        Flashcard c2 = Flashcard.restore("c2", "Q2", "A2", new ReviewProgress(1, 2, 2.5, LOGICAL_TODAY, 0),
                CardType.BASIC, CardStatus.ACTIVE, null, CardFlag.NONE, Set.of(), null);
        Deck deck = Deck.restore("batch-deck", "Batch", List.of(c1, c2), FIXED_INSTANT, null, null, false, 20, 0, null);
        workspace.addImportedDeck(deck);
        studyStats.recordReview(LOGICAL_TODAY, ReviewRating.GOOD, 1_000L, false);

        List<WorkspaceEvent> events = new ArrayList<>();
        notifier.addObserver(events::add);

        ValidationException missingCard = assertThrows(ValidationException.class, () -> deckService
                .suspendCards(List.of(new CardRef("batch-deck", "c1"), new CardRef("batch-deck", "missing"))));
        assertEquals(ErrorCode.CARD_NOT_FOUND, missingCard.getErrorCode());
        assertEquals(CardStatus.ACTIVE, deck.getCardOrThrow("c1").getStatus());
        assertEquals(0, localRepository.getSaveDeckCalls());
        assertTrue(events.isEmpty());

        // Duplicate c1 reference must still result in a single save and a single scoped
        // event.
        deckService.suspendCards(List.of(new CardRef("batch-deck", "c1"), new CardRef("batch-deck", "c1"),
                new CardRef("batch-deck", "c2")));

        assertEquals(1, localRepository.getSaveDeckCalls());
        assertEquals(1, events.size());
        assertEquals(WorkspaceEventType.CARDS_CHANGED, events.getFirst().type());
        assertEquals("batch-deck", events.getFirst().deckId());
        Deck saved = localRepository.getSavedDeck("batch-deck").orElseThrow();
        assertEquals(CardStatus.SUSPENDED, saved.getCardOrThrow("c1").getStatus());
        assertEquals(CardStatus.SUSPENDED, saved.getCardOrThrow("c2").getStatus());
        assertTrue(studyStats.isStreakCompletedOn(LOGICAL_TODAY));
    }

    /**
     * Verifies that batch mutations spanning multiple decks emit a single global
     * change event and roll back modified deck state when local saving fails.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     */
    @Test
    @DisplayName("REQ-17: multi-deck batch notifies globally and rolls back on save failure")
    void batchMutationAcrossDecksNotifiesGloballyAndRollsBackOnFailure() throws Exception {
        Deck d1 = workspace.createDeck("D1", FIXED_INSTANT);
        Flashcard c1 = d1.addCard("Q1", "A1", CardType.BASIC, FIXED_INSTANT).getFirst();
        Deck d2 = workspace.createDeck("D2", FIXED_INSTANT);
        Flashcard c2 = d2.addCard("Q2", "A2", CardType.BASIC, FIXED_INSTANT).getFirst();

        List<WorkspaceEvent> events = new ArrayList<>();
        notifier.addObserver(events::add);

        deckService.setCardsFlag(List.of(new CardRef(d1.getId(), c1.getId()), new CardRef(d2.getId(), c2.getId())),
                CardFlag.ORANGE);

        assertEquals(2, localRepository.getSaveDeckCalls());
        assertEquals(1, events.size());
        assertEquals(WorkspaceEventType.CARDS_CHANGED, events.getFirst().type());
        assertNull(events.getFirst().deckId());

        localRepository.setSaveDeckFailure(new StorageException(ErrorCode.STORAGE_WRITE_FAILED, "Disk full"));
        assertThrows(StorageException.class,
                () -> deckService.setCardsFlag(List.of(new CardRef(d1.getId(), c1.getId())), CardFlag.GREEN));

        assertEquals(CardFlag.ORANGE, workspace.getDeckOrThrow(d1.getId()).getCardOrThrow(c1.getId()).getFlag());
        assertEquals(1, events.size());
    }
}
