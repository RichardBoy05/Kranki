package it.unibg.kranki.core.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Lightweight metadata entry representing a deck (or a deleted-deck tombstone)
 * in the remote synchronization index. Note: tombstone = marker in the remote
 * DB signaling a deleted entry (deck).
 *
 * <p>
 * Requirements: REQ-02.
 * </p>
 *
 * @param deckId    unique identifier of the deck (must not be {@code null} or
 *                  blank)
 * @param name      last known deck name (normalized to empty string if
 *                  {@code null})
 * @param updatedAt timestamp of the last modification or deletion (must not be
 *                  {@code null})
 * @param deleted   {@code true} if this entry represents a deleted deck
 *                  tombstone
 */
public record RemoteDeckEntry(String deckId, String name, Instant updatedAt, boolean deleted) {
    /**
     * Validates and normalizes the record components upon creation.
     */
    public RemoteDeckEntry {
        if (deckId == null || deckId.isBlank()) {
            throw new IllegalArgumentException("deckId must not be null or blank");
        }
        deckId = deckId.strip();
        name = (name == null) ? "" : name.strip();
        Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }
}
