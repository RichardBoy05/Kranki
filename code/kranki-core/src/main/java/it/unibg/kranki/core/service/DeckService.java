package it.unibg.kranki.core.service;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import it.unibg.kranki.core.dto.BrowserCardView;
import it.unibg.kranki.core.dto.CardQuery;
import it.unibg.kranki.core.dto.CardRef;
import it.unibg.kranki.core.dto.CardSummary;
import it.unibg.kranki.core.dto.DeckSettingsView;
import it.unibg.kranki.core.dto.DeckSummary;
import it.unibg.kranki.core.exception.ErrorCode;
import it.unibg.kranki.core.exception.ImportExportException;
import it.unibg.kranki.core.exception.StorageException;
import it.unibg.kranki.core.exception.ValidationException;
import it.unibg.kranki.core.model.DailyStats;
import it.unibg.kranki.core.model.Deck;
import it.unibg.kranki.core.model.Flashcard;
import it.unibg.kranki.core.model.ReviewProgress;
import it.unibg.kranki.core.model.StudyStats;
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
 *
 * <p>
 * Requirements: REQ-04, REQ-06, REQ-07, REQ-08, REQ-11, REQ-14, REQ-17, REQ-19,
 * REQ-20, REQ-22.
 * </p>
 */
public class DeckService {

    private static final Logger LOG = LogManager.getLogger(DeckService.class);
    public static final int DEFAULT_DAILY_NEW_CARDS_LIMIT = Deck.DEFAULT_DAILY_NEW_CARDS_LIMIT;
    public static final int MAX_DUE_DATE_OFFSET_DAYS = Flashcard.MAX_DUE_DATE_OFFSET_DAYS;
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
     * <p>
     * Requirements: REQ-06, REQ-19.
     * </p>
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
     * Returns an immutable projection of a deck's settings and daily new-card
     * consumption evaluated on the current logical study date.
     *
     * <p>
     * Requirements: REQ-19.
     * </p>
     *
     * @param deckId identifier of the target deck
     * @return immutable {@link DeckSettingsView} projection
     * @throws ValidationException if the deck identifier does not exist
     */
    public DeckSettingsView getDeckSettings(String deckId) throws ValidationException {
        requireNonBlankId(deckId, DECK_ID_FIELD);
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            Deck deck = workspace.getDeckOrThrow(deckId);
            LocalDate logicalToday = currentLogicalToday(workspace);
            return new DeckSettingsView(toDeckSummary(deck, logicalToday), deck.getDailyNewCardsLimit().orElse(null),
                    deck.getNewCardsStudiedToday(logicalToday), logicalToday);
        }
    }

    /**
     * Creates a new active deck with the given name and optional Exam Mode
     * deadline, persists it locally, and notifies workspace observers.
     *
     * <p>
     * Requirements: REQ-06, REQ-14, REQ-19.
     * </p>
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
     * <p>
     * Requirements: REQ-06.
     * </p>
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
     * Archives or restores an existing deck, persists the change, reconciles
     * today's streak state, and notifies workspace observers outside the session
     * lock whenever the deck change has been committed.
     *
     * <p>
     * Requirements: REQ-19.
     * </p>
     *
     * @param deckId   identifier of the target deck
     * @param archived {@code true} to archive the deck, {@code false} to restore it
     * @throws ValidationException if the deck identifier does not exist
     * @throws StorageException    if persisting the updated deck fails
     */
    public void setDeckArchived(String deckId, boolean archived) throws ValidationException, StorageException {
        requireNonBlankId(deckId, DECK_ID_FIELD);
        String canonicalDeckId = null;
        boolean committed = false;
        try {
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
                committed = true;
                reconcileTodayStreak(workspace, currentLogicalToday(workspace));
            }
        } finally {
            notifyDeckChangedIfCommitted(committed, canonicalDeckId);
        }
        LOG.info("Set deck {} archived={}", canonicalDeckId, archived);
    }

    /**
     * Permanently deletes a deck along with all its flashcards, records a local
     * deletion tombstone, reconciles today's streak state, and notifies workspace
     * observers outside the session lock whenever the deletion has been committed.
     *
     * <p>
     * Requirements: REQ-06.
     * </p>
     *
     * @param deckId identifier of the deck to delete
     * @throws ValidationException if the deck identifier does not exist
     * @throws StorageException    if deleting the deck from local storage fails
     */
    public void deleteDeck(String deckId) throws ValidationException, StorageException {
        requireNonBlankId(deckId, DECK_ID_FIELD);
        String canonicalDeckId = null;
        boolean committed = false;
        try {
            synchronized (appSession) {
                Workspace workspace = appSession.requireWorkspace();
                Deck existing = workspace.getDeckOrThrow(deckId);
                Instant now = clock.instant();
                canonicalDeckId = existing.getId();
                localRepository.deleteDeck(canonicalDeckId, now);
                workspace.deleteDeck(canonicalDeckId, now);
                committed = true;
                reconcileTodayStreak(workspace, currentLogicalToday(workspace));
            }
        } finally {
            notifyDeckChangedIfCommitted(committed, canonicalDeckId);
        }
        LOG.info("Deleted deck {}", canonicalDeckId);
    }

    /**
     * Atomically updates a deck's name, daily new-card limit, optional Exam Mode
     * deadline, and archive status in a single persistence operation and emits a
     * single {@link WorkspaceEventType#DECKS_CHANGED} event if the deck change was
     * committed.
     *
     * <p>
     * An existing exam deadline left unchanged is preserved even if it is today or
     * already overdue; only a newly set or changed non-null deadline must be
     * strictly after the current logical study date.
     *
     * <p>
     * Requirements: REQ-06, REQ-14, REQ-19.
     * </p>
     *
     * @param deckId             identifier of the target deck
     * @param newName            updated deck name (must be non-blank and unique,
     *                           case-insensitive)
     * @param dailyNewCardsLimit updated daily maximum of new flashcards, or
     *                           {@code null} for unlimited
     * @param examDeadline       updated Exam Mode deadline, or {@code null} to
     *                           disable Exam Mode
     * @param archived           desired archive status
     * @throws ValidationException      if the deck is not found, {@code newName} is
     *                                  blank or duplicated, or a changed non-null
     *                                  {@code examDeadline} is not strictly after
     *                                  the current logical date
     * @throws StorageException         if persisting the updated deck fails (in
     *                                  which case the deck is rolled back in
     *                                  memory)
     * @throws IllegalArgumentException if {@code deckId} is blank or
     *                                  {@code dailyNewCardsLimit} is negative
     */
    public void updateDeckSettings(String deckId, String newName, Integer dailyNewCardsLimit, LocalDate examDeadline,
            boolean archived) throws ValidationException, StorageException {
        requireNonBlankId(deckId, DECK_ID_FIELD);
        if (dailyNewCardsLimit != null && dailyNewCardsLimit < 0) {
            throw new IllegalArgumentException(
                    "Daily new cards limit must not be negative, got: " + dailyNewCardsLimit);
        }

        String canonicalDeckId = null;
        boolean deckCommitted = false;
        try {
            synchronized (appSession) {
                Workspace workspace = appSession.requireWorkspace();
                Deck deck = workspace.getDeckOrThrow(deckId);
                canonicalDeckId = deck.getId();
                LocalDate logicalToday = currentLogicalToday(workspace);
                validateChangedExamDeadline(deck, examDeadline, logicalToday);

                Deck backup = deck.copySnapshot();
                Instant now = clock.instant();
                boolean modified = false;
                try {
                    if (newName == null || !deck.getName().equals(newName.strip())) {
                        workspace.renameDeck(canonicalDeckId, newName, now);
                        modified = true;
                    }
                    if (applyDeckOptionChanges(deck, dailyNewCardsLimit, examDeadline, archived, logicalToday, now)) {
                        modified = true;
                    }
                    if (!modified) {
                        return;
                    }
                    localRepository.saveDeck(deck);
                    deckCommitted = true;
                    reconcileTodayStreak(workspace, logicalToday);
                } finally {
                    if (!deckCommitted && modified) {
                        restoreDeckSnapshot(workspace, backup);
                    }
                }
            }
        } finally {
            notifyDeckChangedIfCommitted(deckCommitted, canonicalDeckId);
        }
        LOG.info("Updated settings for deck {}", canonicalDeckId);
    }

    /**
     * Returns an immutable projection of the requested flashcard within the
     * specified deck.
     *
     * <p>
     * Requirements: REQ-07.
     * </p>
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
     * <p>
     * Requirements: REQ-07, REQ-11, REQ-17, REQ-20.
     * </p>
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

            // REQ-17: assign initial tags to created card(s)
            if (!normalizedTags.isEmpty()) {
                deck.setCardTags(primaryCardId, normalizedTags, now);
            }

            // REQ-20: apply global auto-bury preference to newly created cards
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
     * <p>
     * Requirements: REQ-07, REQ-11, REQ-17.
     * </p>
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
     * regenerated identifiers, persists it locally, reconciles today's streak
     * state, and notifies observers outside the session lock whenever the deck
     * import has been committed.
     *
     * <p>
     * Requirements: REQ-04.
     * </p>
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

        String importedId = null;
        String importedName = null;
        boolean committed = false;
        try {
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
                committed = true;
                reconcileTodayStreak(workspace, currentLogicalToday(workspace));
            }
        } finally {
            notifyDeckChangedIfCommitted(committed, importedId);
        }
        LOG.info("Imported deck '{}' ({}) from {}", importedName, importedId, sourceFile.getFileName());
    }

    /**
     * Exports a clean, shareable copy of the specified deck (with learning
     * progress, scheduling deadlines, flags, and sync metadata cleared) to a local
     * exchange file.
     *
     * <p>
     * Requirements: REQ-04.
     * </p>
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

    /**
     * Searches and filters flashcards across either a single deck or the entire
     * workspace (including archived decks) using the criteria in {@code query}.
     *
     * <p>
     * Requirements: REQ-08, REQ-17.
     * </p>
     *
     * @param query immutable search and multi-criteria filter specification (must
     *              not be {@code null})
     * @return immutable list of {@link BrowserCardView} projections in workspace
     *         and deck order
     * @throws ValidationException if {@code query.deckId()} is non-null and does
     *                             not exist in the active workspace
     */
    public List<BrowserCardView> searchCards(CardQuery query) throws ValidationException {
        Objects.requireNonNull(query, "Card query must not be null");
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            LocalDate logicalToday = currentLogicalToday(workspace);
            List<Deck> scopedDecks = resolveScopedDecks(workspace, query.deckId());

            List<BrowserCardView> results = new ArrayList<>();
            for (Deck deck : scopedDecks) {
                List<Flashcard> matches = deck.filterCards(query.text(), query.statuses(), query.scheduleStates(),
                        query.flags(), query.tags(), query.includeUntagged(), logicalToday);
                for (Flashcard card : matches) {
                    results.add(toBrowserCardView(deck, card, logicalToday));
                }
            }
            return List.copyOf(results);
        }
    }

    /**
     * Returns the total number of flashcards within the specified deck, or across
     * the entire workspace (including archived decks) when {@code deckId} is
     * {@code null}.
     *
     * <p>
     * Requirements: REQ-08.
     * </p>
     *
     * @param deckId target deck identifier, or {@code null} for all decks (must not
     *               be blank if non-null)
     * @return total flashcard count in scope
     * @throws ValidationException      if {@code deckId} is non-null and does not
     *                                  exist
     * @throws IllegalArgumentException if {@code deckId} is non-null and blank
     */
    public int countCards(String deckId) throws ValidationException {
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            int total = 0;
            for (Deck deck : resolveScopedDecks(workspace, deckId)) {
                total += deck.getTotalCardCount();
            }
            return total;
        }
    }

    /**
     * Returns all distinct case-sensitive tags present in the specified deck (or
     * across the entire workspace when {@code deckId} is {@code null}), sorted
     * alphabetically ignoring case with natural-order tie-breaking.
     *
     * <p>
     * Requirements: REQ-08, REQ-17.
     * </p>
     *
     * @param deckId target deck identifier, or {@code null} for all decks (must not
     *               be blank if non-null)
     * @return immutable sorted list of distinct tags
     * @throws ValidationException      if {@code deckId} is non-null and does not
     *                                  exist
     * @throws IllegalArgumentException if {@code deckId} is non-null and blank
     */
    public List<String> getAvailableTags(String deckId) throws ValidationException {
        synchronized (appSession) {
            Workspace workspace = appSession.requireWorkspace();
            Set<String> distinctTags = new HashSet<>();
            for (Deck deck : resolveScopedDecks(workspace, deckId)) {
                distinctTags.addAll(deck.getAvailableTags());
            }
            return distinctTags.stream().sorted(String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder()))
                    .toList();
        }
    }

    /**
     * Returns the current logical study date derived from the active workspace's
     * rollover preference and the injected {@link Clock}, keeping UI date labels
     * aligned with domain filtering and scheduling.
     *
     * <p>
     * Requirements: REQ-20.
     * </p>
     *
     * @return current logical {@link LocalDate}
     */
    public LocalDate getCurrentLogicalDate() {
        synchronized (appSession) {
            return currentLogicalToday(appSession.requireWorkspace());
        }
    }

    /**
     * Temporarily buries one or more flashcards for the current logical day,
     * leaving suspended cards unchanged, saving each modified deck once, and
     * emitting a single {@link WorkspaceEventType#CARDS_CHANGED} event.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     *
     * @param cards references of target flashcards (empty list is a no-op)
     * @throws ValidationException if any deck or card reference does not exist (no
     *                             card is mutated in that case)
     * @throws StorageException    if saving a modified deck fails (that deck is
     *                             rolled back in memory; previously saved decks
     *                             stay committed and are notified)
     */
    public void buryCards(List<CardRef> cards) throws ValidationException, StorageException {
        applyBatchMutation(cards, "bury",
                (deck, cardId, logicalToday, now) -> deck.buryCard(cardId, logicalToday, now));
    }

    /**
     * Indefinitely suspends one or more flashcards, saving each modified deck once,
     * and emitting a single {@link WorkspaceEventType#CARDS_CHANGED} event.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     *
     * @param cards references of target flashcards (empty list is a no-op)
     * @throws ValidationException if any deck or card reference does not exist (no
     *                             card is mutated in that case)
     * @throws StorageException    if saving a modified deck fails (that deck is
     *                             rolled back in memory; previously saved decks
     *                             stay committed and are notified)
     */
    public void suspendCards(List<CardRef> cards) throws ValidationException, StorageException {
        applyBatchMutation(cards, "suspend", (deck, cardId, _, now) -> deck.suspendCard(cardId, now));
    }

    /**
     * Restores one or more suspended or buried flashcards to active status, saving
     * each modified deck once, and emitting a single
     * {@link WorkspaceEventType#CARDS_CHANGED} event.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     *
     * @param cards references of target flashcards (empty list is a no-op)
     * @throws ValidationException if any deck or card reference does not exist (no
     *                             card is mutated in that case)
     * @throws StorageException    if saving a modified deck fails (that deck is
     *                             rolled back in memory; previously saved decks
     *                             stay committed and are notified)
     */
    public void activateCards(List<CardRef> cards) throws ValidationException, StorageException {
        applyBatchMutation(cards, "activate", (deck, cardId, _, now) -> deck.activateCard(cardId, now));
    }

    /**
     * Assigns the given visual {@link CardFlag} to one or more flashcards, saving
     * each modified deck once, and emitting a single
     * {@link WorkspaceEventType#CARDS_CHANGED} event.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     *
     * @param cards references of target flashcards (empty list is a no-op)
     * @param flag  flag to assign (must not be {@code null})
     * @throws ValidationException if any deck or card reference does not exist (no
     *                             card is mutated in that case)
     * @throws StorageException    if saving a modified deck fails (that deck is
     *                             rolled back in memory; previously saved decks
     *                             stay committed and are notified)
     */
    public void setCardsFlag(List<CardRef> cards, CardFlag flag) throws ValidationException, StorageException {
        Objects.requireNonNull(flag, "Card flag must not be null");
        applyBatchMutation(cards, "setFlag", (deck, cardId, _, now) -> deck.setCardFlag(cardId, flag, now));
    }

    /**
     * Overrides the due date of one or more flashcards by a non-negative offset in
     * logical days from today (bounded by {@link #MAX_DUE_DATE_OFFSET_DAYS}),
     * saving each modified deck once, and emitting a single
     * {@link WorkspaceEventType#CARDS_CHANGED} event.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     *
     * @param cards         references of target flashcards (empty list is a no-op)
     * @param daysFromToday logical day offset ({@code 0} = today, {@code 1} =
     *                      tomorrow)
     * @throws ValidationException if {@code daysFromToday} is out of range
     *                             ({@link ErrorCode#CARD_INVALID_DUE_DATE}), or any
     *                             deck/card reference does not exist (no card is
     *                             mutated in that case)
     * @throws StorageException    if saving a modified deck fails (that deck is
     *                             rolled back in memory; previously saved decks
     *                             stay committed and are notified)
     */
    public void setCardsDueDate(List<CardRef> cards, int daysFromToday) throws ValidationException, StorageException {
        if (daysFromToday < 0 || daysFromToday > MAX_DUE_DATE_OFFSET_DAYS) {
            throw new ValidationException(ErrorCode.CARD_INVALID_DUE_DATE,
                    "Due date offset must be between 0 and " + MAX_DUE_DATE_OFFSET_DAYS + " days");
        }
        applyBatchMutation(cards, "setDueDate", (deck, cardId, logicalToday, now) -> deck.setCardDueDate(cardId,
                logicalToday.plusDays(daysFromToday), logicalToday, now));
    }

    /**
     * Resets all spaced-repetition learning progress and restores active status for
     * one or more flashcards, saving each modified deck once, and emitting a single
     * {@link WorkspaceEventType#CARDS_CHANGED} event.
     *
     * <p>
     * Requirements: REQ-17.
     * </p>
     *
     * @param cards references of target flashcards (empty list is a no-op)
     * @throws ValidationException if any deck or card reference does not exist (no
     *                             card is mutated in that case)
     * @throws StorageException    if saving a modified deck fails (that deck is
     *                             rolled back in memory; previously saved decks
     *                             stay committed and are notified)
     */
    public void resetCards(List<CardRef> cards) throws ValidationException, StorageException {
        applyBatchMutation(cards, "reset", (deck, cardId, _, now) -> deck.resetCard(cardId, now));
    }

    /**
     * Permanently deletes one or more flashcards (unlinking any surviving
     * {@code REVERSED} twins), saving each modified deck once, and emitting a
     * {@link WorkspaceEventType#CARDS_CHANGED} event.
     *
     * <p>
     * Requirements: REQ-08.
     * </p>
     *
     * @param cards references of target flashcards (empty list is a no-op)
     * @throws ValidationException if any deck or card reference does not exist (no
     *                             card is mutated in that case)
     * @throws StorageException    if saving a modified deck fails (that deck is
     *                             rolled back in memory; previously saved decks
     *                             stay committed and are notified)
     */
    public void deleteCards(List<CardRef> cards) throws ValidationException, StorageException {
        applyBatchMutation(cards, "delete", (deck, cardId, _, now) -> {
            deck.removeCard(cardId, now);
            return true;
        });
    }

    private LocalDate currentLogicalToday(Workspace workspace) {
        return workspace.computeLogicalDate(ZonedDateTime.now(clock));
    }

    /**
     * Re-evaluates and persists today's streak qualification flag after a deck or
     * card mutation changes active due cards, writing to local storage before
     * mutating in-memory state.
     *
     * <p>
     * Requirements: REQ-22.
     * </p>
     *
     * @param workspace    active workspace
     * @param logicalToday current logical study date
     * @throws StorageException if persisting the updated monthly partition fails
     */
    private void reconcileTodayStreak(Workspace workspace, LocalDate logicalToday) throws StorageException {
        StudyStats studyStats = appSession.requireStudyStats();
        boolean streakQualified = workspace.countActiveDueCards(logicalToday) == 0;
        Optional<Map<LocalDate, DailyStats>> nextPartition = studyStats
                .previewStreakQualificationPartition(logicalToday, streakQualified);
        if (nextPartition.isEmpty()) {
            return;
        }
        localRepository.saveStatsPartition(YearMonth.from(logicalToday), nextPartition.get());
        studyStats.updateStreakQualification(logicalToday, streakQualified);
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
     * Validates an exam deadline only when it differs from the deck's persisted
     * deadline, preserving unchanged today/overdue deadlines.
     *
     * @param deck         target deck instance
     * @param examDeadline requested deadline (may be {@code null})
     * @param logicalToday current logical study date
     * @throws ValidationException if a changed non-null deadline is not strictly
     *                             after {@code logicalToday}
     */
    private static void validateChangedExamDeadline(Deck deck, LocalDate examDeadline, LocalDate logicalToday)
            throws ValidationException {
        LocalDate currentDeadline = deck.getExamDeadline().orElse(null);
        if (!Objects.equals(examDeadline, currentDeadline) && examDeadline != null
                && !examDeadline.isAfter(logicalToday)) {
            throw new ValidationException(ErrorCode.DECK_INVALID_EXAM_DEADLINE,
                    "Exam deadline must be strictly after the current logical date");
        }
    }

    /**
     * Applies only the deck settings that differ from the current deck state.
     *
     * @param deck               target deck instance
     * @param dailyNewCardsLimit desired daily new-card limit (nullable for
     *                           unlimited)
     * @param examDeadline       desired Exam Mode deadline (nullable to disable)
     * @param archived           desired archive status
     * @param logicalToday       current logical study date
     * @param now                operation timestamp
     * @return {@code true} if at least one setting changed
     * @throws ValidationException if deadline validation fails unexpectedly
     */
    private static boolean applyDeckOptionChanges(Deck deck, Integer dailyNewCardsLimit, LocalDate examDeadline,
            boolean archived, LocalDate logicalToday, Instant now) throws ValidationException {
        boolean changed = false;
        Integer currentLimit = deck.getDailyNewCardsLimit().orElse(null);
        if (!Objects.equals(currentLimit, dailyNewCardsLimit)) {
            if (dailyNewCardsLimit == null) {
                deck.clearDailyNewCardsLimit(now);
            } else {
                deck.setDailyNewCardsLimit(dailyNewCardsLimit, now);
            }
            changed = true;
        }
        LocalDate currentDeadline = deck.getExamDeadline().orElse(null);
        if (!Objects.equals(currentDeadline, examDeadline)) {
            if (examDeadline == null) {
                deck.clearExamDeadline(now);
            } else {
                deck.setExamDeadline(examDeadline, logicalToday, now);
            }
            changed = true;
        }
        if (deck.isArchived() != archived) {
            if (archived) {
                deck.archive(now);
            } else {
                deck.unarchive(now);
            }
            changed = true;
        }
        return changed;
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
        return Deck.restore(UUID.randomUUID().toString(), source.getName(), cleanedCards, now, null, null, false,
                Deck.DEFAULT_DAILY_NEW_CARDS_LIMIT, 0, null);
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

    /**
     * Validates all target references upfront, mutates each affected deck
     * atomically in memory with per-deck rollback on save failure, persists each
     * modified deck once, reconciles today's streak state, and broadcasts a single
     * {@link WorkspaceEventType#CARDS_CHANGED} event outside
     * {@code synchronized (appSession)}.
     *
     * @param cards         target card references
     * @param operationName diagnostic label used in logging
     * @param mutation      card-level mutation returning {@code true} when state
     *                      changed
     * @throws ValidationException if any referenced deck or card does not exist
     * @throws StorageException    if persisting a modified deck fails
     */
    private void applyBatchMutation(List<CardRef> cards, String operationName, CardMutation mutation)
            throws ValidationException, StorageException {
        Objects.requireNonNull(cards, "Card references must not be null");
        if (cards.isEmpty()) {
            return;
        }
        Map<String, Set<String>> groupedRefs = groupCardRefs(cards);
        List<String> changedDeckIds = new ArrayList<>();
        int totalChangedCards = 0;

        try {
            synchronized (appSession) {
                Workspace workspace = appSession.requireWorkspace();
                validateGroupedTargets(workspace, groupedRefs);
                LocalDate logicalToday = currentLogicalToday(workspace);
                Instant now = clock.instant();

                for (Map.Entry<String, Set<String>> entry : groupedRefs.entrySet()) {
                    Deck deck = workspace.getDeckOrThrow(entry.getKey());
                    int deckChanges = applyDeckBatch(workspace, deck, entry.getValue(), logicalToday, now, mutation);
                    if (deckChanges > 0) {
                        changedDeckIds.add(deck.getId());
                        totalChangedCards += deckChanges;
                    }
                }
                if (totalChangedCards > 0) {
                    reconcileTodayStreak(workspace, logicalToday);
                }
            }
        } finally {
            notifyCardsChanged(changedDeckIds);
        }

        if (totalChangedCards > 0) {
            LOG.info("Completed batch {} on {} card(s) across {} deck(s)", operationName, totalChangedCards,
                    changedDeckIds.size());
        }
    }

    /**
     * Applies {@code mutation} across deduplicated cards in a single deck, saving
     * once if modified and restoring the pre-batch deck snapshot in memory if
     * persistence or an unexpected validation error aborts the commit.
     *
     * @param workspace    active workspace owning {@code deck}
     * @param deck         target deck instance
     * @param cardIds      deduplicated card identifiers belonging to {@code deck}
     * @param logicalToday current logical study date
     * @param now          operation timestamp
     * @param mutation     card-level mutation operation
     * @return count of cards whose state changed
     * @throws ValidationException if a card operation rejects the mutation
     * @throws StorageException    if persisting {@code deck} fails
     */
    private int applyDeckBatch(Workspace workspace, Deck deck, Set<String> cardIds, LocalDate logicalToday, Instant now,
            CardMutation mutation) throws ValidationException, StorageException {
        Deck backup = deck.copySnapshot();
        int modifiedCount = 0;
        boolean committed = false;
        try {
            for (String cardId : cardIds) {
                if (mutation.apply(deck, cardId, logicalToday, now)) {
                    modifiedCount++;
                }
            }
            if (modifiedCount > 0) {
                localRepository.saveDeck(deck);
            }
            committed = true;
            return modifiedCount;
        } finally {
            if (!committed && modifiedCount > 0) {
                restoreDeckSnapshot(workspace, backup);
            }
        }
    }

    /**
     * Resolves all decks in scope: every workspace deck when {@code deckId} is
     * {@code null}, or the single validated deck otherwise.
     *
     * @param workspace active workspace
     * @param deckId    optional deck identifier ({@code null} for all decks)
     * @return list of decks matching the requested scope
     * @throws ValidationException      if {@code deckId} does not exist
     * @throws IllegalArgumentException if {@code deckId} is non-null and blank
     */
    private static List<Deck> resolveScopedDecks(Workspace workspace, String deckId) throws ValidationException {
        if (deckId == null) {
            return workspace.getDecks();
        }
        if (deckId.isBlank()) {
            throw new IllegalArgumentException("Deck id must not be blank");
        }
        return List.of(workspace.getDeckOrThrow(deckId));
    }

    /**
     * Groups card references by deck identifier preserving encounter order and
     * deduplicating repeated card identifiers.
     *
     * @param cards raw list of card references
     * @return ordered map from {@code deckId} to deduplicated {@code cardId} sets
     */
    private static Map<String, Set<String>> groupCardRefs(List<CardRef> cards) {
        Map<String, Set<String>> grouped = new LinkedHashMap<>();
        for (CardRef ref : cards) {
            Objects.requireNonNull(ref, "Card reference must not be null");
            grouped.computeIfAbsent(ref.deckId(), _ -> new LinkedHashSet<>()).add(ref.cardId());
        }
        return grouped;
    }

    /**
     * Verifies upfront that every referenced deck and flashcard exists before any
     * mutation runs.
     *
     * @param workspace   active workspace
     * @param groupedRefs grouped card references
     * @throws ValidationException if any deck or card identifier does not exist
     */
    private static void validateGroupedTargets(Workspace workspace, Map<String, Set<String>> groupedRefs)
            throws ValidationException {
        for (Map.Entry<String, Set<String>> entry : groupedRefs.entrySet()) {
            Deck deck = workspace.getDeckOrThrow(entry.getKey());
            for (String cardId : entry.getValue()) {
                deck.getCardOrThrow(cardId);
            }
        }
    }

    /**
     * Restores a previously cloned deck snapshot into the active workspace after a
     * failed save. Safe only when no {@code StudySession} holds a direct reference
     * to the replaced {@link Deck} instance.
     *
     * @param workspace active workspace
     * @param backup    pre-mutation deck snapshot
     */
    private static void restoreDeckSnapshot(Workspace workspace, Deck backup) {
        try {
            workspace.applySyncedDeck(backup);
        } catch (ValidationException ex) {
            LOG.error("Failed to roll back deck {} after aborted batch update", backup.getId(), ex);
            throw new IllegalStateException("Unable to roll back deck after failed save: " + backup.getId(), ex);
        }
    }

    /**
     * Emits {@link WorkspaceEventType#DECKS_CHANGED} when a deck-level mutation has
     * already been committed to local storage. Must be called outside
     * {@code synchronized (appSession)}.
     *
     * @param committed whether the deck mutation was committed locally
     * @param deckId    identifier of the affected deck
     */
    private void notifyDeckChangedIfCommitted(boolean committed, String deckId) {
        if (committed) {
            notifier.notifyObservers(WorkspaceEventType.DECKS_CHANGED, deckId);
        }
    }

    /**
     * Emits a single scoped {@link WorkspaceEventType#CARDS_CHANGED} event when one
     * deck changed, or a global event when multiple decks changed. Must be called
     * outside {@code synchronized (appSession)}.
     *
     * @param changedDeckIds identifiers of decks successfully persisted
     */
    private void notifyCardsChanged(List<String> changedDeckIds) {
        if (changedDeckIds.isEmpty()) {
            return;
        }
        if (changedDeckIds.size() == 1) {
            notifier.notifyObservers(WorkspaceEventType.CARDS_CHANGED, changedDeckIds.getFirst());
        } else {
            notifier.notifyObservers(WorkspaceEventType.CARDS_CHANGED);
        }
    }

    private static BrowserCardView toBrowserCardView(Deck deck, Flashcard card, LocalDate logicalToday) {
        ReviewProgress progress = card.getProgress();
        return new BrowserCardView(toCardSummary(deck.getId(), card), deck.getName(), deck.isArchived(),
                card.getEffectiveStatus(logicalToday), card.getFlag(), progress.getDueDate().orElse(null),
                progress.getIntervalDays(), progress.getRepetitions(), progress.getLapses(), progress.getEaseFactor());
    }

    @FunctionalInterface
    private interface CardMutation {
        boolean apply(Deck deck, String cardId, LocalDate logicalToday, Instant now) throws ValidationException;
    }
}