package it.unibg.kranki.db.local;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.ImportExportException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.Flashcard;
import it.unibg.kranki.core.model.ReviewProgress;
import it.unibg.kranki.core.types.CardFlag;
import it.unibg.kranki.core.types.CardStatus;
import it.unibg.kranki.core.types.CardType;

/**
 * Unit tests for {@link JsonDeckExchange}.
 *
 * <p>
 * Requirements: REQ-04, REQ-11.
 * </p>
 */
public class JsonDeckExchangeTest {
    private static final Instant EXPORT_TIME = Instant.parse("2026-04-15T12:00:00Z");

    @TempDir
    Path tempDir;

    private final JsonDeckExchange exchange = new JsonDeckExchange();

    /**
     * Verifies exporting and importing a deck in plain {@code .json} format
     * preserves deck metadata, cards, tags, and reversed twin links, creating
     * missing parent directories when needed.
     *
     * <p>
     * Requirements: REQ-04, REQ-11.
     * </p>
     */
    @Test
    @DisplayName("REQ-04, REQ-11: Round-trips a deck using plain .json exchange format")
    void roundTripsDeckInPlainJsonFormat() throws ValidationException, ImportExportException {
        Deck original = createSampleDeck();
        Path targetFile = tempDir.resolve("nested").resolve("algorithms.json");

        exchange.exportDeck(original, targetFile);
        assertTrue(Files.isRegularFile(targetFile));

        Deck imported = exchange.importDeck(targetFile);
        assertDeckContentMatches(original, imported);
    }

    /**
     * Verifies exporting and importing a deck in compressed {@code .kranki} (ZIP)
     * format, including case-insensitive extension handling.
     *
     * <p>
     * Requirements: REQ-04, REQ-11.
     * </p>
     */
    @Test
    @DisplayName("REQ-04, REQ-11: Round-trips a deck using compressed .kranki archive format")
    void roundTripsDeckInKrankiArchiveFormat() throws ValidationException, ImportExportException {
        Deck original = createSampleDeck();
        Path targetFile = tempDir.resolve("algorithms.KRANKI");

        exchange.exportDeck(original, targetFile);
        assertTrue(Files.isRegularFile(targetFile));

        Deck imported = exchange.importDeck(targetFile);
        assertDeckContentMatches(original, imported);
    }

    /**
     * Verifies that exporting to an unsupported file extension fails with
     * {@link ErrorCode#EXPORT_FAILED}.
     *
     * <p>
     * Requirements: REQ-04.
     * </p>
     */
    @Test
    @DisplayName("REQ-04: Rejects unsupported export file extensions")
    void rejectsUnsupportedExportFormat() throws ValidationException {
        Deck deck = createSampleDeck();
        Path unsupportedTarget = tempDir.resolve("algorithms.txt");

        ImportExportException ex = assertThrows(ImportExportException.class,
                () -> exchange.exportDeck(deck, unsupportedTarget));
        assertEquals(ErrorCode.EXPORT_FAILED, ex.getErrorCode());
    }

    /**
     * Verifies that importing from a missing file or a directory fails with
     * {@link ErrorCode#IMPORT_FAILED}, and unsupported extensions fail with
     * {@link ErrorCode#IMPORT_INVALID_FILE}.
     *
     * <p>
     * Requirements: REQ-04.
     * </p>
     */
    @Test
    @DisplayName("REQ-04: Rejects missing files, directories, and unsupported import extensions")
    void rejectsMissingOrUnsupportedImportFiles() throws IOException {
        Path missingFile = tempDir.resolve("missing.json");
        ImportExportException missingEx = assertThrows(ImportExportException.class,
                () -> exchange.importDeck(missingFile));
        assertEquals(ErrorCode.IMPORT_FAILED, missingEx.getErrorCode());

        ImportExportException dirEx = assertThrows(ImportExportException.class, () -> exchange.importDeck(tempDir));
        assertEquals(ErrorCode.IMPORT_FAILED, dirEx.getErrorCode());

        Path txtFile = tempDir.resolve("notes.txt");
        Files.writeString(txtFile, "plain text", StandardCharsets.UTF_8);
        ImportExportException formatEx = assertThrows(ImportExportException.class, () -> exchange.importDeck(txtFile));
        assertEquals(ErrorCode.IMPORT_INVALID_FILE, formatEx.getErrorCode());
    }

    /**
     * Verifies that corrupted JSON content inside a {@code .json} file fails with
     * {@link ErrorCode#IMPORT_INVALID_FILE}.
     *
     * <p>
     * Requirements: REQ-04.
     * </p>
     */
    @Test
    @DisplayName("REQ-04: Rejects corrupted deck content in .json import file")
    void rejectsCorruptedPlainJsonFile() throws IOException {
        Path corruptedJson = tempDir.resolve("corrupted.json");
        Files.writeString(corruptedJson, "{not-valid-deck-json", StandardCharsets.UTF_8);

        ImportExportException ex = assertThrows(ImportExportException.class, () -> exchange.importDeck(corruptedJson));
        assertEquals(ErrorCode.IMPORT_INVALID_FILE, ex.getErrorCode());
    }

    /**
     * Verifies that {@code .kranki} archives that are corrupted, missing
     * {@code deck.json}, or contain Zip Slip path-traversal entries are rejected
     * with {@link ErrorCode#IMPORT_INVALID_FILE}.
     *
     * <p>
     * Requirements: REQ-04.
     * </p>
     */
    @Test
    @DisplayName("REQ-04: Rejects corrupted, incomplete, and Zip-Slip .kranki archives")
    void rejectsInvalidAndZipSlipKrankiArchives() throws IOException {
        Path notAZip = tempDir.resolve("garbage.kranki");
        Files.writeString(notAZip, "not a zip archive", StandardCharsets.UTF_8);
        ImportExportException garbageEx = assertThrows(ImportExportException.class, () -> exchange.importDeck(notAZip));
        assertEquals(ErrorCode.IMPORT_INVALID_FILE, garbageEx.getErrorCode());

        Path missingDeckEntry = tempDir.resolve("empty-archive.kranki");
        writeZipArchive(missingDeckEntry, "other.txt", "hello");
        ImportExportException missingEx = assertThrows(ImportExportException.class,
                () -> exchange.importDeck(missingDeckEntry));
        assertEquals(ErrorCode.IMPORT_INVALID_FILE, missingEx.getErrorCode());

        Path zipSlipArchive = tempDir.resolve("zipslip.kranki");
        writeZipArchive(zipSlipArchive, "../deck.json", "{}");
        ImportExportException slipEx = assertThrows(ImportExportException.class,
                () -> exchange.importDeck(zipSlipArchive));
        assertEquals(ErrorCode.IMPORT_INVALID_FILE, slipEx.getErrorCode());
    }

    private static Deck createSampleDeck() throws ValidationException {
        Flashcard basic = Flashcard.restore("c-basic", "Complexity of binary search?", "O(log n)",
                ReviewProgress.initial(), CardType.BASIC, CardStatus.ACTIVE, null, CardFlag.NONE, Set.of("search"),
                null);
        Flashcard rev1 = Flashcard.restore("c-rev-1", "LIFO", "Stack", ReviewProgress.initial(), CardType.REVERSED,
                CardStatus.ACTIVE, null, CardFlag.NONE, Set.of("structures"), "c-rev-2");
        Flashcard rev2 = Flashcard.restore("c-rev-2", "Stack", "LIFO", ReviewProgress.initial(), CardType.REVERSED,
                CardStatus.ACTIVE, null, CardFlag.NONE, Set.of("structures"), "c-rev-1");
        return Deck.restore("deck-exp", "Algorithms", List.of(basic, rev1, rev2), EXPORT_TIME, null, null, false, null,
                0, null);
    }

    private static void assertDeckContentMatches(Deck expected, Deck actual) throws ValidationException {
        assertEquals(expected.getId(), actual.getId());
        assertEquals(expected.getName(), actual.getName());
        assertEquals(expected.getTotalCardCount(), actual.getTotalCardCount());
        assertEquals("O(log n)", actual.getCardOrThrow("c-basic").getBack());
        assertEquals(Set.of("search"), actual.getCardOrThrow("c-basic").getTags());
        assertEquals(Optional.of("c-rev-2"), actual.getCardOrThrow("c-rev-1").getLinkedCardId());
        assertEquals(Optional.of("c-rev-1"), actual.getCardOrThrow("c-rev-2").getLinkedCardId());
    }

    private static void writeZipArchive(Path archivePath, String entryName, String content) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(archivePath))) {
            zos.putNextEntry(new ZipEntry(entryName));
            zos.write(content.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
    }
}
