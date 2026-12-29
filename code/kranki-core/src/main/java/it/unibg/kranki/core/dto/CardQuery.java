package it.unibg.kranki.core.dto;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

import it.unibg.kranki.core.types.CardFlag;
import it.unibg.kranki.core.types.CardScheduleState;
import it.unibg.kranki.core.types.CardStatus;

/**
 * Immutable search and multi-criteria filter specification for browsing
 * flashcards.
 *
 * <p>
 * Dimensions are combined with logical {@code AND}, whereas multiple entries
 * within the same dimension use logical {@code OR}. An empty dimension imposes
 * no constraint. Within the tag dimension, {@code includeUntagged} is combined
 * with {@code tags} via logical {@code OR}.
 * </p>
 *
 * <p>
 * Requirements: REQ-08, REQ-17.
 * </p>
 *
 * @param deckId          optional owning deck identifier ({@code null} to query
 *                        all decks)
 * @param text            optional case-insensitive substring matched against
 *                        front and back ({@code null} for no text filter)
 * @param statuses        allowed effective {@link CardStatus} values (empty for
 *                        all)
 * @param scheduleStates  allowed {@link CardScheduleState} values (empty for
 *                        all)
 * @param flags           allowed {@link CardFlag} values (empty for all)
 * @param tags            allowed case-sensitive tags (empty with
 *                        {@code !includeUntagged} for all)
 * @param includeUntagged {@code true} to include cards without any tags in the
 *                        tag filter group
 */
public record CardQuery(String deckId, String text, Set<CardStatus> statuses, Set<CardScheduleState> scheduleStates,
        Set<CardFlag> flags, Set<String> tags, boolean includeUntagged) {

    /**
     * Validates and defensively normalizes query parameters upon construction.
     *
     * @throws NullPointerException     if any set contains {@code null} elements
     * @throws IllegalArgumentException if {@code tags} contains blank entries
     */
    public CardQuery {
        deckId = normalizeOptional(deckId);
        text = normalizeOptional(text);
        statuses = statuses == null ? Set.of() : Set.copyOf(statuses);
        scheduleStates = scheduleStates == null ? Set.of() : Set.copyOf(scheduleStates);
        flags = flags == null ? Set.of() : Set.copyOf(flags);
        tags = normalizeTags(tags);
    }

    /**
     * Creates an unconstrained query matching every flashcard across all decks.
     *
     * @return unconstrained {@link CardQuery}
     */
    public static CardQuery all() {
        return new CardQuery(null, null, Set.of(), Set.of(), Set.of(), Set.of(), false);
    }

    /**
     * Creates a query restricted to all flashcards inside the specified deck.
     *
     * @param deckId target deck identifier (must not be {@code null} or blank)
     * @return deck-scoped {@link CardQuery}
     */
    public static CardQuery forDeck(String deckId) {
        Objects.requireNonNull(deckId, "Deck id must not be null");
        if (deckId.isBlank()) {
            throw new IllegalArgumentException("Deck id must not be blank");
        }
        return new CardQuery(deckId, null, Set.of(), Set.of(), Set.of(), Set.of(), false);
    }

    /**
     * Trims an optional string parameter, converting {@code null} or blank values
     * to {@code null}.
     *
     * @param value raw optional string
     * @return stripped string or {@code null}
     */
    private static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.strip();
    }

    /**
     * Validates, trims, and copies tag filter entries into an immutable set.
     *
     * @param rawTags raw tag set (may be {@code null})
     * @return immutable set of stripped non-blank tags
     */
    private static Set<String> normalizeTags(Set<String> rawTags) {
        if (rawTags == null || rawTags.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = HashSet.newHashSet(rawTags.size());
        for (String tag : rawTags) {
            Objects.requireNonNull(tag, "Tag entry must not be null");
            if (tag.isBlank()) {
                throw new IllegalArgumentException("Tag entry must not be blank");
            }
            normalized.add(tag.strip());
        }
        return Set.copyOf(normalized);
    }
}
