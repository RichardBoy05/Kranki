package it.unibg.kranki.db.serialization;

import java.time.Instant;

/**
 * JSON serialization schema for an entry inside {@code decksIndex}.
 *
 * <p>
 * Requirements: REQ-02, REQ-03.
 * </p>
 */
record DeckIndexEntryPayload(String name, Instant updatedAt, boolean deleted) {
    DeckIndexEntryPayload {
        name = (name == null) ? "" : name;
    }
}
