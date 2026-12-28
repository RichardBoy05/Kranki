package it.unibg.kranki.db.local;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.model.DailyStats;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.Flashcard;
import it.unibg.kranki.core.model.ReviewProgress;
import it.unibg.kranki.core.model.StudyStats;
import it.unibg.kranki.core.model.UserPreferences;
import it.unibg.kranki.core.model.Workspace;
import it.unibg.kranki.core.types.AppLanguage;
import it.unibg.kranki.core.types.CardFlag;
import it.unibg.kranki.core.types.CardStatus;
import it.unibg.kranki.core.types.CardType;
import it.unibg.kranki.db.config.LocalConfig;

/**
 * Unit tests for {@link JsonLocalRepository}.
 *
 * <p>
 * Requirements: REQ-02, REQ-19, REQ-20, REQ-21, REQ-22.
 * </p>
 */
public class JsonLocalRepositoryTest {
    private static final Instant T1 = Instant.parse("2026-04-15T09:00:00Z");
    private static final Instant T2 = Instant.parse("2026-04-15T11:00:00Z");
    private static final LocalDate STUDY_DATE = LocalDate.of(2026, 4, 15);

    @TempDir
    Path tempDir;

    private LocalConfig localConfig;
    private JsonLocalRepository repository;

    @BeforeEach
    void setUp() {
        localConfig = new LocalConfig(tempDir, "user-1");
        repository = new JsonLocalRepository(localConfig);
    }

    /**
     * Verifies that loading from an empty user directory returns an empty workspace
     * with default user preferences and no pending tombstones.
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-20: Loads empty workspace with default preferences when no files exist")
    void loadsEmptyWorkspaceWhenDirectoryDoesNotExist() throws StorageException {
        Workspace workspace = repository.loadWorkspace();

        assertTrue(workspace.getDecks().isEmpty());
        assertTrue(workspace.getDeletedDeckTombstones().isEmpty());
        assertEquals(new UserPreferences(), workspace.getPreferences());
    }

    /**
     * Verifies that saved decks (including cards and REQ-19 settings) are written
     * atomically and reloaded identically, and that overwriting updates the stored
     * file cleanly.
     *
     * <p>
     * Requirements: REQ-02, REQ-19.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-19: Saves and reloads decks atomically including cards and deck settings")
    void savesUpdatesAndReloadsDeck() throws StorageException, ValidationException {
        Flashcard card = Flashcard.restore("card-1", "What is DIP?", "Dependency Inversion Principle",
                ReviewProgress.initial(), CardType.BASIC, CardStatus.ACTIVE, null, CardFlag.BLUE, Set.of("arch"), null);
        Deck deck = Deck.restore("deck-1", "Software Design", List.of(card), T1, null, LocalDate.of(2026, 6, 10), true,
                10, 2, STUDY_DATE);

        repository.saveDeck(deck);

        assertTrue(Files.exists(localConfig.getDeckFile("deck-1")));
        assertTrue(Files.exists(localConfig.getDecksIndexFile()));
        assertFalse(Files.exists(localConfig.getDeckFile("deck-1").resolveSibling("deck-1.json.tmp")));

        Workspace loaded = repository.loadWorkspace();
        assertEquals(1, loaded.getDecks().size());
        Deck reloaded = loaded.getDeckOrThrow("deck-1");
        assertEquals("Software Design", reloaded.getName());
        assertTrue(reloaded.isArchived());
        assertEquals(Optional.of(10), reloaded.getDailyNewCardsLimit());
        assertEquals(2, reloaded.getPersistedNewCardsStudiedToday());
        assertEquals(1, reloaded.getTotalCardCount());
        assertEquals("What is DIP?", reloaded.getCardOrThrow("card-1").getFront());
    }

    /**
     * Verifies that deleting a deck removes its JSON file, records a tombstone in
     * the local index, and that removing synchronized tombstones cleans only
     * deleted entries without affecting active decks.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: Deletes deck file, records tombstone, and clears synchronized tombstones")
    void deletesDeckRecordsTombstoneAndRemovesSynchronizedTombstones() throws StorageException, ValidationException {
        Deck activeDeck = createSimpleDeck("deck-active", "Active Deck", T1);
        Deck removedDeck = createSimpleDeck("deck-old", "Old Deck", T1);
        repository.saveDeck(activeDeck);
        repository.saveDeck(removedDeck);

        repository.deleteDeck("deck-old", T2);

        assertFalse(Files.exists(localConfig.getDeckFile("deck-old")));
        Workspace afterDelete = repository.loadWorkspace();
        assertEquals(1, afterDelete.getDecks().size());
        assertEquals(Map.of("deck-old", T2), afterDelete.getDeletedDeckTombstones());

        // Removing tombstones ignores blank IDs and does not touch active deck entries
        repository.removeDeckTombstones(List.of("deck-old", "deck-active", "  "));

        Workspace afterAck = repository.loadWorkspace();
        assertEquals(1, afterAck.getDecks().size());
        assertTrue(afterAck.getDeletedDeckTombstones().isEmpty());
    }

    /**
     * Verifies that user preferences are persisted to {@code meta.json} and
     * restored on subsequent workspace loads.
     *
     * <p>
     * Requirements: REQ-02, REQ-20.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-20: Saves and reloads custom user preferences")
    void savesAndReloadsPreferences() throws StorageException {
        UserPreferences custom = new UserPreferences(LocalTime.of(6, 15), AppLanguage.EN, true);

        repository.savePreferences(custom);
        Workspace loaded = repository.loadWorkspace();

        assertEquals(custom, loaded.getPreferences());
    }

    /**
     * Verifies that study statistics partitions are saved per month, loaded back
     * into a unified {@link StudyStats} aggregate, and deleted when overwritten
     * with an empty map.
     *
     * <p>
     * Requirements: REQ-02, REQ-21, REQ-22.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-21, REQ-22: Saves, reloads, and deletes empty monthly stats partitions")
    void savesReloadsAndDeletesMonthlyStatsPartitions() throws StorageException {
        assertEquals(0, repository.loadStats().getTotalReviews());

        YearMonth march = YearMonth.of(2026, 3);
        YearMonth april = YearMonth.of(2026, 4);
        DailyStats marchDay = new DailyStats(1, 0, 3, 1, 20_000L, true);
        DailyStats aprilDay = new DailyStats(0, 2, 4, 0, 35_000L, false);

        repository.saveStatsPartition(march, Map.of(LocalDate.of(2026, 3, 30), marchDay));
        repository.saveStatsPartition(april, Map.of(LocalDate.of(2026, 4, 15), aprilDay));

        StudyStats loaded = repository.loadStats();
        assertEquals(11, loaded.getTotalReviews());
        assertEquals(55_000L, loaded.getTotalStudyTimeMillis());
        assertEquals(marchDay, loaded.getDailyStatsOrEmpty(LocalDate.of(2026, 3, 30)));
        assertEquals(aprilDay, loaded.getDailyStatsOrEmpty(LocalDate.of(2026, 4, 15)));

        repository.saveStatsPartition(march, Map.of());
        assertFalse(Files.exists(localConfig.getStatsPartitionFile(march)));
        assertEquals(6, repository.loadStats().getTotalReviews());
    }

    /**
     * Verifies that corrupted local preference, index, or deck files raise a
     * {@link StorageException} with {@link ErrorCode#STORAGE_READ_FAILED}.
     *
     * <p>
     * Requirements: REQ-02.
     * </p>
     */
    @Test
    @DisplayName("REQ-02: Throws STORAGE_READ_FAILED on corrupted meta, index, or deck files")
    void throwsStorageExceptionOnCorruptedWorkspaceFiles() throws IOException {
        writeRawFile(localConfig.getMetaFile(), "{corrupted-meta");
        StorageException metaEx = assertThrows(StorageException.class, repository::loadWorkspace);
        assertEquals(ErrorCode.STORAGE_READ_FAILED, metaEx.getErrorCode());
        Files.delete(localConfig.getMetaFile());

        writeRawFile(localConfig.getDecksIndexFile(), "{corrupted-index");
        StorageException indexEx = assertThrows(StorageException.class, repository::loadWorkspace);
        assertEquals(ErrorCode.STORAGE_READ_FAILED, indexEx.getErrorCode());
        Files.delete(localConfig.getDecksIndexFile());

        writeRawFile(localConfig.getDeckFile("bad-deck"), "{corrupted-deck");
        StorageException deckEx = assertThrows(StorageException.class, repository::loadWorkspace);
        assertEquals(ErrorCode.STORAGE_READ_FAILED, deckEx.getErrorCode());
    }

    /**
     * Verifies that inconsistent local workspace files (e.g., two deck files with
     * duplicate names) raise {@link StorageException}.
     *
     * <p>
     * Requirements: REQ-02, REQ-06.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-06: Throws STORAGE_READ_FAILED on inconsistent duplicate deck names")
    void throwsStorageExceptionOnInconsistentDuplicateDecks() throws StorageException, ValidationException {
        repository.saveDeck(createSimpleDeck("deck-a", "Algorithms", T1));
        repository.saveDeck(createSimpleDeck("deck-b", "algorithms", T2));

        StorageException ex = assertThrows(StorageException.class, repository::loadWorkspace);
        assertEquals(ErrorCode.STORAGE_READ_FAILED, ex.getErrorCode());
    }

    /**
     * Verifies that invalid statistics file names or corrupted monthly JSON files
     * raise a {@link StorageException} with {@link ErrorCode#STORAGE_READ_FAILED}.
     *
     * <p>
     * Requirements: REQ-02, REQ-21.
     * </p>
     */
    @Test
    @DisplayName("REQ-02, REQ-21: Throws STORAGE_READ_FAILED on invalid or corrupted stats files")
    void throwsStorageExceptionOnInvalidOrCorruptedStatsFiles() throws IOException {
        Path badNameFile = localConfig.getStatsDirectory().resolve("not-a-month.json");
        writeRawFile(badNameFile, "{}");
        StorageException nameEx = assertThrows(StorageException.class, repository::loadStats);
        assertEquals(ErrorCode.STORAGE_READ_FAILED, nameEx.getErrorCode());
        Files.delete(badNameFile);

        Path badContentFile = localConfig.getStatsPartitionFile(YearMonth.of(2026, 4));
        writeRawFile(badContentFile, "{broken-stats");
        StorageException contentEx = assertThrows(StorageException.class, repository::loadStats);
        assertEquals(ErrorCode.STORAGE_READ_FAILED, contentEx.getErrorCode());
    }

    private static Deck createSimpleDeck(String id, String name, Instant updatedAt) throws ValidationException {
        return Deck.restore(id, name, List.of(), updatedAt, null, null, false, Deck.DEFAULT_DAILY_NEW_CARDS_LIMIT, 0,
                null);
    }

    private static void writeRawFile(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }
}
