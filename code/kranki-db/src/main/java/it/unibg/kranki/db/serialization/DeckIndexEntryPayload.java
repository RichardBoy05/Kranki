package it.unibg.kranki.db.serialization;

import java.time.Instant;

/**
 * JSON serialization schema for an entry inside {@code decksIndex}.
 */
record DeckIndexEntryPayload(String name, Instant updatedAt, boolean deleted) {
    DeckIndexEntryPayload {
        name = (name == null) ? "" : name;
    }
}
