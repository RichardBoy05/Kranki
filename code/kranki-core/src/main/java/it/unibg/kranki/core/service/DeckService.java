package it.unibg.kranki.core.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.dto.CardSummary;
import it.unibg.kranki.core.dto.DeckSummary;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.ImportExportException;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.observer.WorkspaceEventType;
import it.unibg.kranki.core.observer.WorkspaceNotifier;
import it.unibg.kranki.core.types.CardType;

/**
 * Application service facade managing decks, flashcards, and local deck
 * import/export operations.
 */
public class DeckService {

    private static final Logger LOG = LogManager.getLogger(DeckService.class);

    private final WorkspaceNotifier notifier;
    private final List<DeckSummary> testDecks = new ArrayList<>();
    private final Map<String, List<CardSummary>> testCardsByDeck = new HashMap<>();

    /**
     * Creates a deck service publishing deck mutations through the shared notifier.
     *
     * @param notifier shared workspace event broadcaster
     */
    public DeckService(WorkspaceNotifier notifier) {
        this.notifier = Objects.requireNonNull(notifier, "Workspace notifier must not be null");
        seedTestDecks();
        seedTestCards();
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
     * Creates a new active deck with the given name and no exam deadline, then
     * notifies workspace observers.
     *
     * @param name desired deck name (must be non-blank and unique,
     *             case-insensitive)
     * @throws ValidationException if the name is blank or already exists
     * @throws StorageException    if persisting the updated workspace fails
     */
    public void createDeck(String name) throws ValidationException, StorageException {
        createDeck(name, null);
    }

    /**
     * Creates a new active deck with the given name and optional Exam Mode
     * deadline, then notifies workspace observers.
     *
     * @param name         desired deck name (must be non-blank and unique,
     *                     case-insensitive)
     * @param examDeadline optional Exam Mode deadline date (if non-null, must be
     *                     strictly after today)
     * @throws ValidationException if the name is invalid/duplicated or
     *                             {@code examDeadline} is not strictly in the
     *                             future
     *                             ({@link ErrorCode#DECK_INVALID_EXAM_DEADLINE})
     * @throws StorageException    if persisting the updated workspace fails
     */
    public void createDeck(String name, LocalDate examDeadline) throws ValidationException, StorageException {
        String trimmedName = validateDeckName(name);
        if (examDeadline != null && !examDeadline.isAfter(LocalDate.now())) {
            throw new ValidationException(ErrorCode.DECK_INVALID_EXAM_DEADLINE,
                    "Exam deadline must be strictly after today");
        }
        String createdId;
        synchronized (this) {
            ensureUniqueDeckName(trimmedName, null);
            createdId = UUID.randomUUID().toString();
            testDecks.add(new DeckSummary(createdId, trimmedName, 0, 0, 0, examDeadline, false));
        }
        LOG.info("Created deck '{}' ({}, examDeadline={})", trimmedName, createdId, examDeadline);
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
            testCardsByDeck.remove(deckId);
        }
        LOG.info("Deleted deck {}", deckId);
        notifier.notifyObservers(WorkspaceEventType.DECKS_CHANGED, deckId);
    }

    /**
     * Returns an immutable projection of the requested flashcard within the
     * specified deck.
     *
     * @param deckId identifier of the owning deck
     * @param cardId identifier of the flashcard to retrieve
     * @return immutable {@link CardSummary} projection
     * @throws ValidationException if the deck or flashcard identifier does not
     *                             exist
     * @throws StorageException    if reading local storage fails
     */
    public synchronized CardSummary getCard(String deckId, String cardId) throws ValidationException, StorageException {
        requireNonBlankValue(deckId, "Deck id");
        requireNonBlankValue(cardId, "Card id");
        findDeckIndex(deckId);
        List<CardSummary> deckCards = testCardsByDeck.getOrDefault(deckId, List.of());
        return deckCards.get(findCardIndex(deckCards, cardId));
    }

    /**
     * Creates a new flashcard inside the specified deck and notifies workspace
     * observers.
     *
     * @param deckId identifier of the owning deck
     * @param type   card model ({@link CardType#BASIC} or
     *               {@link CardType#REVERSED})
     * @param front  front Markdown/LaTeX content (must not be blank)
     * @param back   back Markdown/LaTeX content (must not be blank when
     *               {@code type} is {@link CardType#REVERSED})
     * @param tags   optional list of tag tokens
     * @throws ValidationException if the deck does not exist or card content
     *                             violates domain validation rules
     * @throws StorageException    if persisting the updated workspace fails
     */
    public void createCard(String deckId, CardType type, String front, String back, List<String> tags)
            throws ValidationException, StorageException {
        requireNonBlankValue(deckId, "Deck id");
        Objects.requireNonNull(type, "Card type must not be null");
        String validFront = validateCardFront(front);
        String validBack = validateCardBack(type, back);
        List<String> normalizedTags = normalizeTags(tags);

        String createdCardId;
        synchronized (this) {
            int deckIndex = findDeckIndex(deckId);
            createdCardId = UUID.randomUUID().toString();
            CardSummary card = new CardSummary(createdCardId, deckId, type, validFront, validBack, normalizedTags);
            testCardsByDeck.computeIfAbsent(deckId, _ -> new ArrayList<>()).add(card);

            DeckSummary current = testDecks.get(deckIndex);
            testDecks.set(deckIndex, new DeckSummary(current.id(), current.name(), current.newCount() + 1,
                    current.dueCount(), current.totalCount() + 1, current.examDeadline(), current.archived()));
        }
        LOG.info("Created {} card {} in deck {}", type, createdCardId, deckId);
        notifier.notifyObservers(WorkspaceEventType.CARDS_CHANGED, deckId);
    }

    /**
     * Updates the content and tags of an existing flashcard while preserving its
     * {@link CardType}, then notifies workspace observers.
     *
     * @param deckId identifier of the owning deck
     * @param cardId identifier of the flashcard to update
     * @param front  updated front Markdown/LaTeX content (must not be blank)
     * @param back   updated back Markdown/LaTeX content (must not be blank when the
     *               card type is {@link CardType#REVERSED})
     * @param tags   updated list of tag tokens
     * @throws ValidationException if the deck or card does not exist, or content
     *                             violates validation rules
     * @throws StorageException    if persisting the updated workspace fails
     */
    public void updateCard(String deckId, String cardId, String front, String back, List<String> tags)
            throws ValidationException, StorageException {
        requireNonBlankValue(deckId, "Deck id");
        requireNonBlankValue(cardId, "Card id");
        String validFront = validateCardFront(front);
        List<String> normalizedTags = normalizeTags(tags);

        synchronized (this) {
            findDeckIndex(deckId);
            List<CardSummary> deckCards = testCardsByDeck.get(deckId);
            if (deckCards == null) {
                throw new ValidationException(ErrorCode.CARD_NOT_FOUND, "Card not found: " + cardId);
            }
            int cardIndex = findCardIndex(deckCards, cardId);
            CardSummary current = deckCards.get(cardIndex);
            String validBack = validateCardBack(current.type(), back);
            deckCards.set(cardIndex,
                    new CardSummary(current.id(), deckId, current.type(), validFront, validBack, normalizedTags));
        }
        LOG.info("Updated card {} in deck {}", cardId, deckId);
        notifier.notifyObservers(WorkspaceEventType.CARDS_CHANGED, deckId);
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

    /**
     * Returns an immutable projection of the requested deck.
     *
     * @param deckId identifier of the deck to retrieve
     * @return immutable {@link DeckSummary} projection
     * @throws ValidationException if the deck identifier does not exist
     */
    public synchronized DeckSummary getDeck(String deckId) throws ValidationException {
        requireNonBlankId(deckId);
        return testDecks.get(findDeckIndex(deckId));
    }

    /**
     * Sets, updates, or clears the Exam Mode deadline of an existing deck and
     * notifies workspace observers.
     *
     * @param deckId       identifier of the target deck
     * @param examDeadline new Exam Mode deadline strictly after today, or
     *                     {@code null} to disable Exam Mode
     * @throws ValidationException if the deck is not found or {@code examDeadline}
     *                             is not strictly after today
     *                             ({@link ErrorCode#DECK_INVALID_EXAM_DEADLINE})
     * @throws StorageException    if persisting the updated workspace fails
     */
    public void setExamDeadline(String deckId, LocalDate examDeadline) throws ValidationException, StorageException {
        requireNonBlankId(deckId);
        if (examDeadline != null && !examDeadline.isAfter(LocalDate.now())) {
            throw new ValidationException(ErrorCode.DECK_INVALID_EXAM_DEADLINE,
                    "Exam deadline must be strictly after today");
        }
        synchronized (this) {
            int index = findDeckIndex(deckId);
            DeckSummary current = testDecks.get(index);
            testDecks.set(index, new DeckSummary(current.id(), current.name(), current.newCount(), current.dueCount(),
                    current.totalCount(), examDeadline, current.archived()));
        }
        LOG.info("Set exam deadline {} on deck {}", examDeadline, deckId);
        notifier.notifyObservers(WorkspaceEventType.DECKS_CHANGED, deckId);
    }

    private void seedTestCards() {
        testCardsByDeck.put("deck-algoritmi", new ArrayList<>(List.of(
                new CardSummary("card-algo-1", "deck-algoritmi", CardType.BASIC,
                        "Qual e' la complessita' nel caso medio di **QuickSort**?", "$O(n \\log n)$",
                        List.of("complessita", "sorting")),
                new CardSummary("card-algo-2", "deck-algoritmi", CardType.REVERSED, "Invariante di un **Min-Heap**",
                        "Ogni nodo ha chiave $\\le$ di quelle dei suoi figli", List.of("heap", "alberi")))));
        testCardsByDeck.put("deck-ingegneria",
                new ArrayList<>(List.of(new CardSummary("card-ing-1", "deck-ingegneria", CardType.BASIC,
                        "Che cos'e' la **Legge di Demetra**?",
                        "Un modulo dovrebbe comunicare solo con i suoi collaboratori diretti.",
                        List.of("design", "coupling")))));
    }

    private static void requireNonBlankValue(String value, String fieldName) {
        Objects.requireNonNull(value, fieldName + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
    }

    private static String validateCardFront(String front) throws ValidationException {
        if (front == null || front.isBlank()) {
            throw new ValidationException(ErrorCode.CARD_FRONT_EMPTY, "Flashcard front must not be empty");
        }
        return front.trim();
    }

    private static String validateCardBack(CardType type, String back) throws ValidationException {
        if (back == null || back.isBlank()) {
            if (type == CardType.REVERSED) {
                throw new ValidationException(ErrorCode.REVERSED_CARD_BACK_EMPTY,
                        "Flashcard back must not be empty for reversed cards");
            }
            return "";
        }
        return back.trim();
    }

    private static List<String> normalizeTags(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return List.of();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String tag : tags) {
            if (tag != null && !tag.isBlank()) {
                unique.add(tag.trim());
            }
        }
        return List.copyOf(unique);
    }

    private static int findCardIndex(List<CardSummary> cards, String cardId) throws ValidationException {
        for (int i = 0; i < cards.size(); i++) {
            if (cards.get(i).id().equals(cardId)) {
                return i;
            }
        }
        throw new ValidationException(ErrorCode.CARD_NOT_FOUND, "Card not found: " + cardId);
    }
}
