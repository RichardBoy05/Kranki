package it.unibg.kranki.core.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.dto.DeckSummary;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.ImportExportException;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.observer.WorkspaceEventType;
import it.unibg.kranki.core.observer.WorkspaceNotifier;

/**
 * Application service facade managing decks, flashcards, and local deck
 * import/export operations.
 */
public class DeckService {

    private static final Logger LOG = LogManager.getLogger(DeckService.class);

    private final WorkspaceNotifier notifier;
    private final List<DeckSummary> testDecks = new ArrayList<>();

    /**
     * Creates a deck service publishing deck mutations through the shared notifier.
     *
     * @param notifier shared workspace event broadcaster
     */
    public DeckService(WorkspaceNotifier notifier) {
        this.notifier = Objects.requireNonNull(notifier, "Workspace notifier must not be null");
        seedTestDecks();
    }

    /**
     * Returns an immutable snapshot of decks currently in the workspace.
     *
     * @param includeArchived {@code true} to include archived decks, {@code false}
     *                        for active decks only
     * @return immutable list of {@link DeckSummary} projections
     */
    public synchronized List<DeckSummary> getDecks(boolean includeArchived) {
        if (includeArchived) {
            return List.copyOf(testDecks);
        }
        return testDecks.stream().filter(deck -> !deck.archived()).toList();
    }

    /**
     * Creates a new active deck with the given name and notifies workspace
     * observers.
     *
     * @param name desired deck name (must be non-blank and unique,
     *             case-insensitive)
     * @throws ValidationException if the name is blank or already exists
     * @throws StorageException    if persisting the updated workspace fails
     */
    public void createDeck(String name) throws ValidationException, StorageException {
        String trimmedName = validateDeckName(name);
        String createdId;
        synchronized (this) {
            ensureUniqueDeckName(trimmedName, null);
            createdId = UUID.randomUUID().toString();
            testDecks.add(new DeckSummary(createdId, trimmedName, 0, 0, 0, null, false));
        }
        LOG.info("Created deck '{}' ({})", trimmedName, createdId);
        notifier.notifyObservers(WorkspaceEventType.DECKS_CHANGED, createdId);
    }

    /**
     * Renames an existing deck and notifies workspace observers.
     *
     * @param deckId  identifier of the deck to rename
     * @param newName new display name (must be non-blank and unique,
     *                case-insensitive)
     * @throws ValidationException if the deck is not found, or the new name is
     *                             blank or duplicated
     * @throws StorageException    if persisting the updated workspace fails
     */
    public void renameDeck(String deckId, String newName) throws ValidationException, StorageException {
        requireNonBlankId(deckId);
        String trimmedName = validateDeckName(newName);
        synchronized (this) {
            int index = findDeckIndex(deckId);
            ensureUniqueDeckName(trimmedName, deckId);
            DeckSummary current = testDecks.get(index);
            testDecks.set(index, new DeckSummary(current.id(), trimmedName, current.newCount(), current.dueCount(),
                    current.totalCount(), current.examDeadline(), current.archived()));
        }
        LOG.info("Renamed deck {} to '{}'", deckId, trimmedName);
        notifier.notifyObservers(WorkspaceEventType.DECKS_CHANGED, deckId);
    }

    /**
     * Archives or restores an existing deck and notifies workspace observers.
     *
     * @param deckId   identifier of the target deck
     * @param archived {@code true} to archive the deck, {@code false} to restore it
     * @throws ValidationException if the deck identifier does not exist
     * @throws StorageException    if persisting the updated workspace fails
     */
    public void setDeckArchived(String deckId, boolean archived) throws ValidationException, StorageException {
        requireNonBlankId(deckId);
        synchronized (this) {
            int index = findDeckIndex(deckId);
            DeckSummary current = testDecks.get(index);
            testDecks.set(index, new DeckSummary(current.id(), current.name(), current.newCount(), current.dueCount(),
                    current.totalCount(), current.examDeadline(), archived));
        }
        LOG.info("Set deck {} archived={}", deckId, archived);
        notifier.notifyObservers(WorkspaceEventType.DECKS_CHANGED, deckId);
    }

    /**
     * Permanently deletes a deck along with all its flashcards and study history,
     * then notifies workspace observers.
     *
     * @param deckId identifier of the deck to delete
     * @throws ValidationException if the deck identifier does not exist
     * @throws StorageException    if persisting the updated workspace fails
     */
    public void deleteDeck(String deckId) throws ValidationException, StorageException {
        requireNonBlankId(deckId);
        synchronized (this) {
            int index = findDeckIndex(deckId);
            testDecks.remove(index);
        }
        LOG.info("Deleted deck {}", deckId);
        notifier.notifyObservers(WorkspaceEventType.DECKS_CHANGED, deckId);
    }

    /**
     * Imports a deck from a local exchange file into the workspace and notifies
     * observers.
     *
     * @param sourceFile path to the local deck file to import (must not be
     *                   {@code null})
     * @throws ImportExportException if the file cannot be read or has an invalid
     *                               format
     * @throws ValidationException   if imported deck data violates domain rules
     *                               (e.g., duplicate deck name)
     * @throws StorageException      if persisting the imported deck fails
     */
    public void importDeck(Path sourceFile) throws ImportExportException, ValidationException, StorageException {
        Objects.requireNonNull(sourceFile, "Source file must not be null");
        if (!Files.isReadable(sourceFile)) {
            throw new ImportExportException(ErrorCode.IMPORT_FAILED, "Unreadable import file: " + sourceFile);
        }
        String fileName = sourceFile.getFileName().toString();
        if (!fileName.toLowerCase().endsWith(".json")) {
            throw new ImportExportException(ErrorCode.IMPORT_INVALID_FILE, "Unsupported deck format: " + fileName);
        }
        String importedName = fileName.substring(0, fileName.length() - 5).trim();
        String validName = validateDeckName(importedName);
        String createdId;
        synchronized (this) {
            ensureUniqueDeckName(validName, null);
            createdId = UUID.randomUUID().toString();
            testDecks.add(new DeckSummary(createdId, validName, 5, 0, 5, null, false));
        }
        LOG.info("Imported test deck '{}' from {}", validName, sourceFile.getFileName());
        notifier.notifyObservers(WorkspaceEventType.DECKS_CHANGED, createdId);
    }

    /**
     * Exports the specified deck and its flashcards to a local exchange file.
     *
     * @param deckId     identifier of the deck to export
     * @param targetFile destination file path (must not be {@code null})
     * @throws ImportExportException if writing the export file fails
     * @throws ValidationException   if the deck identifier does not exist
     * @throws StorageException      if reading local media or deck storage fails
     */
    public void exportDeck(String deckId, Path targetFile)
            throws ImportExportException, ValidationException, StorageException {
        requireNonBlankId(deckId);
        Objects.requireNonNull(targetFile, "Target file must not be null");
        DeckSummary deck;
        synchronized (this) {
            deck = testDecks.get(findDeckIndex(deckId));
        }
        try {
            Files.writeString(targetFile, "{\"deckName\":\"" + deck.name() + "\",\"total\":" + deck.totalCount() + "}");
        } catch (IOException e) {
            throw new ImportExportException(ErrorCode.EXPORT_FAILED, "Failed to write export file: " + targetFile, e);
        }
        LOG.info("Exported test deck '{}' to {}", deck.name(), targetFile.getFileName());
    }

    private void seedTestDecks() {
        LocalDate today = LocalDate.now();
        testDecks.add(new DeckSummary("deck-algoritmi", "Algoritmi e Strutture Dati", 0, 5, 92, null, false));
        testDecks.add(
                new DeckSummary("deck-ingegneria", "Ingegneria del Software", 12, 18, 145, today.plusDays(5), false));
        testDecks.add(new DeckSummary("deck-sistemi", "Sistemi Operativi", 0, 0, 78, today.plusDays(100), false));
        testDecks.add(new DeckSummary("deck-analisi", "Analisi Matematica I", 0, 0, 64, today.plusDays(12), true));
    }

    private static void requireNonBlankId(String deckId) {
        Objects.requireNonNull(deckId, "Deck id must not be null");
        if (deckId.isBlank()) {
            throw new IllegalArgumentException("Deck id must not be blank");
        }
    }

    private static String validateDeckName(String name) throws ValidationException {
        if (name == null || name.isBlank()) {
            throw new ValidationException(ErrorCode.DECK_NAME_EMPTY, "Deck name must not be empty");
        }
        return name.trim();
    }

    private int findDeckIndex(String deckId) throws ValidationException {
        for (int i = 0; i < testDecks.size(); i++) {
            if (testDecks.get(i).id().equals(deckId)) {
                return i;
            }
        }
        throw new ValidationException(ErrorCode.DECK_NOT_FOUND, "Deck not found: " + deckId);
    }

    private void ensureUniqueDeckName(String candidateName, String excludedDeckId) throws ValidationException {
        for (DeckSummary deck : testDecks) {
            if (deck.id().equals(excludedDeckId)) {
                continue;
            }
            if (deck.name().equalsIgnoreCase(candidateName)) {
                throw new ValidationException(ErrorCode.DECK_NAME_DUPLICATE, "Duplicate deck name: " + candidateName);
            }
        }
    }
}
