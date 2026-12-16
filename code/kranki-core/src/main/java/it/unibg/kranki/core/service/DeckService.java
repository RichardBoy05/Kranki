package it.unibg.kranki.core.service;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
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
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.Flashcard;
import it.unibg.kranki.core.model.ReviewProgress;
import it.unibg.kranki.core.model.Workspace;
import it.unibg.kranki.core.observer.WorkspaceEventType;
import it.unibg.kranki.core.observer.WorkspaceNotifier;
import it.unibg.kranki.core.port.DeckExchangePort;
import it.unibg.kranki.core.port.LocalRepository;
import it.unibg.kranki.core.types.CardFlag;
import it.unibg.kranki.core.types.CardStatus;
import it.unibg.kranki.core.types.CardType;

/**
 * Application service facade coordinating deck management, flashcard CRUD, and
 * local deck import/export operations over {@link AppSession} and
 * {@link LocalRepository}.
 */
public class DeckService {

    private static final Logger LOG = LogManager.getLogger(DeckService.class);
    private static final String DECK_ID_FIELD = "Deck id";
    private static final String CARD_ID_FIELD = "Card id";

    private final AppSession appSession;
    private final WorkspaceNotifier notifier;
    private final LocalRepository localRepository;
    private final DeckExchangePort deckExchangePort;
    private final Clock clock;

    /**
     * Creates a deck service coordinating workspace mutations, local persistence,
     * file exchange, and pull-based observer notifications.
     *
     * @param appSession       shared session holding the active workspace
     * @param notifier         shared workspace event broadcaster
     * @param localRepository  port for atomic local deck persistence
     * @param deckExchangePort port for local deck import/export exchange files
     * @param clock            time source for timestamps and logical rollover dates
     */
    public DeckService(AppSession appSession, WorkspaceNotifier notifier, LocalRepository localRepository,
            DeckExchangePort deckExchangePort, Clock clock) {
        this.appSession = Objects.requireNonNull(appSession, "App session must not be null");
        this.notifier = Objects.requireNonNull(notifier, "Workspace notifier must not be null");
        this.localRepository = Objects.requireNonNull(localRepository, "Local repository must not be null");
        this.deckExchangePort = Objects.requireNonNull(deckExchangePort, "Deck exchange port must not be null");
        this.clock = Objects.requireNonNull(clock, "Clock must not be null");
    }

    /**
     * Returns an immutable snapshot of decks currently in the active workspace.
     *
     * @param includeArchived {@code true} to include archived decks, {@code false}
     *                        for active decks only
     * @return immutable list of {@link DeckSummary} projections
     */
    public List<DeckSummary> getDecks(boolean includeArchived) {
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            LocalDate logicalToday = currentLogicalToday(workspace);
            return workspace.getDecks().stream().filter(deck -> includeArchived || !deck.isArchived())
                    .map(deck -> toDeckSummary(deck, logicalToday)).toList();
        }
    }

    /**
     * Returns an immutable projection of the requested deck.
     *
     * @param deckId identifier of the deck to retrieve
     * @return immutable {@link DeckSummary} projection
     * @throws ValidationException if the deck identifier does not exist
     */
    public DeckSummary getDeck(String deckId) throws ValidationException {
        requireNonBlankId(deckId, DECK_ID_FIELD);
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            Deck deck = workspace.getDeckOrThrow(deckId);
            return toDeckSummary(deck, currentLogicalToday(workspace));
        }
    }

    /**
     * Creates a new active deck with the given name and no exam deadline, persists
     * it locally, and notifies workspace observers.
     *
     * @param name desired deck name (must be non-blank and unique,
     *             case-insensitive)
     * @throws ValidationException if the name is blank or already exists
     * @throws StorageException    if persisting the deck fails
     */
    public void createDeck(String name) throws ValidationException, StorageException {
        createDeck(name, null);
    }

    /**
     * Creates a new active deck with the given name and optional Exam Mode
     * deadline, persists it locally, and notifies workspace observers.
     *
     * @param name         desired deck name (must be non-blank and unique,
     *                     case-insensitive)
     * @param examDeadline optional Exam Mode deadline date (if non-null, must be
     *                     strictly after the current logical date)
     * @throws ValidationException if the name is invalid/duplicated or
     *                             {@code examDeadline} is not strictly after the
     *                             current logical date
     *                             ({@link ErrorCode#DECK_INVALID_EXAM_DEADLINE})
     * @throws StorageException    if persisting the deck fails
     */
    public void createDeck(String name, LocalDate examDeadline) throws ValidationException, StorageException {
        String createdId;
        String createdName;
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            LocalDate logicalToday = currentLogicalToday(workspace);
            if (examDeadline != null && !examDeadline.isAfter(logicalToday)) {
                throw new ValidationException(ErrorCode.DECK_INVALID_EXAM_DEADLINE,
                        "Exam deadline must be strictly after the current logical date");
            }
            Instant now = clock.instant();
            Deck created = workspace.createDeck(name, now);
            if (examDeadline != null) {
                created.setExamDeadline(examDeadline, logicalToday, now);
            }
            try {
                localRepository.saveDeck(created);
            } catch (StorageException e) {
                rollbackCreatedDeck(workspace, created.getId(), now);
                throw e;
            }
            createdId = created.getId();
            createdName = created.getName();
        }
        LOG.info("Created deck '{}' ({}, examDeadline={})", createdName, createdId, examDeadline);
        notifier.notifyObservers(WorkspaceEventType.DECKS_CHANGED, createdId);
    }

    /**
     * Renames an existing deck, persists the updated deck, and notifies workspace
     * observers.
     *
     * @param deckId  identifier of the deck to rename
     * @param newName new display name (must be non-blank and unique,
     *                case-insensitive)
     * @throws ValidationException if the deck is not found, or the new name is
     *                             blank or duplicated
     * @throws StorageException    if persisting the updated deck fails
     */
    public void renameDeck(String deckId, String newName) throws ValidationException, StorageException {
        requireNonBlankId(deckId, DECK_ID_FIELD);
        String canonicalDeckId;
        String updatedName;
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            workspace.renameDeck(deckId, newName, clock.instant());
            Deck updatedDeck = workspace.getDeckOrThrow(deckId);
            localRepository.saveDeck(updatedDeck);
            canonicalDeckId = updatedDeck.getId();
            updatedName = updatedDeck.getName();
        }
        LOG.info("Renamed deck {} to '{}'", canonicalDeckId, updatedName);
        notifier.notifyObservers(WorkspaceEventType.DECKS_CHANGED, canonicalDeckId);
    }

    /**
     * Archives or restores an existing deck, persists the change, and notifies
     * workspace observers.
     *
     * @param deckId   identifier of the target deck
     * @param archived {@code true} to archive the deck, {@code false} to restore it
     * @throws ValidationException if the deck identifier does not exist
     * @throws StorageException    if persisting the updated deck fails
     */
    public void setDeckArchived(String deckId, boolean archived) throws ValidationException, StorageException {
        requireNonBlankId(deckId, DECK_ID_FIELD);
        String canonicalDeckId;
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            Deck deck = workspace.getDeckOrThrow(deckId);
            Instant now = clock.instant();
            if (archived) {
                deck.archive(now);
            } else {
                deck.unarchive(now);
            }
            localRepository.saveDeck(deck);
            canonicalDeckId = deck.getId();
        }
        LOG.info("Set deck {} archived={}", canonicalDeckId, archived);
        notifier.notifyObservers(WorkspaceEventType.DECKS_CHANGED, canonicalDeckId);
    }

    /**
     * Permanently deletes a deck along with all its flashcards, records a local
     * deletion tombstone, and notifies workspace observers.
     *
     * @param deckId identifier of the deck to delete
     * @throws ValidationException if the deck identifier does not exist
     * @throws StorageException    if deleting the deck from local storage fails
     */
    public void deleteDeck(String deckId) throws ValidationException, StorageException {
        requireNonBlankId(deckId, DECK_ID_FIELD);
        String canonicalDeckId;
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            Deck existing = workspace.getDeckOrThrow(deckId);
            Instant now = clock.instant();
            canonicalDeckId = existing.getId();
            localRepository.deleteDeck(canonicalDeckId, now);
            workspace.deleteDeck(canonicalDeckId, now);
        }
        LOG.info("Deleted deck {}", canonicalDeckId);
        notifier.notifyObservers(WorkspaceEventType.DECKS_CHANGED, canonicalDeckId);
    }

    /**
     * Sets, updates, or clears the Exam Mode deadline of an existing deck, persists
     * the change, and notifies workspace observers.
     *
     * @param deckId       identifier of the target deck
     * @param examDeadline new Exam Mode deadline strictly after the current logical
     *                     date, or {@code null} to disable Exam Mode
     * @throws ValidationException if the deck is not found or {@code examDeadline}
     *                             is not strictly after the current logical date
     *                             ({@link ErrorCode#DECK_INVALID_EXAM_DEADLINE})
     * @throws StorageException    if persisting the updated deck fails
     */
    public void setExamDeadline(String deckId, LocalDate examDeadline) throws ValidationException, StorageException {
        requireNonBlankId(deckId, DECK_ID_FIELD);
        String canonicalDeckId;
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            Deck deck = workspace.getDeckOrThrow(deckId);
            Instant now = clock.instant();
            if (examDeadline == null) {
                deck.clearExamDeadline(now);
            } else {
                deck.setExamDeadline(examDeadline, currentLogicalToday(workspace), now);
            }
            localRepository.saveDeck(deck);
            canonicalDeckId = deck.getId();
        }
        LOG.info("Set exam deadline {} on deck {}", examDeadline, canonicalDeckId);
        notifier.notifyObservers(WorkspaceEventType.DECKS_CHANGED, canonicalDeckId);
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
     * @throws StorageException    declared for caller contract compatibility
     */
    public CardSummary getCard(String deckId, String cardId) throws ValidationException, StorageException {
        requireNonBlankId(deckId, DECK_ID_FIELD);
        requireNonBlankId(cardId, CARD_ID_FIELD);
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            Deck deck = workspace.getDeckOrThrow(deckId);
            Flashcard card = deck.getCardOrThrow(cardId);
            return toCardSummary(deck.getId(), card);
        }
    }

    /**
     * Creates one or two flashcards (for {@link CardType#REVERSED}) inside the
     * specified deck, applies tags and auto-bury preferences, persists the deck,
     * and notifies workspace observers.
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
     * @throws StorageException    if persisting the updated deck fails
     */
    public void createCard(String deckId, CardType type, String front, String back, List<String> tags)
            throws ValidationException, StorageException {
        requireNonBlankId(deckId, DECK_ID_FIELD);
        Objects.requireNonNull(type, "Card type must not be null");
        Set<String> normalizedTags = normalizeTagSet(tags);

        String canonicalDeckId;
        String primaryCardId;
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            Deck deck = workspace.getDeckOrThrow(deckId);
            Instant now = clock.instant();
            LocalDate logicalToday = currentLogicalToday(workspace);

            List<Flashcard> createdCards = deck.addCard(front, back, type, now);
            primaryCardId = createdCards.getFirst().getId();
            if (!normalizedTags.isEmpty()) {
                deck.setCardTags(primaryCardId, normalizedTags, now);
            }
            if (workspace.getPreferences().isAutoBuryNewCards()) {
                for (Flashcard card : createdCards) {
                    deck.buryCard(card.getId(), logicalToday, now);
                }
            }
            localRepository.saveDeck(deck);
            canonicalDeckId = deck.getId();
        }
        LOG.info("Created {} card {} in deck {}", type, primaryCardId, canonicalDeckId);
        notifier.notifyObservers(WorkspaceEventType.CARDS_CHANGED, canonicalDeckId);
    }

    /**
     * Updates the content and tags of an existing flashcard (and its linked
     * reversed twin if present), persists the deck, and notifies workspace
     * observers.
     *
     * @param deckId identifier of the owning deck
     * @param cardId identifier of the flashcard to update
     * @param front  updated front Markdown/LaTeX content (must not be blank)
     * @param back   updated back Markdown/LaTeX content (must not be blank when the
     *               card type is {@link CardType#REVERSED})
     * @param tags   updated list of tag tokens
     * @throws ValidationException if the deck or card does not exist, or content
     *                             violates validation rules
     * @throws StorageException    if persisting the updated deck fails
     */
    public void updateCard(String deckId, String cardId, String front, String back, List<String> tags)
            throws ValidationException, StorageException {
        requireNonBlankId(deckId, DECK_ID_FIELD);
        requireNonBlankId(cardId, CARD_ID_FIELD);
        Set<String> normalizedTags = normalizeTagSet(tags);

        String canonicalDeckId;
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            Deck deck = workspace.getDeckOrThrow(deckId);
            Instant now = clock.instant();

            deck.updateCardContent(cardId, front, back, now);
            deck.setCardTags(cardId, normalizedTags, now);
            localRepository.saveDeck(deck);
            canonicalDeckId = deck.getId();
        }
        LOG.info("Updated card {} in deck {}", cardId.strip(), canonicalDeckId);
        notifier.notifyObservers(WorkspaceEventType.CARDS_CHANGED, canonicalDeckId);
    }

    /**
     * Imports a deck from a local exchange file into the active workspace with
     * regenerated identifiers, persists it locally, and notifies observers.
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
        Deck rawImported = deckExchangePort.importDeck(sourceFile);

        String importedId;
        String importedName;
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            if (workspace.hasDeckWithName(rawImported.getName())) {
                throw new ValidationException(ErrorCode.DECK_NAME_DUPLICATE,
                        "A deck with this name already exists: " + rawImported.getName());
            }
            Instant now = clock.instant();
            Deck importedDeck = buildImportedCopy(rawImported, now);
            workspace.addImportedDeck(importedDeck);
            try {
                localRepository.saveDeck(importedDeck);
            } catch (StorageException e) {
                rollbackCreatedDeck(workspace, importedDeck.getId(), now);
                throw e;
            }
            importedId = importedDeck.getId();
            importedName = importedDeck.getName();
        }
        LOG.info("Imported deck '{}' ({}) from {}", importedName, importedId, sourceFile.getFileName());
        notifier.notifyObservers(WorkspaceEventType.DECKS_CHANGED, importedId);
    }

    /**
     * Exports a clean, shareable copy of the specified deck (with learning
     * progress, scheduling deadlines, flags, and sync metadata cleared) to a local
     * exchange file.
     *
     * @param deckId     identifier of the deck to export
     * @param targetFile destination file path (must not be {@code null})
     * @throws ImportExportException if writing the export file fails
     * @throws ValidationException   if the deck identifier does not exist
     * @throws StorageException      declared for caller contract compatibility
     */
    public void exportDeck(String deckId, Path targetFile)
            throws ImportExportException, ValidationException, StorageException {
        requireNonBlankId(deckId, DECK_ID_FIELD);
        Objects.requireNonNull(targetFile, "Target file must not be null");

        Deck shareableCopy;
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            Deck sourceDeck = workspace.getDeckOrThrow(deckId);
            shareableCopy = buildShareableCopy(sourceDeck, clock.instant());
        }
        deckExchangePort.exportDeck(shareableCopy, targetFile);
        LOG.info("Exported clean copy of deck '{}' to {}", shareableCopy.getName(), targetFile.getFileName());
    }

    private LocalDate currentLogicalToday(Workspace workspace) {
        return workspace.computeLogicalDate(ZonedDateTime.now(clock));
    }

    /**
     * Removes a newly added deck from the in-memory workspace without leaving a
     * deletion tombstone when local persistence fails immediately after creation.
     *
     * @param workspace active workspace to roll back
     * @param deckId    identifier of the unpersisted deck
     * @param now       timestamp used for the transient cleanup step
     */
    private static void rollbackCreatedDeck(Workspace workspace, String deckId, Instant now) {
        try {
            workspace.deleteDeck(deckId, now);
            workspace.acknowledgeDeletedDecks(List.of(deckId));
        } catch (ValidationException ex) {
            LOG.warn("Unable to roll back unpersisted deck {} from workspace", deckId, ex);
        }
    }

    /**
     * Builds a clean copy of {@code source} suitable for sharing via local export,
     * regenerating UUIDs and resetting scheduling, archive, and sync metadata.
     *
     * @param source source deck to sanitize
     * @param now    export timestamp assigned to the copy
     * @return sanitized {@link Deck} copy
     * @throws ValidationException if card invariants fail during reconstruction
     */
    private static Deck buildShareableCopy(Deck source, Instant now) throws ValidationException {
        List<Flashcard> cleanedCards = remapCards(source.getCards(), true);
        return Deck.restore(UUID.randomUUID().toString(), source.getName(), cleanedCards, now, null, null, false, null,
                0, null);
    }

    /**
     * Clones an imported {@link Deck} with fresh workspace-unique UUIDs for the
     * deck and all flashcards while preserving twin links and card contents.
     *
     * @param source raw deck decoded from the exchange file
     * @param now    import timestamp assigned to the new deck
     * @return re-identified {@link Deck} ready for registration
     * @throws ValidationException if deck or card invariants fail
     */
    private static Deck buildImportedCopy(Deck source, Instant now) throws ValidationException {
        List<Flashcard> remappedCards = remapCards(source.getCards(), false);
        return Deck.restore(UUID.randomUUID().toString(), source.getName(), remappedCards, now, null,
                source.getExamDeadline().orElse(null), source.isArchived(), source.getDailyNewCardsLimit().orElse(null),
                0, null);
    }

    /**
     * Regenerates UUIDs for all flashcards in {@code sourceCards}, preserving
     * symmetric {@code linkedCardId} references across {@link CardType#REVERSED}
     * twins and optionally resetting study state.
     *
     * @param sourceCards   flashcards to clone
     * @param resetProgress {@code true} to clear progress, status, and flags
     * @return list of cloned {@link Flashcard} instances
     * @throws ValidationException if card invariants fail during reconstruction
     */
    private static List<Flashcard> remapCards(Collection<Flashcard> sourceCards, boolean resetProgress)
            throws ValidationException {
        Map<String, String> oldToNewIds = new HashMap<>(sourceCards.size());
        for (Flashcard card : sourceCards) {
            oldToNewIds.put(card.getId(), UUID.randomUUID().toString());
        }
        List<Flashcard> remapped = new ArrayList<>(sourceCards.size());
        for (Flashcard card : sourceCards) {
            remapped.add(remapSingleCard(card, oldToNewIds, resetProgress));
        }
        return remapped;
    }

    /**
     * Reconstructs a single flashcard using its newly assigned identifier and
     * remapped twin link.
     *
     * @param source        original flashcard
     * @param oldToNewIds   mapping from original to regenerated card UUIDs
     * @param resetProgress {@code true} to reset scheduling state and flags
     * @return cloned {@link Flashcard}
     * @throws ValidationException if card content violates invariants
     */
    private static Flashcard remapSingleCard(Flashcard source, Map<String, String> oldToNewIds, boolean resetProgress)
            throws ValidationException {
        String newId = oldToNewIds.get(source.getId());
        String remappedLinkedId = source.getLinkedCardId().filter(_ -> source.getType() == CardType.REVERSED)
                .map(oldToNewIds::get).orElse(null);

        if (resetProgress) {
            return Flashcard.restore(newId, source.getFront(), source.getBack(), ReviewProgress.initial(),
                    source.getType(), CardStatus.ACTIVE, null, CardFlag.NONE, source.getTags(), remappedLinkedId);
        }
        return Flashcard.restore(newId, source.getFront(), source.getBack(), source.getProgress(), source.getType(),
                source.getStatus(), source.getBuriedLogicalDate().orElse(null), source.getFlag(), source.getTags(),
                remappedLinkedId);
    }

    private static DeckSummary toDeckSummary(Deck deck, LocalDate logicalToday) {
        return new DeckSummary(deck.getId(), deck.getName(), deck.countNewCards(logicalToday),
                deck.countDueCards(logicalToday), deck.getTotalCardCount(), deck.getExamDeadline().orElse(null),
                deck.isArchived());
    }

    private static CardSummary toCardSummary(String deckId, Flashcard card) {
        return new CardSummary(card.getId(), deckId, card.getType(), card.getFront(), card.getBack(),
                List.copyOf(card.getTags()));
    }

    private static Set<String> normalizeTagSet(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String tag : tags) {
            if (tag != null && !tag.isBlank()) {
                normalized.add(tag.strip());
            }
        }
        return normalized;
    }

    private static void requireNonBlankId(String value, String fieldName) {
        Objects.requireNonNull(value, fieldName + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
    }
}
